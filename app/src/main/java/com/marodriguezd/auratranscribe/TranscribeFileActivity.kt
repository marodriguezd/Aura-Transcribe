package com.marodriguezd.auratranscribe

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class TranscribeFileActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressArea: View
    private lateinit var resultArea: ScrollView
    private lateinit var resultText: TextView
    private lateinit var copyButton: Button
    private var engineNote: TextView? = null
    private var engineSettingsButton: View? = null

    // Cloud ASR (opt-in BYOK) state for the current operation. Resolved
    // once per file on the decode thread; cloudActive flips off for the
    // rest of the file on the first cloud failure, and cloudNotice
    // records why the on-device engine ended up doing the work so the
    // result screen can say so.
    //
    // Pipeline-shape note (see RefinementStage): the pipeline's stages
    // are meant to be interchangeable behind one contract, and the
    // refinement stage already is (RefinementStages). The ASR stage of
    // THIS surface is not behind an AsrStage contract yet, deliberately:
    // its two engines run on different execution models — the cloud
    // client is a synchronous request/response the decode thread calls
    // inline, while the on-device engine is an asynchronous JNI call
    // whose result arrives in onTextTranscribed under the pendingChunk
    // latch, with the opId guard, the cue bookkeeping and the wait loop
    // all living here. A common contract would have to own that whole
    // decode-loop state, so unifying this surface is a documented next
    // step (progress.md §2.AW), not something to fake with a thin
    // wrapper around only the cloud branch.
    //
    // Live dictation is a harder boundary, not a missing case: its
    // audio is captured and owned by the Rust session (voice_session.rs)
    // and never reaches Java as PCM, so no Java-side stage — cloud or
    // otherwise — can serve live ASR today. Wiring it would need a new
    // audio path out of the native session; until then the cloud engine
    // serves only this file surface, by design.
    @Volatile
    private var cloudClient: CloudAsrClient? = null

    @Volatile
    private var cloudActive = false

    @Volatile
    private var cloudNotice = CLOUD_NOTICE_NONE
    private lateinit var resultActions: View
    private lateinit var saveSrtButton: Button
    private lateinit var shareSrtButton: Button

    @Volatile
    private var currentOpId = 0
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var decodeStarted = false
    private var tempAudioFile: File? = null
    private val chunkError = AtomicReference<String?>(null)

    private class UserVisibleDecodeException(message: String?) : IOException(message)

    private val chunkTexts: MutableList<String> =
        Collections.synchronizedList(ArrayList())

    @Volatile
    private var pendingChunk: CountDownLatch? = null

    // SRT export state. Cue granularity is the decode chunk: the pipeline
    // transcribes bounded 30 s chunks and the native callback carries no
    // finer per-segment timing, so each chunk's text becomes one cue spanning
    // that chunk's slice of the audio (the last chunk spans only its real
    // length). Chunk boundaries are tracked on the decode thread in
    // transcribeChunk; the cue for a chunk is recorded when its text arrives.
    private val srtCues: MutableList<SrtFormatter.Cue> =
        Collections.synchronizedList(ArrayList())

    @Volatile
    private var pendingCueStartMs = 0L

    @Volatile
    private var pendingCueDurationMs = 0L

    @Volatile
    private var nextChunkStartMs = 0L

    @Volatile
    private var resultSrt: String? = null

    private val srtSaveLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) writeSrtTo(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.transcribe_file_activity)

        applyInsets(findViewById(R.id.root))
        bindViews()

        resultArea.setClipToOutline(true)

        findViewById<View>(R.id.btn_close).setOnClickListener { cancelAndClose() }
        findViewById<View>(R.id.btn_cancel).setOnClickListener { cancelCurrentOperation() }
        copyButton.setOnClickListener { copyResult() }
        saveSrtButton.setOnClickListener { saveSrt() }
        shareSrtButton.setOnClickListener { shareSrt() }

        val audioUri = getAudioUri()
        if (audioUri == null) {
            showMissingAudio()
            return
        }

        // Recreation (rotation, theme change): a finished transcript is the
        // one piece of work that cannot be recomputed cheaply, so it is
        // restored verbatim from the saved state — guarded by the audio URI
        // it belongs to — and the decode is not restarted. An in-flight
        // decode cannot be restored: onDestroy cancels the native operation
        // and drops the decoded chunks, so a recreation mid-decode falls
        // through to the normal flow below and re-decodes the file from the
        // start (the intent, and with it the audio URI, is redelivered).
        if (savedInstanceState != null &&
            audioUri.toString() == savedInstanceState.getString(STATE_AUDIO_URI)
        ) {
            val restoredResult = savedInstanceState.getString(STATE_RESULT_TEXT)
            if (restoredResult != null && restoredResult.isNotEmpty()) {
                resultSrt = savedInstanceState.getString(STATE_RESULT_SRT)
                showResult(restoredResult)
                return
            }
        }

        statusText.setText(getString(R.string.file_loading_model))
        initNative(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val audioUri = getAudioUri()
        if (audioUri != null) outState.putString(STATE_AUDIO_URI, audioUri.toString())
        // Only a finished result is saved; see onCreate for what a
        // recreation can and cannot restore.
        if (resultArea.visibility == View.VISIBLE) {
            outState.putString(STATE_RESULT_TEXT, resultText.text.toString())
            if (resultSrt != null) outState.putString(STATE_RESULT_SRT, resultSrt)
        }
    }

    private fun applyInsets(rootView: View) {
        SystemBars.padKeepingBasePadding(rootView)
    }

    private fun bindViews() {
        statusText = findViewById(R.id.txt_status)
        progressBar = findViewById(R.id.progress_bar)
        progressArea = findViewById(R.id.progress_area)
        resultArea = findViewById(R.id.result_area)
        resultText = findViewById(R.id.txt_result)
        copyButton = findViewById(R.id.btn_copy)
        engineNote = findViewById(R.id.txt_engine_note)
        engineSettingsButton = findViewById(R.id.btn_engine_settings)
        val settingsButton = engineSettingsButton
        if (settingsButton != null) {
            settingsButton.setOnClickListener {
                startActivity(Intent(this, ModelsActivity::class.java))
            }
        }
        resultActions = findViewById(R.id.result_actions)
        saveSrtButton = findViewById(R.id.btn_save_srt)
        shareSrtButton = findViewById(R.id.btn_share_srt)
    }

    /** The engine note and its "change engine" link live and hide together. */
    private fun setEngineNoteVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        engineNote?.setVisibility(visibility)
        engineSettingsButton?.setVisibility(visibility)
    }

    private fun copyResult() {
        val text = resultText.text.toString()
        if (text.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Transcription", text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val extras = android.os.PersistableBundle()
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            clip.description.setExtras(extras)
        }
        clipboard.setPrimaryClip(clip)
        UiNotify.shortToast(this, getString(R.string.file_copied))
    }

    private fun saveSrt() {
        val srt = resultSrt
        if (srt == null || srt.isEmpty()) return
        srtSaveLauncher.launch(suggestedSrtName())
    }

    private fun shareSrt() {
        val srt = resultSrt
        if (srt == null || srt.isEmpty()) return
        val share = Intent(Intent.ACTION_SEND)
        share.type = "text/plain"
        share.putExtra(Intent.EXTRA_SUBJECT, suggestedSrtName())
        share.putExtra(Intent.EXTRA_TEXT, srt)
        startActivity(Intent.createChooser(share, getString(R.string.file_share_srt)))
    }

    private fun writeSrtTo(uri: Uri) {
        val srt = resultSrt
        if (srt == null || srt.isEmpty()) return
        Thread({
            val saved = try {
                val out: OutputStream = contentResolver.openOutputStream(uri, "wt")
                    ?: throw IOException("No output stream for " + uri)
                out.use { stream ->
                    stream.write(srt.toByteArray(StandardCharsets.UTF_8))
                }
                true
            } catch (e: IOException) {
                Log.w(TAG, "Could not write the .srt file", e)
                false
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not write the .srt file", e)
                false
            }
            runOnUiThread {
                UiNotify.shortToast(
                    this@TranscribeFileActivity,
                    getString(if (saved) R.string.srt_saved else R.string.srt_save_failed)
                )
            }
        }, "srt-save").start()
    }

    /** The source file's display name with its extension swapped for .srt. */
    private fun suggestedSrtName(): String {
        val audioUri = getAudioUri()
        val display = if (audioUri != null) {
            ModelImportHelper.queryDisplayName(contentResolver, audioUri)
        } else {
            null
        }
        if (display != null && display.trim { it <= ' ' }.isNotEmpty()) {
            var base = display.trim { it <= ' ' }
            val dot = base.lastIndexOf('.')
            if (dot > 0) base = base.substring(0, dot)
            if (base.isNotEmpty()) return base + ".srt"
        }
        return "transcription.srt"
    }

    private fun showMissingAudio() {
        statusText.setText(getString(R.string.file_error_no_audio_received))
        progressBar.setVisibility(View.GONE)
    }

    private fun invalidateCurrentOperation() {
        cancelRequested.set(true)
        currentOpId = NEXT_OP.incrementAndGet()
        try {
            cancelTranscription()
        } catch (ignored: Throwable) {
        }
        val client = cloudClient
        client?.cancelInFlight()
        PostProcessor.cancelAllFor(this)
    }

    private fun cancelCurrentOperation() {
        invalidateCurrentOperation()
        progressArea.setVisibility(View.VISIBLE)
        resultArea.setVisibility(View.GONE)
        setEngineNoteVisible(false)
        resultActions.setVisibility(View.GONE)
        progressBar.setVisibility(View.GONE)
        findViewById<View>(R.id.btn_cancel).setVisibility(View.GONE)
        statusText.setText(getString(R.string.file_cancelled))
    }

    private fun cancelAndClose() {
        cancelCurrentOperation()
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        invalidateCurrentOperation()
        super.onDestroy()
        try {
            cleanupNative()
        } catch (ignored: Throwable) {
        }
    }

    private fun getAudioUri(): Uri? {
        val intent = getIntent() ?: return null

        val action = intent.action
        if (Intent.ACTION_SEND == action) {
            return IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        } else if (Intent.ACTION_VIEW == action) {
            return intent.data
        }
        return null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val audioUri = getAudioUri()
        if (audioUri == null) {
            statusText.setText(getString(R.string.file_error_no_audio_received))
            progressBar.setVisibility(View.GONE)
            return
        }
        invalidateCurrentOperation()
        val latch = pendingChunk
        latch?.countDown()
        decodeStarted = true
        resultArea.setVisibility(View.GONE)
        setEngineNoteVisible(false)
        copyButton.setVisibility(View.GONE)
        resultActions.setVisibility(View.GONE)
        progressArea.setVisibility(View.VISIBLE)
        progressBar.setVisibility(View.VISIBLE)
        findViewById<View>(R.id.btn_cancel).setVisibility(View.VISIBLE)
        statusText.setText(getString(R.string.file_decoding_audio))
        startDecodeAndTranscribe()
    }

    /**
     * The localised line this screen shows for a raw engine status. The
     * engine's statuses are free-form English ("Transcribing...",
     * "Loading model <file>...", "Error: ..."): known states map to this
     * screen's own lines, and anything else — every engine error
     * included — becomes the localised failure line while the raw string
     * goes to the log.
     */
    private fun localisedStatusLine(status: String?): String? {
        if (status == null) return null
        if ("Transcribing..." == status) {
            return getString(R.string.file_transcribing)
        }
        val kind = ModelStatusText.classify(status)
        return when (kind) {
            ModelStatusText.Kind.READY -> getString(R.string.status_ready)
            ModelStatusText.Kind.LOADING -> getString(R.string.file_loading_model)
            else -> {
                Log.w(TAG, "Engine reported a problem: " + status)
                getString(R.string.file_error_transcription_failed)
            }
        }
    }

    fun onStatusUpdate(status: String?) {
        runOnUiThread {
            if (cancelRequested.get() || isFinishing() || isDestroyed()) return@runOnUiThread
            if (status != null && status.startsWith("Ready")) {
                if (!decodeStarted) {
                    decodeStarted = true
                    statusText.setText(getString(R.string.file_decoding_audio))
                    startDecodeAndTranscribe()
                }
            } else {
                statusText.setText(localisedStatusLine(status))
                if (status != null && status.startsWith("Error")) {
                    progressBar.setVisibility(View.GONE)
                }
            }
        }
    }

    fun onTextTranscribed(text: String?, opId: Int) {
        if (opId != currentOpId) return
        // Snapshot this chunk's slice before posting: the decode thread only
        // advances to the next chunk after the latch below counts down.
        val cueStartMs = pendingCueStartMs
        val cueEndMs = cueStartMs + pendingCueDurationMs
        runOnUiThread {
            if (opId != currentOpId) return@runOnUiThread
            if (text != null && text.trim { it <= ' ' }.isNotEmpty() &&
                !isFinishing() && !isDestroyed()
            ) {
                chunkTexts.add(text.trim { it <= ' ' })
                srtCues.add(SrtFormatter.Cue(cueStartMs, cueEndMs, text.trim { it <= ' ' }))
            }

            val latch = pendingChunk
            latch?.countDown()
        }
    }

    private fun showResult(text: String) {
        progressArea.setVisibility(View.GONE)
        resultArea.setVisibility(View.VISIBLE)
        resultActions.setVisibility(View.VISIBLE)
        val hasSrt = resultSrt != null && resultSrt!!.isNotEmpty()
        saveSrtButton.setVisibility(if (hasSrt) View.VISIBLE else View.GONE)
        shareSrtButton.setVisibility(if (hasSrt) View.VISIBLE else View.GONE)
        resultText.setText(text)
        if (engineNote != null) {
            if (cloudNotice == CLOUD_NOTICE_FELL_BACK) {
                engineNote?.setText(getString(R.string.file_cloud_fallback))
                setEngineNoteVisible(true)
            } else if (cloudNotice == CLOUD_NOTICE_NOT_CONFIGURED) {
                engineNote?.setText(getString(R.string.file_cloud_not_configured))
                setEngineNoteVisible(true)
            } else {
                setEngineNoteVisible(false)
            }
        }
    }

    /**
     * [showResult] plus the history hook (feat/history-complete):
     * only a freshly delivered transcript is recorded — the restored-result
     * path in onCreate calls showResult directly, so a recreation never
     * duplicates the entry.
     *
     * @param rawText the joined per-chunk transcript exactly as the ASR
     *        produced it (the same text the .srt cues are rendered from),
     *        before any post-processing; recorded alongside the result so
     *        the history can show what the pipeline changed.
     */
    private fun showResultAndRecord(text: String, rawText: String?) {
        DictationHistory.record(
            applicationContext, text,
            DictationHistory.SURFACE_FILE, DictationHistory.UNKNOWN_DURATION_MS,
            rawText
        )
        showResult(text)
    }

    private fun startDecodeAndTranscribe() {
        val audioUri = getAudioUri()
        if (audioUri == null) {
            statusText.setText(getString(R.string.file_error_no_audio))
            return
        }

        val opId = NEXT_OP.incrementAndGet()
        currentOpId = opId
        // Bench-only M5 probe (Residency front): a file
        // transcription starts.
        ResidencyProbe.log("dictation_start", "surface" to "file")
        cancelRequested.set(false)
        chunkError.set(null)
        chunkTexts.clear()
        srtCues.clear()
        nextChunkStartMs = 0
        pendingCueStartMs = 0
        pendingCueDurationMs = 0
        resultSrt = null

        Thread(decodeBody@{
            try {
                resolveCloudForOperation(opId)
                runOnUiThread {
                    statusText.setText(
                        getString(
                            if (cloudActive) {
                                R.string.file_cloud_transcribing
                            } else {
                                R.string.file_transcribing
                            }
                        )
                    )
                }
                decodeAndTranscribeStreaming(audioUri, opId)
            } catch (e: CancellationException) {
            } catch (tooLarge: BoundedSourceCopy.SourceTooLargeException) {
                if (cancelRequested.get() || opId != currentOpId) return@decodeBody
                Log.w(
                    TAG, "Rejected a source larger than " +
                        BoundedSourceCopy.MAX_SOURCE_FILE_BYTES + " bytes"
                )
                showError(getString(R.string.file_error_too_large))
            } catch (e: UserVisibleDecodeException) {
                if (cancelRequested.get() || opId != currentOpId) return@decodeBody
                // A transcription was attempted and the engine side
                // failed it (chunk error, timeout): the history
                // gains the failed entry (M7c-4), so the attempt is
                // visible instead of vanishing. Cancellations, the
                // too-large rejection (nothing was attempted) and
                // pure decode failures record nothing.
                DictationHistory.recordFailed(
                    this@TranscribeFileActivity, DictationHistory.SURFACE_FILE
                )
                showError(
                    if (e.message != null) {
                        e.message!!
                    } else {
                        getString(R.string.file_error_decode)
                    }
                )
            } catch (e: Exception) {
                if (cancelRequested.get() || opId != currentOpId) return@decodeBody
                Log.e(TAG, "Error decoding audio", e)
                showError(getString(R.string.file_error_decode))
            }
        }, "file-decode").start()
    }

    /**
     * Resolves the cloud configuration for this operation on the decode
     * thread (credential reads never happen on the main thread; the
     * credential lane delivers through a latch). Cloud is used only when
     * the user selected it in Models AND a complete configuration with
     * an API key resolves; a selected-but-unconfigured cloud falls back
     * to the on-device engine for the whole file with a notice.
     */
    private fun resolveCloudForOperation(opId: Int) {
        cloudActive = false
        cloudNotice = CLOUD_NOTICE_NONE
        cloudClient = null
        val settings = SettingsManager(this)
        if (!settings.isCloudAsrEngineSelected()) return

        val latch = CountDownLatch(1)
        val resolved = AtomicReference<CloudAsrConfig?>(null)
        settings.readCloudAsrConfig({ command -> command.run() }, { config ->
            resolved.set(config)
            latch.countDown()
        })
        try {
            latch.await(15, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (cancelRequested.get() || opId != currentOpId) return
        val config = resolved.get()
        if (config != null && config.isConfigured()) {
            cloudClient = CloudAsrClient(config)
            cloudActive = true
        } else {
            cloudNotice = CLOUD_NOTICE_NOT_CONFIGURED
        }
    }

    private fun queryDeclaredSize(uri: Uri): Long {
        val size = ModelImportHelper.queryFileSize(contentResolver, uri)
        return if (size > 0) size else -1L
    }

    private fun showError(message: String?) {
        runOnUiThread {
            statusText.setText(message)
            progressBar.setVisibility(View.GONE)
        }
    }

    @Throws(IOException::class)
    private fun decodeAndTranscribeStreaming(uri: Uri, opId: Int) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            pointExtractorAt(uri, extractor)
            val inputFormat = selectAudioTrack(extractor)
            if (inputFormat == null) {
                Log.e(TAG, "No audio track found")
                showError(getString(R.string.file_error_no_audio))
                return
            }
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            if (channelCount < 1) channelCount = 1
            if (sampleRate <= 0) {
                throw IOException("Input declares an invalid sample rate: " + sampleRate)
            }
            Log.i(TAG, "Audio: mime=" + mime + " rate=" + sampleRate + " channels=" + channelCount)

            codec = MediaCodec.createDecoderByType(mime!!)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            pumpDecoder(codec, extractor, sampleRate, channelCount, opId)
        } finally {
            if (codec != null) {
                try {
                    codec.stop()
                } catch (ignored: Exception) {
                }
                codec.release()
            }
            extractor.release()
            val temp = tempAudioFile
            if (temp != null) {
                temp.delete()
                tempAudioFile = null
            }
        }
        deliverAccumulated(opId)
    }

    @Throws(IOException::class)
    private fun pointExtractorAt(uri: Uri, extractor: MediaExtractor) {
        var dataSourceSet = false
        try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                dataSourceSet = true
            }
        } catch (ignored: Throwable) {
        }
        if (!dataSourceSet) {
            val declaredSize = queryDeclaredSize(uri)
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val temp = File.createTempFile("audio_decode_", ".tmp", cacheDir)
                    tempAudioFile = temp
                    BoundedSourceCopy.copyToFile(
                        input, temp,
                        BoundedSourceCopy.MAX_SOURCE_FILE_BYTES, declaredSize
                    )
                    extractor.setDataSource(temp.absolutePath)
                    dataSourceSet = true
                }
            } catch (tooLarge: BoundedSourceCopy.SourceTooLargeException) {
                throw tooLarge
            } catch (ignored: Throwable) {
            }
        }
        if (dataSourceSet) return
        val scheme = uri.scheme
        if (!"content".equals(scheme, ignoreCase = true) &&
            !"android.resource".equals(scheme, ignoreCase = true)
        ) {
            throw IOException("Unsupported URI scheme: " + scheme)
        }
        extractor.setDataSource(this, uri, null)
    }

    private fun selectAudioTrack(extractor: MediaExtractor): MediaFormat? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) {
                extractor.selectTrack(i)
                return format
            }
        }
        return null
    }

    @Throws(IOException::class)
    private fun pumpDecoder(
        codec: MediaCodec,
        extractor: MediaExtractor,
        initialRate: Int,
        initialChannels: Int,
        opId: Int
    ) {
        val bufferInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val timeoutUs = 10000L
        var sampleRate = initialRate
        var channelCount = initialChannels
        var chunk = FloatArray(CHUNK_SECONDS * sampleRate)
        var filled = 0
        var totalSourceFrames = 0L

        while (!outputDone) {
            if (cancelRequested.get()) throw CancellationException()

            if (!inputDone && feedInput(codec, extractor, timeoutUs)) inputDone = true

            val outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)

            if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val outFormat = codec.outputFormat
                val outRate = intOr(outFormat, MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                val outChannels = intOr(outFormat, MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                if (outRate > 0 && outRate != sampleRate) {
                    if (filled > 0) {
                        transcribeChunk(chunk, filled, sampleRate, opId)
                        filled = 0
                    }
                    sampleRate = outRate
                    chunk = FloatArray(CHUNK_SECONDS * sampleRate)
                    Log.i(TAG, "Decoder output sample rate changed to " + sampleRate)
                }
                if (outChannels > 0) channelCount = outChannels
                continue
            }

            if (outputBufferIndex < 0) continue

            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                outputDone = true
            }

            val outputBuffer = codec.getOutputBuffer(outputBufferIndex)
            if (outputBuffer != null && bufferInfo.size > 0) {
                outputBuffer.position(bufferInfo.offset)
                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)

                val shortBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val frameCount = shortBuf.remaining() / channelCount
                totalSourceFrames += frameCount
                if (FileAudioChunks.exceedsDurationCap(
                        totalSourceFrames, sampleRate, MAX_DURATION_SECONDS
                    )
                ) {
                    throw UserVisibleDecodeException(getString(R.string.file_error_too_long))
                }
                for (i in 0 until frameCount) {
                    if (channelCount == 1) {
                        chunk[filled++] = shortBuf.get() / 32768.0f
                    } else {
                        var sum = 0f
                        for (c in 0 until channelCount) {
                            sum += shortBuf.get() / 32768.0f
                        }
                        chunk[filled++] = sum / channelCount
                    }
                    if (filled == chunk.size) {
                        transcribeChunk(chunk, filled, sampleRate, opId)
                        filled = 0
                    }
                }
            }

            codec.releaseOutputBuffer(outputBufferIndex, false)
        }

        if (filled > 0) transcribeChunk(chunk, filled, sampleRate, opId)
    }

    @Throws(IOException::class)
    private fun transcribeChunk(source: FloatArray, length: Int, sampleRate: Int, opId: Int) {
        val pcm = if (sampleRate == TARGET_SAMPLE_RATE) {
            source.copyOf(length)
        } else {
            FileAudioChunks.resample(source, length, sampleRate, TARGET_SAMPLE_RATE)
        }
        if (pcm.isEmpty()) return

        // This chunk's slice of the source audio, for its SRT cue,
        // recorded before the cloud branch so a cloud-transcribed chunk
        // gets its cue too (its text never reaches onTextTranscribed). The chunk
        // array is filled at the source rate, so length frames are
        // length/sampleRate seconds regardless of the resampling above.
        pendingCueStartMs = nextChunkStartMs
        pendingCueDurationMs = Math.round(length * 1000.0 / sampleRate)
        nextChunkStartMs += pendingCueDurationMs

        if (cloudActive) {
            // The existing 30-second chunk cadence doubles as the cloud
            // request size: one 16 kHz mono WAV chunk is ~1 MB, far
            // under every provider's per-request limit (enforced again
            // in CloudAsrRequests.build). Any failure flips the rest of
            // the file — starting with this chunk — back to the
            // on-device engine, and the result screen says so.
            try {
                val text = cloudClient?.transcribe(WavEncoder.encode(pcm, TARGET_SAMPLE_RATE))
                if (text != null && text.trim { it <= ' ' }.isNotEmpty()) {
                    chunkTexts.add(text.trim { it <= ' ' })
                    srtCues.add(
                        SrtFormatter.Cue(
                            pendingCueStartMs,
                            pendingCueStartMs + pendingCueDurationMs, text.trim { it <= ' ' }
                        )
                    )
                }
                return
            } catch (e: CloudAsrRequests.CloudAsrException) {
                Log.w(
                    TAG, "Cloud transcription failed; falling back to the on-device " +
                        "model for the rest of this file: " + e.message
                )
                cloudActive = false
                cloudNotice = CLOUD_NOTICE_FELL_BACK
            }
        }

        val latch = CountDownLatch(1)
        chunkError.set(null)
        pendingChunk = latch
        try {
            transcribeAudio(pcm, pcm.size, opId)

            val deadline = System.currentTimeMillis() + CHUNK_RESULT_TIMEOUT_MS
            while (true) {
                if (cancelRequested.get() || opId != currentOpId) throw CancellationException()
                try {
                    if (latch.await(200, TimeUnit.MILLISECONDS)) {
                        val err = chunkError.get()
                        if (err != null) {
                            // chunkError only ever holds a raw engine
                            // "Error: ..." string: log it and surface the
                            // localised failure line instead.
                            Log.w(TAG, "Chunk transcription failed: " + err)
                            throw UserVisibleDecodeException(
                                getString(R.string.file_error_transcription_failed)
                            )
                        }
                        return
                    }
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException()
                }
                if (System.currentTimeMillis() > deadline) {
                    throw UserVisibleDecodeException(getString(R.string.file_error_timeout))
                }
            }
        } finally {
            pendingChunk = null
        }
    }

    private fun deliverAccumulated(opId: Int) {
        val text: String
        synchronized(chunkTexts) {
            text = FileAudioChunks.joinTranscripts(chunkTexts)
        }
        if (cancelRequested.get() || opId != currentOpId) return
        if (text.isEmpty()) {
            showError(getString(R.string.file_error_no_speech))
            return
        }
        runOnUiThread { deliverTranscript(text, opId) }
    }

    private fun deliverTranscript(text: String, opId: Int) {
        if (opId != currentOpId || cancelRequested.get() || isFinishing() || isDestroyed()) return
        // The .srt is rendered from the raw per-chunk transcript: the cue
        // timings belong to those chunks, so a post-processed result (which
        // may reword the joined text) never rewrites the timed version.
        synchronized(srtCues) {
            resultSrt = SrtFormatter.format(ArrayList(srtCues))
        }
        val settings = SettingsManager(this)

        if (settings.isPostProcessSwitchedOn()) {
            statusText.setText(getString(R.string.file_refining))
            val ppOpId = opId
            PostProcessor(
                settings, Handler(Looper.getMainLooper()),
                { ppOpId == currentOpId && !isFinishing() && !isDestroyed() },
                this
            ).process(text, object : PostProcessor.PostProcessCallback {
                override fun onSuccess(refinedText: String) {
                    if (opId != currentOpId || cancelRequested.get() ||
                        isFinishing() || isDestroyed()
                    ) {
                        return
                    }
                    val out = if (refinedText.trim { it <= ' ' }.isNotEmpty()) {
                        refinedText
                    } else {
                        text
                    }
                    showResultAndRecord(out, text)
                }

                override fun onError(error: String) {
                    if (opId != currentOpId || cancelRequested.get() ||
                        isFinishing() || isDestroyed()
                    ) {
                        return
                    }

                    if (BuildConfig.DEBUG) {
                        Log.w(TAG, "Post-process failed, showing raw text: " + error)
                    }
                    showResultAndRecord(text, text)
                }
            })
        } else {
            showResultAndRecord(text, text)
        }
    }

    fun onStatusUpdate(status: String?, opId: Int) {
        if (opId != currentOpId) return
        if (status != null && status.startsWith("Error")) {
            chunkError.compareAndSet(null, status)
            val latch = pendingChunk
            latch?.countDown()
        }
        runOnUiThread {
            if (opId != currentOpId || isFinishing() || isDestroyed()) return@runOnUiThread
            statusText.setText(localisedStatusLine(status))
            if (status != null && status.startsWith("Error")) {
                progressBar.setVisibility(View.GONE)
            }
        }
    }

    private external fun initNative(activity: TranscribeFileActivity)
    private external fun cleanupNative()
    private external fun transcribeAudio(samples: FloatArray, length: Int, opId: Int)
    private external fun cancelTranscription()

    companion object {
        private const val TAG = "OfflineVoiceInput"
        private const val STATE_AUDIO_URI = "state_audio_uri"
        private const val STATE_RESULT_TEXT = "state_result_text"
        private const val STATE_RESULT_SRT = "state_result_srt"
        private const val TARGET_SAMPLE_RATE = 16000
        private const val CHUNK_SECONDS = 30
        private const val MAX_DURATION_SECONDS = 30 * 60
        private const val CHUNK_RESULT_TIMEOUT_MS = 10 * 60 * 1000L

        private const val CLOUD_NOTICE_NONE = 0
        private const val CLOUD_NOTICE_FELL_BACK = 1
        private const val CLOUD_NOTICE_NOT_CONFIGURED = 2

        private val NEXT_OP = AtomicInteger(1)

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }

        @JvmStatic
        private fun feedInput(codec: MediaCodec, extractor: MediaExtractor, timeoutUs: Long): Boolean {
            val inputBufferIndex = codec.dequeueInputBuffer(timeoutUs)
            if (inputBufferIndex < 0) return false
            val inputBuffer = codec.getInputBuffer(inputBufferIndex)
            val bytesRead = extractor.readSampleData(inputBuffer!!, 0)
            if (bytesRead < 0) {
                codec.queueInputBuffer(
                    inputBufferIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                return true
            }
            codec.queueInputBuffer(
                inputBufferIndex, 0, bytesRead, extractor.sampleTime, 0
            )
            extractor.advance()
            return false
        }

        @JvmStatic
        private fun intOr(format: MediaFormat, key: String, fallback: Int): Int {
            return try {
                val value = format.getInteger(key)
                value ?: fallback
            } catch (e: RuntimeException) {
                fallback
            }
        }
    }
}
