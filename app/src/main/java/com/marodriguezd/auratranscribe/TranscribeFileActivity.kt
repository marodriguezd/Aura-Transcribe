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
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import com.marodriguezd.auratranscribe.trojan.TrojanRecorder
import com.marodriguezd.auratranscribe.trojan.TrojanSession
import com.marodriguezd.auratranscribe.ui.file.TranscribeFileScreen
import com.marodriguezd.auratranscribe.ui.file.TranscribeFileUiState
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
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

    /** The screen's render state: the writes the classic views
     *  took — status line, progress spinner and area, result card
     *  and actions, engine note — as snapshot state the composed
     *  screen reads (wave 8, §3.12 Fase B). Every write below
     *  lands here, on the main thread, exactly where the view
     *  writes landed. */
    private var uiState by mutableStateOf(TranscribeFileUiState())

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

    @Volatile
    private var currentOpId = 0
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var decodeStarted = false
    private var tempAudioFile: File? = null
    private val chunkError = AtomicReference<String?>(null)

    // The trojan recorder's session for the in-flight operation
    // (the «Caballo de Troya» seam, src/trojan): opened when a decode
    // starts, fed every 16 kHz sample this surface feeds its ASR,
    // sealed by showResultAndRecord (or the no-speech close) and
    // aborted on every failure path. Always null outside the trojan
    // build, where openSession returns null.
    @Volatile
    private var trojanSession: TrojanSession? = null

    @Volatile
    private var trojanOpId = -1

    private class UserVisibleDecodeException(message: String?) : IOException(message)

    private val chunkTexts: MutableList<String> =
        Collections.synchronizedList(ArrayList())

    @Volatile
    private var pendingChunk: CountDownLatch? = null

    // SRT export state. Cue granularity is the decode chunk: the pipeline
    // transcribes bounded ~30 s chunks and the native callback carries no
    // finer per-segment timing, so each chunk's text becomes one cue. Since
    // F2-P5 a cue spans the chunk's KEPT span — from the previous cut to
    // its own — not the longer span it was transcribed from (a chunk's
    // audio starts a couple of seconds before its kept span: the overlap
    // the splice trims out of its text). The cue for a chunk is recorded
    // when its text arrives, in recordChunkResult.
    private val srtCues: MutableList<SrtFormatter.Cue> =
        Collections.synchronizedList(ArrayList())

    @Volatile
    private var pendingCueStartMs = 0L

    @Volatile
    private var pendingCueDurationMs = 0L

    // Whether the in-flight chunk was transcribed from audio that
    // overlaps the previous chunk, so its text needs the splice when
    // it lands. Set at dispatch alongside the cue span; chunks are
    // dispatched strictly one at a time (the pump waits on the
    // chunk's latch), so one pending set is enough.
    @Volatile
    private var pendingChunkSplice = false

    // Chunk planning over the 16 kHz stream (F2-P5, the maintainer's
    // pipeline sequence of 2026-12-28: silences over the raw signal
    // before the ASR; each chunk's cut fitted by silence at the ~30 s
    // mark; overlapped chunks; the splice over the transcribed text).
    // The pump accumulates the PCM already resampled to the engine's
    // rate in a bounded rolling buffer — never the whole file (the
    // cap is 30 min): it retains at most the chunk in course plus the
    // previous chunk's overlap tail, ~40 s ≈ 2.6 MB of float. All
    // positions are absolute sample indices into that 16 kHz stream,
    // so SRT times stay continuous across decoder format changes.
    //
    // This planner can only exist on this surface: the file flow
    // owns its PCM in Java before any ASR runs. Live dictation is
    // out by architecture, not by omission — its audio is owned by
    // the Rust session and no PCM route to Java exists (AGENTS.md
    // §1), and the engine already fits its own internal cuts to the
    // quietest point (transcribe_pieces over find_quietest_split).
    private var pcmBuffer = FloatArray(PCM_BUFFER_CAPACITY_SAMPLES)

    // Absolute index of pcmBuffer[0]; the valid samples are
    // pcmBuffer[0, pcmBufferLen), i.e. the stream span
    // [pcmBufferStartAbs, pcmBufferStartAbs + pcmBufferLen).
    private var pcmBufferStartAbs = 0L
    private var pcmBufferLen = 0

    // Start of the current continuous segment (a decoder format
    // change starts a new one), of the current chunk's KEPT span
    // (the previous cut), and of the current chunk's transcribed
    // audio (the kept start minus the overlap, once past the first
    // chunk of a segment).
    private var segmentStartAbs = 0L
    private var keptStartAbs = 0L
    private var txStartAbs = 0L

    // The previous chunk's raw transcript, the splice's comparison
    // side; null at a segment start, where there is no overlap.
    private var prevChunkRawText: String? = null

    // The pump's resampler for the current source rate; null when
    // the source already is 16 kHz (the PCM then flows through).
    private var resampler: FileAudioChunks.StreamResampler? = null

    @Volatile
    private var resultSrt: String? = null

    private val srtSaveLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) writeSrtTo(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // The screen is composed since wave 8 (§3.12, Fase B of
        // the approved migration, §4.2): the classic layout and
        // its Lamé drawable seat (Fase A) are retired with it —
        // the result card's squircle is the Compose shape now.
        // The state the views carried is snapshot state (see
        // [uiState]); the status line starts on the layout's own
        // initial line, as the inflated TextView did.
        uiState = TranscribeFileUiState(statusText = getString(R.string.file_preparing))
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    TranscribeFileScreen(
                        state = uiState,
                        onClose = { cancelAndClose() },
                        onCancel = { cancelCurrentOperation() },
                        onCopy = { copyResult() },
                        onSaveSrt = { saveSrt() },
                        onShareSrt = { shareSrt() },
                        onEngineSettings = {
                            startActivity(Intent(this, ModelsActivity::class.java))
                        },
                    )
                }
            }
        }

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

        setStatus(getString(R.string.file_loading_model))
        initNative(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val audioUri = getAudioUri()
        if (audioUri != null) outState.putString(STATE_AUDIO_URI, audioUri.toString())
        // Only a finished result is saved; see onCreate for what a
        // recreation can and cannot restore.
        if (uiState.resultVisible) {
            outState.putString(STATE_RESULT_TEXT, uiState.resultText)
            if (resultSrt != null) outState.putString(STATE_RESULT_SRT, resultSrt)
        }
    }

    /** The one funnel for the status line's writes, as the
     *  TextView was: a null line clears it. */
    private fun setStatus(text: String?) {
        uiState = uiState.copy(statusText = text ?: "")
    }

    private fun copyResult() {
        val text = uiState.resultText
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
        uiState = uiState.copy(
            statusText = getString(R.string.file_error_no_audio_received),
            progressVisible = false,
        )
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
        uiState = uiState.copy(
            progressAreaVisible = true,
            resultVisible = false,
            engineNoteVisible = false,
            progressVisible = false,
            cancelVisible = false,
            statusText = getString(R.string.file_cancelled),
        )
    }

    private fun cancelAndClose() {
        cancelCurrentOperation()
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        abortTrojanSession(trojanOpId)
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
            uiState = uiState.copy(
                statusText = getString(R.string.file_error_no_audio_received),
                progressVisible = false,
            )
            return
        }
        invalidateCurrentOperation()
        val latch = pendingChunk
        latch?.countDown()
        decodeStarted = true
        uiState = uiState.copy(
            resultVisible = false,
            engineNoteVisible = false,
            progressAreaVisible = true,
            progressVisible = true,
            cancelVisible = true,
            statusText = getString(R.string.file_decoding_audio),
        )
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
                    setStatus(getString(R.string.file_decoding_audio))
                    startDecodeAndTranscribe()
                }
            } else {
                setStatus(localisedStatusLine(status))
                if (status != null && status.startsWith("Error")) {
                    uiState = uiState.copy(progressVisible = false)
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
        val spliceWithPrevious = pendingChunkSplice
        runOnUiThread {
            if (opId != currentOpId) return@runOnUiThread
            if (text != null && !isFinishing() && !isDestroyed()) {
                recordChunkResult(text, cueStartMs, cueEndMs, spliceWithPrevious)
            }

            val latch = pendingChunk
            latch?.countDown()
        }
    }

    /**
     * Records one chunk's raw transcript: the single funnel every
     * chunk result walks (the cloud branch calls it on the decode
     * thread, the on-device callback through [onTextTranscribed]).
     * The chunk's kept text — what joins the transcript and what its
     * SRT cue renders — is the raw text spliced against the previous
     * chunk's raw text when this chunk overlapped it
     * ([FileAudioChunks.spliceOverlap]: the duplicated head is
     * dropped; without a reliable match the text is kept whole, the
     * fail-open join of always). The splice is transcript ASSEMBLY —
     * the same deterministic, pre-post-processing category as
     * [FileAudioChunks.joinTranscripts] — so the contract holds: the
     * timed version is still rendered from the raw per-chunk text
     * and post-processing never rewrites it, and the history's raw
     * side (§8.6) is this same assembled text: the discarded
     * duplicate zones are not lost text, they are the same text
     * twice. Empty results record nothing but still become the
     * splice's comparison side (their audio tail is what the next
     * chunk overlaps).
     */
    @Synchronized
    private fun recordChunkResult(
        rawText: String?,
        cueStartMs: Long,
        cueEndMs: Long,
        spliceWithPrevious: Boolean
    ) {
        val trimmed = rawText?.trim { it <= ' ' } ?: ""
        val previous = prevChunkRawText
        prevChunkRawText = trimmed
        if (trimmed.isEmpty()) return
        val kept = if (spliceWithPrevious && previous != null) {
            FileAudioChunks.spliceOverlap(previous, trimmed, MAX_OVERLAP_WORDS)
        } else {
            trimmed
        }
        if (kept.isEmpty()) return
        chunkTexts.add(kept)
        srtCues.add(SrtFormatter.Cue(cueStartMs, cueEndMs, kept))
    }

    private fun showResult(text: String) {
        val hasSrt = resultSrt != null && resultSrt!!.isNotEmpty()
        val noteText = when (cloudNotice) {
            CLOUD_NOTICE_FELL_BACK -> getString(R.string.file_cloud_fallback)
            CLOUD_NOTICE_NOT_CONFIGURED -> getString(R.string.file_cloud_not_configured)
            else -> null
        }
        uiState = uiState.copy(
            progressAreaVisible = false,
            resultVisible = true,
            srtActionsVisible = hasSrt,
            resultText = text,
            engineNoteText = noteText ?: uiState.engineNoteText,
            engineNoteVisible = noteText != null,
        )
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
        // Seal the trojan package with the same pair the history
        // keeps (joined raw, delivered text) plus the session's cue
        // sheet. Inert outside the trojan build.
        val session = trojanSession
        if (session != null) {
            trojanSession = null
            val extras = LinkedHashMap<String, String>()
            val srt = resultSrt
            if (!srt.isNullOrEmpty()) extras["cues.srt"] = srt
            session.finish(null, rawText, text, extras, trojanFileMeta())
        }
        showResult(text)
    }

    /** The trojan package's file-surface metadata. */
    private fun trojanFileMeta(): LinkedHashMap<String, String> {
        val meta = LinkedHashMap<String, String>()
        meta["deterministic_stage"] =
            "in-engine per chunk (cleanup+proximity inside the engine); " +
            "bruto and determinista coincide on this surface"
        meta["engine"] = when {
            cloudNotice == CLOUD_NOTICE_FELL_BACK -> "cloud_fell_back_to_on_device"
            cloudActive -> "cloud"
            else -> "on_device"
        }
        val uri = getAudioUri()
        if (uri != null) meta["source_uri"] = uri.toString()
        return meta
    }

    /** Aborts the in-flight operation's trojan session, if any. */
    private fun abortTrojanSession(opId: Int) {
        if (opId != trojanOpId) return
        trojanSession?.abort()
        trojanSession = null
    }

    private fun startDecodeAndTranscribe() {
        val audioUri = getAudioUri()
        if (audioUri == null) {
            setStatus(getString(R.string.file_error_no_audio))
            return
        }

        val opId = NEXT_OP.incrementAndGet()
        currentOpId = opId
        cancelRequested.set(false)
        // The trojan recorder's session for this operation: opened
        // before the decode thread starts so every sample it pumps
        // is teed from the first one. Null outside the trojan build.
        trojanSession = TrojanRecorder.openSession(applicationContext, "file")
        trojanOpId = opId
        chunkError.set(null)
        chunkTexts.clear()
        srtCues.clear()
        pendingCueStartMs = 0
        pendingCueDurationMs = 0
        pendingChunkSplice = false
        resultSrt = null

        Thread(decodeBody@{
            try {
                resolveCloudForOperation(opId)
                runOnUiThread {
                    setStatus(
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
                abortTrojanSession(opId)
            } catch (tooLarge: BoundedSourceCopy.SourceTooLargeException) {
                abortTrojanSession(opId)
                if (cancelRequested.get() || opId != currentOpId) return@decodeBody
                Log.w(
                    TAG, "Rejected a source larger than " +
                        BoundedSourceCopy.MAX_SOURCE_FILE_BYTES + " bytes"
                )
                showError(getString(R.string.file_error_too_large))
            } catch (e: UserVisibleDecodeException) {
                abortTrojanSession(opId)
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
                abortTrojanSession(opId)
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
            uiState = uiState.copy(statusText = message ?: "", progressVisible = false)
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
        var totalSourceFrames = 0L
        var mono = FloatArray(0)

        beginSegment(0L, sampleRate)

        while (!outputDone) {
            if (cancelRequested.get()) throw CancellationException()

            if (!inputDone && feedInput(codec, extractor, timeoutUs)) inputDone = true

            val outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)

            if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val outFormat = codec.outputFormat
                val outRate = intOr(outFormat, MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                val outChannels = intOr(outFormat, MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                if (outRate > 0 && outRate != sampleRate) {
                    // A format change is a hard segment boundary, as
                    // the old per-chunk flush was: whatever new
                    // material the old rate produced is transcribed
                    // as the segment's last chunk, and planning
                    // restarts at the new rate with no overlap across
                    // the seam (the fail-open equivalent of the old
                    // behaviour — the two texts simply join).
                    flushChunkRemainder(opId)
                    sampleRate = outRate
                    beginSegment(pcmBufferEndAbs(), sampleRate)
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
                if (mono.size < frameCount) mono = FloatArray(frameCount)
                for (i in 0 until frameCount) {
                    if (channelCount == 1) {
                        mono[i] = shortBuf.get() / 32768.0f
                    } else {
                        var sum = 0f
                        for (c in 0 until channelCount) {
                            sum += shortBuf.get() / 32768.0f
                        }
                        mono[i] = sum / channelCount
                    }
                }
                acceptDecodedSamples(mono, frameCount, opId)
            }

            codec.releaseOutputBuffer(outputBufferIndex, false)
        }

        flushChunkRemainder(opId)
    }

    /** Starts a fresh chunk-planning segment at the given absolute
     *  16 kHz position: buffer emptied, no previous chunk to splice
     *  against, and a resampler for the segment's source rate (none
     *  when the source already is the engine's rate). */
    private fun beginSegment(startAbs: Long, sourceRate: Int) {
        pcmBufferStartAbs = startAbs
        pcmBufferLen = 0
        segmentStartAbs = startAbs
        keptStartAbs = startAbs
        txStartAbs = startAbs
        prevChunkRawText = null
        resampler = if (sourceRate == TARGET_SAMPLE_RATE) {
            null
        } else {
            FileAudioChunks.StreamResampler(sourceRate, TARGET_SAMPLE_RATE)
        }
    }

    private fun pcmBufferEndAbs(): Long = pcmBufferStartAbs + pcmBufferLen

    /** Feeds one decoder buffer's worth of mono source-rate samples
     *  into the 16 kHz stream (through the resampler, unless the
     *  source already is 16 kHz) and into chunk planning. */
    @Throws(IOException::class)
    private fun acceptDecodedSamples(mono: FloatArray, count: Int, opId: Int) {
        val stream = resampler
        if (stream == null) {
            appendPcm(mono, count, opId)
        } else {
            val out = stream.append(mono, count)
            if (out.isNotEmpty()) appendPcm(out, out.size, opId)
        }
    }

    /** Appends 16 kHz PCM to the rolling buffer and dispatches a
     *  planned chunk whenever a full ~30 s of NEW material (since
     *  the kept start) has accumulated. Dispatching blocks on the
     *  chunk's result, exactly as the old fixed-cadence call did, so
     *  the decoder simply waits. */
    @Throws(IOException::class)
    private fun appendPcm(samples: FloatArray, count: Int, opId: Int) {
        // The trojan recorder's audio tee: the same 16 kHz stream
        // the chunk planner (and so the ASR) consumes, appended
        // sample for sample. Inert outside the trojan build.
        if (opId == trojanOpId) trojanSession?.appendPcmFloat(samples, count)
        ensureBufferCapacity(pcmBufferLen + count)
        System.arraycopy(samples, 0, pcmBuffer, pcmBufferLen, count)
        pcmBufferLen += count
        while (pcmBufferEndAbs() - keptStartAbs >= CHUNK_SAMPLES) {
            dispatchPlannedChunk(opId)
        }
    }

    /** Cuts one planned chunk at the ~30 s mark and transcribes it.
     *  Its kept span is [keptStartAbs, cut); its audio starts
     *  OVERLAP_SECONDS earlier (kept in the buffer as the next
     *  chunk's head), except for a segment's first chunk. */
    @Throws(IOException::class)
    private fun dispatchPlannedChunk(opId: Int) {
        val mark = keptStartAbs + CHUNK_SAMPLES
        val cut = chooseCutAbs(mark)
        dispatchChunk(txStartAbs, cut, opId)
        keptStartAbs = cut
        txStartAbs = maxOf(segmentStartAbs, cut - OVERLAP_SAMPLES)
        dropBufferBefore(txStartAbs)
    }

    /**
     * Fits the cut to silence: the quietest point of the last
     * [SPLIT_SEARCH_SECONDS] before the mark, over the raw 16 kHz
     * signal (the maintainer's sequence: silences are computed
     * before any ASR runs). The heuristic declares its limit, as the
     * spec demands — a mid-phrase hesitation is also silence, which
     * is what the overlap insures against — and when the search
     * range holds no trustworthy silence the cut falls on the exact
     * mark: trustworthy means the quietest window there is close to
     * the chunk's own noise floor (the quietest window of the whole
     * chunk span); a candidate still carrying [SPLIT_ENERGY_RATIO]×
     * the floor's energy is speech, not a pause.
     */
    private fun chooseCutAbs(mark: Long): Long {
        val split = FileAudioChunks.findQuietestSplit(
            pcmBuffer, relIndex(mark - SPLIT_SEARCH_SAMPLES), relIndex(mark)
        )
        val floorCenter = FileAudioChunks.findQuietestSplit(
            pcmBuffer, relIndex(keptStartAbs), relIndex(mark)
        )
        val splitEnergy = windowEnergy(split)
        val floorEnergy = windowEnergy(floorCenter)
        return if (splitEnergy <= floorEnergy * SPLIT_ENERGY_RATIO) {
            pcmBufferStartAbs + split
        } else {
            mark
        }
    }

    /** Energy (sum of squares) of the 100 ms window centred at the
     *  given buffer-relative index — the same window
     *  [FileAudioChunks.findQuietestSplit] scores. */
    private fun windowEnergy(centerRel: Int): Double {
        val half = FileAudioChunks.QUIETEST_WINDOW_SAMPLES / 2
        var total = 0.0
        for (j in centerRel - half until centerRel + half) {
            val s = pcmBuffer[j]
            total += s * s
        }
        return total
    }

    /** Transcribes the buffer span [fromAbs, toAbs) as one chunk
     *  whose KEPT span is [keptStartAbs, toAbs): the SRT cue and the
     *  splice are booked on the kept span, not on the (longer,
     *  overlapped) transcribed span. */
    @Throws(IOException::class)
    private fun dispatchChunk(fromAbs: Long, toAbs: Long, opId: Int) {
        val pcm = pcmBuffer.copyOfRange(relIndex(fromAbs), relIndex(toAbs))
        val cueStartMs = samplesToMs(keptStartAbs)
        val cueDurationMs = samplesToMs(toAbs) - cueStartMs
        transcribePreparedChunk(
            pcm, cueStartMs, cueDurationMs, fromAbs < keptStartAbs, opId
        )
    }

    /** End of a segment (end of stream, or a decoder format
     *  change): closes the resampler and transcribes whatever new
     *  material remains as the segment's last chunk. A remainder
     *  holding only the overlap tail — no new material — is not
     *  transcribed: it would re-hear the previous chunk for nothing.
     *  A file that never reaches the ~30 s mark is exactly this one
     *  remainder, so a short file takes the identical route (and,
     *  the resampler being sample-identical to the block resample,
     *  produces the identical transcript) as before F2-P5. */
    @Throws(IOException::class)
    private fun flushChunkRemainder(opId: Int) {
        val tail = resampler?.flush()
        if (tail != null && tail.isNotEmpty()) appendPcm(tail, tail.size, opId)
        if (pcmBufferEndAbs() > keptStartAbs) {
            val end = pcmBufferEndAbs()
            dispatchChunk(txStartAbs, end, opId)
            keptStartAbs = end
            txStartAbs = end
        }
    }

    private fun relIndex(abs: Long): Int = (abs - pcmBufferStartAbs).toInt()

    private fun samplesToMs(abs: Long): Long =
        Math.round(abs * 1000.0 / TARGET_SAMPLE_RATE)

    private fun dropBufferBefore(abs: Long) {
        val rel = relIndex(abs)
        if (rel <= 0) return
        System.arraycopy(pcmBuffer, rel, pcmBuffer, 0, pcmBufferLen - rel)
        pcmBufferLen -= rel
        pcmBufferStartAbs = abs
    }

    private fun ensureBufferCapacity(needed: Int) {
        if (needed <= pcmBuffer.size) return
        // Defensive only: the cut cadence bounds the retained span
        // to the chunk in course plus the overlap tail (~33 s), well
        // under the allocated 40 s; growing beats failing a user's
        // file if that bound is ever misjudged.
        var size = pcmBuffer.size
        while (size < needed) size *= 2
        pcmBuffer = pcmBuffer.copyOf(size)
    }

    /**
     * Transcribes one prepared chunk: 16 kHz PCM, already cut by the
     * chunk planner, with its KEPT span (the SRT cue's slice, and the
     * span its text is booked on) computed by the caller. The pending
     * cue/splice set is recorded before the cloud branch so a
     * cloud-transcribed chunk gets its cue too (its text never
     * reaches onTextTranscribed).
     */
    @Throws(IOException::class)
    private fun transcribePreparedChunk(
        pcm: FloatArray,
        cueStartMs: Long,
        cueDurationMs: Long,
        spliceWithPrevious: Boolean,
        opId: Int
    ) {
        if (pcm.isEmpty()) return

        pendingCueStartMs = cueStartMs
        pendingCueDurationMs = cueDurationMs
        pendingChunkSplice = spliceWithPrevious

        if (cloudActive) {
            // The ~30-second chunk cadence doubles as the cloud
            // request size: one 16 kHz mono WAV chunk is ~1 MB, far
            // under every provider's per-request limit (enforced again
            // in CloudAsrRequests.build); the overlap adds ~64 KB to
            // a request, irrelevant against the 25 MB limit. Any
            // failure flips the rest of the file — starting with this
            // chunk — back to the on-device engine, and the result
            // screen says so.
            try {
                val text = cloudClient?.transcribe(WavEncoder.encode(pcm, TARGET_SAMPLE_RATE))
                if (text != null) {
                    recordChunkResult(
                        text, cueStartMs, cueStartMs + cueDurationMs, spliceWithPrevious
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
            // A fully decoded file the ASR heard nothing in still
            // seals its trojan package (audio, empty texts): the
            // silence is the datum. Inert outside the trojan build.
            val session = trojanSession
            if (session != null && opId == trojanOpId) {
                trojanSession = null
                val meta = trojanFileMeta()
                meta["state"] = "no_speech"
                session.finish(null, "", null, emptyMap(), meta)
            }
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
            setStatus(getString(R.string.file_refining))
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
            setStatus(localisedStatusLine(status))
            if (status != null && status.startsWith("Error")) {
                uiState = uiState.copy(progressVisible = false)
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

        // The chunk planner's parameters (F2-P5), in 16 kHz samples.
        // A chunk is planned per CHUNK_SECONDS of NEW material; its
        // cut is searched in the last SPLIT_SEARCH_SECONDS before the
        // mark (half the engine's own 10 s search at its 60 s cap —
        // the same relative scale); the next chunk's audio starts
        // OVERLAP_SECONDS before the cut (at dictation pace ~5–7
        // words live in 2 s: enough for the splice to align on, at
        // ~+7 % ASR cost per chunk), and the splice may align at
        // most MAX_OVERLAP_WORDS words (headroom over the overlap's
        // word count, bounded so the plan's R6 corner stays narrow).
        private const val CHUNK_SAMPLES = CHUNK_SECONDS * TARGET_SAMPLE_RATE
        private const val SPLIT_SEARCH_SECONDS = 5
        private const val SPLIT_SEARCH_SAMPLES = SPLIT_SEARCH_SECONDS * TARGET_SAMPLE_RATE
        private const val OVERLAP_SECONDS = 2
        private const val OVERLAP_SAMPLES = OVERLAP_SECONDS * TARGET_SAMPLE_RATE
        private const val MAX_OVERLAP_WORDS = 12

        // The silence-fit's trust bound: a candidate cut whose
        // window still carries more than this multiple of the chunk's
        // own noise-floor energy is speech, not a pause, and the cut
        // falls on the exact mark instead.
        private const val SPLIT_ENERGY_RATIO = 16.0

        // Rolling-buffer capacity: the chunk in course (~30 s) plus
        // the overlap tail and a decoder batch of slack — 40 s of
        // 16 kHz float ≈ 2.6 MB, never the whole file.
        private const val PCM_BUFFER_CAPACITY_SAMPLES = 40 * TARGET_SAMPLE_RATE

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
