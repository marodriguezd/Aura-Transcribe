package com.marodriguezd.auratranscribe;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.IntentCompat;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class TranscribeFileActivity extends AppCompatActivity {
    private static final String TAG = "OfflineVoiceInput";
    private static final String STATE_AUDIO_URI = "state_audio_uri";
    private static final String STATE_RESULT_TEXT = "state_result_text";
    private static final String STATE_RESULT_SRT = "state_result_srt";
    private static final int TARGET_SAMPLE_RATE = 16000;
    private static final int CHUNK_SECONDS = 30;
    private static final int MAX_DURATION_SECONDS = 30 * 60;
    private static final long CHUNK_RESULT_TIMEOUT_MS = 10 * 60 * 1000L;

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    private TextView statusText;
    private ProgressBar progressBar;
    private View progressArea;
    private ScrollView resultArea;
    private TextView resultText;
    private Button copyButton;
    private TextView engineNote;
    private View engineSettingsButton;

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
    private static final int CLOUD_NOTICE_NONE = 0;
    private static final int CLOUD_NOTICE_FELL_BACK = 1;
    private static final int CLOUD_NOTICE_NOT_CONFIGURED = 2;
    private volatile CloudAsrClient cloudClient;
    private volatile boolean cloudActive = false;
    private volatile int cloudNotice = CLOUD_NOTICE_NONE;
    private View resultActions;
    private Button saveSrtButton;
    private Button shareSrtButton;

    private static final AtomicInteger NEXT_OP = new AtomicInteger(1);
    private volatile int currentOpId = 0;
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private volatile boolean decodeStarted = false;
    private File tempAudioFile;
    private final AtomicReference<String> chunkError = new AtomicReference<>(null);

    private static final class UserVisibleDecodeException extends IOException {
        UserVisibleDecodeException(String message) {
            super(message);
        }
    }

    private final List<String> chunkTexts = Collections.synchronizedList(new ArrayList<>());
    private volatile CountDownLatch pendingChunk;

    // SRT export state. Cue granularity is the decode chunk: the pipeline
    // transcribes bounded 30 s chunks and the native callback carries no
    // finer per-segment timing, so each chunk's text becomes one cue spanning
    // that chunk's slice of the audio (the last chunk spans only its real
    // length). Chunk boundaries are tracked on the decode thread in
    // transcribeChunk; the cue for a chunk is recorded when its text arrives.
    private final List<SrtFormatter.Cue> srtCues = Collections.synchronizedList(new ArrayList<>());
    private volatile long pendingCueStartMs = 0;
    private volatile long pendingCueDurationMs = 0;
    private volatile long nextChunkStartMs = 0;
    private volatile String resultSrt = null;

    private final ActivityResultLauncher<String> srtSaveLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"),
                    uri -> {
                        if (uri != null) writeSrtTo(uri);
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.transcribe_file_activity);

        applyInsets(findViewById(R.id.root));
        bindViews();

        if (resultArea != null) resultArea.setClipToOutline(true);

        findViewById(R.id.btn_close).setOnClickListener(v -> cancelAndClose());
        findViewById(R.id.btn_cancel).setOnClickListener(v -> cancelCurrentOperation());
        copyButton.setOnClickListener(v -> copyResult());
        saveSrtButton.setOnClickListener(v -> saveSrt());
        shareSrtButton.setOnClickListener(v -> shareSrt());

        Uri audioUri = getAudioUri();
        if (audioUri == null) {
            showMissingAudio();
            return;
        }

        // Recreation (rotation, theme change): a finished transcript is the
        // one piece of work that cannot be recomputed cheaply, so it is
        // restored verbatim from the saved state — guarded by the audio URI
        // it belongs to — and the decode is not restarted. An in-flight
        // decode cannot be restored: onDestroy cancels the native operation
        // and drops the decoded chunks, so a recreation mid-decode falls
        // through to the normal flow below and re-decodes the file from the
        // start (the intent, and with it the audio URI, is redelivered).
        if (savedInstanceState != null
                && audioUri.toString().equals(savedInstanceState.getString(STATE_AUDIO_URI))) {
            String restoredResult = savedInstanceState.getString(STATE_RESULT_TEXT);
            if (restoredResult != null && !restoredResult.isEmpty()) {
                resultSrt = savedInstanceState.getString(STATE_RESULT_SRT);
                showResult(restoredResult);
                return;
            }
        }

        statusText.setText(getString(R.string.file_loading_model));
        initNative(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Uri audioUri = getAudioUri();
        if (audioUri != null) outState.putString(STATE_AUDIO_URI, audioUri.toString());
        // Only a finished result is saved; see onCreate for what a
        // recreation can and cannot restore.
        if (resultArea != null && resultArea.getVisibility() == View.VISIBLE
                && resultText != null) {
            outState.putString(STATE_RESULT_TEXT, resultText.getText().toString());
            if (resultSrt != null) outState.putString(STATE_RESULT_SRT, resultSrt);
        }
    }

    private void applyInsets(View rootView) {
        SystemBars.padKeepingBasePadding(rootView);
    }

    private void bindViews() {
        statusText = findViewById(R.id.txt_status);
        progressBar = findViewById(R.id.progress_bar);
        progressArea = findViewById(R.id.progress_area);
        resultArea = findViewById(R.id.result_area);
        resultText = findViewById(R.id.txt_result);
        copyButton = findViewById(R.id.btn_copy);
        engineNote = findViewById(R.id.txt_engine_note);
        engineSettingsButton = findViewById(R.id.btn_engine_settings);
        if (engineSettingsButton != null) {
            engineSettingsButton.setOnClickListener(v ->
                    startActivity(new Intent(this, ModelsActivity.class)));
        }
        resultActions = findViewById(R.id.result_actions);
        saveSrtButton = findViewById(R.id.btn_save_srt);
        shareSrtButton = findViewById(R.id.btn_share_srt);
    }

    /** The engine note and its "change engine" link live and hide together. */
    private void setEngineNoteVisible(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (engineNote != null) engineNote.setVisibility(visibility);
        if (engineSettingsButton != null) engineSettingsButton.setVisibility(visibility);
    }

    private void copyResult() {
        String text = resultText.getText().toString();
        if (text.isEmpty()) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("Transcription", text);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        UiNotify.shortToast(this, getString(R.string.file_copied));
    }

    private void saveSrt() {
        if (resultSrt == null || resultSrt.isEmpty()) return;
        srtSaveLauncher.launch(suggestedSrtName());
    }

    private void shareSrt() {
        if (resultSrt == null || resultSrt.isEmpty()) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, suggestedSrtName());
        share.putExtra(Intent.EXTRA_TEXT, resultSrt);
        startActivity(Intent.createChooser(share, getString(R.string.file_share_srt)));
    }

    private void writeSrtTo(Uri uri) {
        String srt = resultSrt;
        if (srt == null || srt.isEmpty()) return;
        new Thread(() -> {
            boolean ok;
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("No output stream for " + uri);
                out.write(srt.getBytes(StandardCharsets.UTF_8));
                ok = true;
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Could not write the .srt file", e);
                ok = false;
            }
            boolean saved = ok;
            runOnUiThread(() -> UiNotify.shortToast(this,
                    getString(saved ? R.string.srt_saved : R.string.srt_save_failed)));
        }, "srt-save").start();
    }

    /** The source file's display name with its extension swapped for .srt. */
    private String suggestedSrtName() {
        Uri audioUri = getAudioUri();
        String display = (audioUri != null)
                ? ModelImportHelper.queryDisplayName(getContentResolver(), audioUri) : null;
        if (display != null && !display.trim().isEmpty()) {
            String base = display.trim();
            int dot = base.lastIndexOf('.');
            if (dot > 0) base = base.substring(0, dot);
            if (!base.isEmpty()) return base + ".srt";
        }
        return "transcription.srt";
    }

    private void showMissingAudio() {
        statusText.setText(getString(R.string.file_error_no_audio_received));
        progressBar.setVisibility(View.GONE);
    }

    private void invalidateCurrentOperation() {
        cancelRequested.set(true);
        currentOpId = NEXT_OP.incrementAndGet();
        try { cancelTranscription(); } catch (Throwable ignored) { }
        CloudAsrClient client = cloudClient;
        if (client != null) client.cancelInFlight();
        PostProcessor.cancelAllFor(this);
    }

    private void cancelCurrentOperation() {
        invalidateCurrentOperation();
        progressArea.setVisibility(View.VISIBLE);
        resultArea.setVisibility(View.GONE);
        setEngineNoteVisible(false);
        resultActions.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        findViewById(R.id.btn_cancel).setVisibility(View.GONE);
        statusText.setText(getString(R.string.file_cancelled));
    }

    private void cancelAndClose() {
        cancelCurrentOperation();
        setResult(Activity.RESULT_CANCELED);
        finish();
    }

    @Override
    protected void onDestroy() {
        invalidateCurrentOperation();
        super.onDestroy();
        try { cleanupNative(); } catch (Throwable ignored) { }
    }

    private Uri getAudioUri() {
        Intent intent = getIntent();
        if (intent == null) return null;

        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            return IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class);
        } else if (Intent.ACTION_VIEW.equals(action)) {
            return intent.getData();
        }
        return null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri audioUri = getAudioUri();
        if (audioUri == null) {
            statusText.setText(getString(R.string.file_error_no_audio_received));
            progressBar.setVisibility(View.GONE);
            return;
        }
        invalidateCurrentOperation();
        CountDownLatch latch = pendingChunk;
        if (latch != null) latch.countDown();
        decodeStarted = true;
        resultArea.setVisibility(View.GONE);
        setEngineNoteVisible(false);
        copyButton.setVisibility(View.GONE);
        resultActions.setVisibility(View.GONE);
        progressArea.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.VISIBLE);
        findViewById(R.id.btn_cancel).setVisibility(View.VISIBLE);
        statusText.setText(getString(R.string.file_decoding_audio));
        startDecodeAndTranscribe();
    }

    /**
     * The localised line this screen shows for a raw engine status. The
     * engine's statuses are free-form English ("Transcribing...",
     * "Loading model <file>...", "Error: ..."): known states map to this
     * screen's own lines, and anything else — every engine error
     * included — becomes the localised failure line while the raw string
     * goes to the log.
     */
    private String localisedStatusLine(String status) {
        if (status == null) return null;
        if ("Transcribing...".equals(status)) {
            return getString(R.string.file_transcribing);
        }
        ModelStatusText.Kind kind = ModelStatusText.classify(status);
        switch (kind) {
            case READY:
                return getString(R.string.status_ready);
            case LOADING:
                return getString(R.string.file_loading_model);
            default:
                Log.w(TAG, "Engine reported a problem: " + status);
                return getString(R.string.file_error_transcription_failed);
        }
    }

    public void onStatusUpdate(String status) {
        runOnUiThread(() -> {
            if (cancelRequested.get() || isFinishing() || isDestroyed()) return;
            if (status != null && status.startsWith("Ready")) {
                if (!decodeStarted) {
                    decodeStarted = true;
                    statusText.setText(getString(R.string.file_decoding_audio));
                    startDecodeAndTranscribe();
                }
            } else {
                statusText.setText(localisedStatusLine(status));
                if (status != null && status.startsWith("Error")) progressBar.setVisibility(View.GONE);
            }
        });
    }

    public void onTextTranscribed(String text, int opId) {
        if (opId != currentOpId) return;
        // Snapshot this chunk's slice before posting: the decode thread only
        // advances to the next chunk after the latch below counts down.
        final long cueStartMs = pendingCueStartMs;
        final long cueEndMs = cueStartMs + pendingCueDurationMs;
        runOnUiThread(() -> {
            if (opId != currentOpId) return;
            if (text != null && !text.trim().isEmpty() && !isFinishing() && !isDestroyed()) {
                chunkTexts.add(text.trim());
                srtCues.add(new SrtFormatter.Cue(cueStartMs, cueEndMs, text.trim()));
            }

            CountDownLatch latch = pendingChunk;
            if (latch != null) latch.countDown();
        });
    }

    private void showResult(String text) {
        progressArea.setVisibility(View.GONE);
        resultArea.setVisibility(View.VISIBLE);
        resultActions.setVisibility(View.VISIBLE);
        boolean hasSrt = resultSrt != null && !resultSrt.isEmpty();
        saveSrtButton.setVisibility(hasSrt ? View.VISIBLE : View.GONE);
        shareSrtButton.setVisibility(hasSrt ? View.VISIBLE : View.GONE);
        resultText.setText(text);
        if (engineNote != null) {
            if (cloudNotice == CLOUD_NOTICE_FELL_BACK) {
                engineNote.setText(getString(R.string.file_cloud_fallback));
                setEngineNoteVisible(true);
            } else if (cloudNotice == CLOUD_NOTICE_NOT_CONFIGURED) {
                engineNote.setText(getString(R.string.file_cloud_not_configured));
                setEngineNoteVisible(true);
            } else {
                setEngineNoteVisible(false);
            }
        }
    }

    /**
     * {@link #showResult} plus the history hook (feat/history-complete):
     * only a freshly delivered transcript is recorded — the restored-result
     * path in onCreate calls showResult directly, so a recreation never
     * duplicates the entry.
     *
     * @param rawText the joined per-chunk transcript exactly as the ASR
     *        produced it (the same text the .srt cues are rendered from),
     *        before any post-processing; recorded alongside the result so
     *        the history can show what the pipeline changed.
     */
    private void showResultAndRecord(String text, String rawText) {
        DictationHistory.record(getApplicationContext(), text,
                DictationHistory.SURFACE_FILE, DictationHistory.UNKNOWN_DURATION_MS,
                rawText);
        showResult(text);
    }

    private void startDecodeAndTranscribe() {
        Uri audioUri = getAudioUri();
        if (audioUri == null) {
            statusText.setText(getString(R.string.file_error_no_audio));
            return;
        }

        final int opId = NEXT_OP.incrementAndGet();
        currentOpId = opId;
        cancelRequested.set(false);
        chunkError.set(null);
        chunkTexts.clear();
        srtCues.clear();
        nextChunkStartMs = 0;
        pendingCueStartMs = 0;
        pendingCueDurationMs = 0;
        resultSrt = null;

        new Thread(() -> {
            try {
                resolveCloudForOperation(opId);
                runOnUiThread(() -> statusText.setText(getString(cloudActive
                        ? R.string.file_cloud_transcribing : R.string.file_transcribing)));
                decodeAndTranscribeStreaming(audioUri, opId);
            } catch (CancellationException e) {
            } catch (BoundedSourceCopy.SourceTooLargeException tooLarge) {
                if (cancelRequested.get() || opId != currentOpId) return;
                Log.w(TAG, "Rejected a source larger than "
                        + BoundedSourceCopy.MAX_SOURCE_FILE_BYTES + " bytes");
                showError(getString(R.string.file_error_too_large));
            } catch (UserVisibleDecodeException e) {
                if (cancelRequested.get() || opId != currentOpId) return;
                showError(e.getMessage() != null ? e.getMessage() : getString(R.string.file_error_decode));
            } catch (Exception e) {
                if (cancelRequested.get() || opId != currentOpId) return;
                Log.e(TAG, "Error decoding audio", e);
                showError(getString(R.string.file_error_decode));
            }
        }, "file-decode").start();
    }

    /**
     * Resolves the cloud configuration for this operation on the decode
     * thread (credential reads never happen on the main thread; the
     * credential lane delivers through a latch). Cloud is used only when
     * the user selected it in Models AND a complete configuration with
     * an API key resolves; a selected-but-unconfigured cloud falls back
     * to the on-device engine for the whole file with a notice.
     */
    private void resolveCloudForOperation(int opId) {
        cloudActive = false;
        cloudNotice = CLOUD_NOTICE_NONE;
        cloudClient = null;
        SettingsManager settings = new SettingsManager(this);
        if (!settings.isCloudAsrEngineSelected()) return;

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<CloudAsrConfig> resolved = new AtomicReference<>(null);
        settings.readCloudAsrConfig(Runnable::run, config -> {
            resolved.set(config);
            latch.countDown();
        });
        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (cancelRequested.get() || opId != currentOpId) return;
        CloudAsrConfig config = resolved.get();
        if (config != null && config.isConfigured()) {
            cloudClient = new CloudAsrClient(config);
            cloudActive = true;
        } else {
            cloudNotice = CLOUD_NOTICE_NOT_CONFIGURED;
        }
    }

    private long queryDeclaredSize(Uri uri) {
        long size = ModelImportHelper.queryFileSize(getContentResolver(), uri);
        return size > 0 ? size : -1L;
    }

    private void showError(String message) {
        runOnUiThread(() -> {
            statusText.setText(message);
            progressBar.setVisibility(View.GONE);
        });
    }

    private void decodeAndTranscribeStreaming(Uri uri, int opId) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            pointExtractorAt(uri, extractor);
            MediaFormat inputFormat = selectAudioTrack(extractor);
            if (inputFormat == null) {
                Log.e(TAG, "No audio track found");
                showError(getString(R.string.file_error_no_audio));
                return;
            }
            String mime = inputFormat.getString(MediaFormat.KEY_MIME);
            int sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            if (channelCount < 1) channelCount = 1;
            if (sampleRate <= 0) throw new IOException("Input declares an invalid sample rate: " + sampleRate);
            Log.i(TAG, "Audio: mime=" + mime + " rate=" + sampleRate + " channels=" + channelCount);

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(inputFormat, null, null, 0);
            codec.start();

            pumpDecoder(codec, extractor, sampleRate, channelCount, opId);
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            extractor.release();
            if (tempAudioFile != null) {
                tempAudioFile.delete();
                tempAudioFile = null;
            }
        }
        deliverAccumulated(opId);
    }

    private void pointExtractorAt(Uri uri, MediaExtractor extractor) throws IOException {
        boolean dataSourceSet = false;
        try (AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (afd != null) {
                extractor.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                dataSourceSet = true;
            }
        } catch (Throwable ignored) {}
        if (!dataSourceSet) {
            long declaredSize = queryDeclaredSize(uri);
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    tempAudioFile = File.createTempFile("audio_decode_", ".tmp", getCacheDir());
                    BoundedSourceCopy.copyToFile(in, tempAudioFile,
                            BoundedSourceCopy.MAX_SOURCE_FILE_BYTES, declaredSize);
                    extractor.setDataSource(tempAudioFile.getAbsolutePath());
                    dataSourceSet = true;
                }
            } catch (BoundedSourceCopy.SourceTooLargeException tooLarge) {
                throw tooLarge;
            } catch (Throwable ignored) {}
        }
        if (dataSourceSet) return;
        String scheme = uri.getScheme();
        if (!"content".equalsIgnoreCase(scheme)
                && !"android.resource".equalsIgnoreCase(scheme)) {
            throw new IOException("Unsupported URI scheme: " + scheme);
        }
        extractor.setDataSource(this, uri, null);
    }

    private MediaFormat selectAudioTrack(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                extractor.selectTrack(i);
                return format;
            }
        }
        return null;
    }

    private void pumpDecoder(MediaCodec codec, MediaExtractor extractor, int initialRate,
                             int initialChannels, int opId) throws IOException {
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        boolean inputDone = false;
        boolean outputDone = false;
        long timeoutUs = 10000;
        int sampleRate = initialRate;
        int channelCount = initialChannels;
        float[] chunk = new float[CHUNK_SECONDS * sampleRate];
        int filled = 0;
        long totalSourceFrames = 0;

        while (!outputDone) {
            if (cancelRequested.get()) throw new CancellationException();

            if (!inputDone && feedInput(codec, extractor, timeoutUs)) inputDone = true;

            int outputBufferIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs);

            if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat outFormat = codec.getOutputFormat();
                int outRate = intOr(outFormat, MediaFormat.KEY_SAMPLE_RATE, sampleRate);
                int outChannels = intOr(outFormat, MediaFormat.KEY_CHANNEL_COUNT, channelCount);
                if (outRate > 0 && outRate != sampleRate) {
                    if (filled > 0) {
                        transcribeChunk(chunk, filled, sampleRate, opId);
                        filled = 0;
                    }
                    sampleRate = outRate;
                    chunk = new float[CHUNK_SECONDS * sampleRate];
                    Log.i(TAG, "Decoder output sample rate changed to " + sampleRate);
                }
                if (outChannels > 0) channelCount = outChannels;
                continue;
            }

            if (outputBufferIndex < 0) continue;

            if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;

            ByteBuffer outputBuffer = codec.getOutputBuffer(outputBufferIndex);
            if (outputBuffer != null && bufferInfo.size > 0) {
                outputBuffer.position(bufferInfo.offset);
                outputBuffer.limit(bufferInfo.offset + bufferInfo.size);

                ShortBuffer shortBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                int frameCount = shortBuf.remaining() / channelCount;
                totalSourceFrames += frameCount;
                if (FileAudioChunks.exceedsDurationCap(
                        totalSourceFrames, sampleRate, MAX_DURATION_SECONDS)) {
                    throw new UserVisibleDecodeException(getString(R.string.file_error_too_long));
                }
                for (int i = 0; i < frameCount; i++) {
                    if (channelCount == 1) {
                        chunk[filled++] = shortBuf.get() / 32768.0f;
                    } else {
                        float sum = 0f;
                        for (int c = 0; c < channelCount; c++) sum += shortBuf.get() / 32768.0f;
                        chunk[filled++] = sum / channelCount;
                    }
                    if (filled == chunk.length) {
                        transcribeChunk(chunk, filled, sampleRate, opId);
                        filled = 0;
                    }
                }
            }

            codec.releaseOutputBuffer(outputBufferIndex, false);
        }

        if (filled > 0) transcribeChunk(chunk, filled, sampleRate, opId);
    }

    private static boolean feedInput(MediaCodec codec, MediaExtractor extractor, long timeoutUs) {
        int inputBufferIndex = codec.dequeueInputBuffer(timeoutUs);
        if (inputBufferIndex < 0) return false;
        ByteBuffer inputBuffer = codec.getInputBuffer(inputBufferIndex);
        int bytesRead = extractor.readSampleData(inputBuffer, 0);
        if (bytesRead < 0) {
            codec.queueInputBuffer(inputBufferIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            return true;
        }
        codec.queueInputBuffer(inputBufferIndex, 0, bytesRead, extractor.getSampleTime(), 0);
        extractor.advance();
        return false;
    }

    private static int intOr(MediaFormat format, String key, int fallback) {
        try {
            Integer value = format.getInteger(key);
            return value != null ? value : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private void transcribeChunk(float[] source, int length, int sampleRate, int opId)
            throws IOException {
        float[] pcm = (sampleRate == TARGET_SAMPLE_RATE)
                ? Arrays.copyOf(source, length)
                : FileAudioChunks.resample(source, length, sampleRate, TARGET_SAMPLE_RATE);
        if (pcm.length == 0) return;

        // This chunk's slice of the source audio, for its SRT cue,
        // recorded before the cloud branch so a cloud-transcribed chunk
        // gets its cue too (its text never reaches onTextTranscribed). The chunk
        // array is filled at the source rate, so length frames are
        // length/sampleRate seconds regardless of the resampling above.
        pendingCueStartMs = nextChunkStartMs;
        pendingCueDurationMs = Math.round(length * 1000.0 / sampleRate);
        nextChunkStartMs += pendingCueDurationMs;

        if (cloudActive) {
            // The existing 30-second chunk cadence doubles as the cloud
            // request size: one 16 kHz mono WAV chunk is ~1 MB, far
            // under every provider's per-request limit (enforced again
            // in CloudAsrRequests.build). Any failure flips the rest of
            // the file — starting with this chunk — back to the
            // on-device engine, and the result screen says so.
            try {
                String text = cloudClient.transcribe(WavEncoder.encode(pcm, TARGET_SAMPLE_RATE));
                if (text != null && !text.trim().isEmpty()) {
                    chunkTexts.add(text.trim());
                    srtCues.add(new SrtFormatter.Cue(pendingCueStartMs,
                            pendingCueStartMs + pendingCueDurationMs, text.trim()));
                }
                return;
            } catch (CloudAsrRequests.CloudAsrException e) {
                Log.w(TAG, "Cloud transcription failed; falling back to the on-device "
                        + "model for the rest of this file: " + e.getMessage());
                cloudActive = false;
                cloudNotice = CLOUD_NOTICE_FELL_BACK;
            }
        }

        CountDownLatch latch = new CountDownLatch(1);
        chunkError.set(null);
        pendingChunk = latch;
        try {
            transcribeAudio(pcm, pcm.length, opId);

            long deadline = System.currentTimeMillis() + CHUNK_RESULT_TIMEOUT_MS;
            while (true) {
                if (cancelRequested.get() || opId != currentOpId) throw new CancellationException();
                try {
                    if (latch.await(200, TimeUnit.MILLISECONDS)) {
                        String err = chunkError.get();
                        if (err != null) {
                            // chunkError only ever holds a raw engine
                            // "Error: ..." string: log it and surface the
                            // localised failure line instead.
                            Log.w(TAG, "Chunk transcription failed: " + err);
                            throw new UserVisibleDecodeException(
                                    getString(R.string.file_error_transcription_failed));
                        }
                        return;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CancellationException();
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new UserVisibleDecodeException(getString(R.string.file_error_timeout));
                }
            }
        } finally {
            pendingChunk = null;
        }
    }

    private void deliverAccumulated(int opId) {
        String text;
        synchronized (chunkTexts) {
            text = FileAudioChunks.joinTranscripts(chunkTexts);
        }
        if (cancelRequested.get() || opId != currentOpId) return;
        if (text.isEmpty()) {
            showError(getString(R.string.file_error_no_speech));
            return;
        }
        runOnUiThread(() -> deliverTranscript(text, opId));
    }

    private void deliverTranscript(String text, int opId) {
        if (opId != currentOpId || cancelRequested.get() || isFinishing() || isDestroyed()) return;
        // The .srt is rendered from the raw per-chunk transcript: the cue
        // timings belong to those chunks, so a post-processed result (which
        // may reword the joined text) never rewrites the timed version.
        synchronized (srtCues) {
            resultSrt = SrtFormatter.format(new ArrayList<>(srtCues));
        }
        SettingsManager settings = new SettingsManager(this);

        if (settings.isPostProcessSwitchedOn()) {
            statusText.setText(getString(R.string.file_refining));
            final int ppOpId = opId;
            new PostProcessor(settings, new Handler(Looper.getMainLooper()),
                    () -> ppOpId == currentOpId && !isFinishing() && !isDestroyed(), this)
                    .process(text, new PostProcessor.PostProcessCallback() {
                @Override
                public void onSuccess(String refinedText) {
                    if (opId != currentOpId || cancelRequested.get()
                            || isFinishing() || isDestroyed()) return;
                    String out = (refinedText != null && !refinedText.trim().isEmpty())
                            ? refinedText : text;
                    showResultAndRecord(out, text);
                }

                @Override
                public void onError(String error) {
                    if (opId != currentOpId || cancelRequested.get()
                            || isFinishing() || isDestroyed()) return;

                    if (BuildConfig.DEBUG) Log.w(TAG, "Post-process failed, showing raw text: " + error);
                    showResultAndRecord(text, text);
                }
            });
        } else {
            showResultAndRecord(text, text);
        }
    }

    public void onStatusUpdate(String status, int opId) {
        if (opId != currentOpId) return;
        if (status != null && status.startsWith("Error")) {
            chunkError.compareAndSet(null, status);
            CountDownLatch latch = pendingChunk;
            if (latch != null) latch.countDown();
        }
        runOnUiThread(() -> {
            if (opId != currentOpId || isFinishing() || isDestroyed()) return;
            statusText.setText(localisedStatusLine(status));
            if (status != null && status.startsWith("Error")) progressBar.setVisibility(View.GONE);
        });
    }

    private native void initNative(TranscribeFileActivity activity);
    private native void cleanupNative();
    private native void transcribeAudio(float[] samples, int length, int opId);
    private native void cancelTranscription();
}
