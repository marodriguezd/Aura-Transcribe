package dev.notune.transcribe;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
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
    private static final int TARGET_SAMPLE_RATE = 16000;
    private static final int CHUNK_SECONDS = 30;
    private static final int MAX_DURATION_SECONDS = 30 * 60;
    private static final long CHUNK_RESULT_TIMEOUT_MS = 10 * 60 * 1000L;

    static {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                Log.e(TAG, "Failed to load native libraries", t);
            } catch (Throwable ignored) {}
        }
    }

    private TextView statusText;
    private ProgressBar progressBar;
    private View progressArea;
    private ScrollView resultArea;
    private TextView resultText;
    private Button copyButton;

    private static final AtomicInteger NEXT_OP = new AtomicInteger(1);
    private volatile int currentOpId = 0;
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private volatile boolean decodeStarted = false;
    private final AtomicReference<String> chunkError = new AtomicReference<>(null);

    private static final class UserVisibleDecodeException extends IOException {
        UserVisibleDecodeException(String message) {
            super(message);
        }
    }

    private final List<String> chunkTexts = Collections.synchronizedList(new ArrayList<>());
    private volatile CountDownLatch pendingChunk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.transcribe_file_activity);

        View rootView = findViewById(R.id.root);
        if (rootView != null) {
            final int baseLeft = rootView.getPaddingLeft();
            final int baseTop = rootView.getPaddingTop();
            final int baseRight = rootView.getPaddingRight();
            final int baseBottom = rootView.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
                Insets insets = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                );
                v.setPadding(
                        baseLeft + insets.left,
                        baseTop + insets.top,
                        baseRight + insets.right,
                        baseBottom + insets.bottom);
                return windowInsets;
            });
        }

        statusText = findViewById(R.id.txt_status);
        progressBar = findViewById(R.id.progress_bar);
        progressArea = findViewById(R.id.progress_area);
        resultArea = findViewById(R.id.result_area);
        resultText = findViewById(R.id.txt_result);
        copyButton = findViewById(R.id.btn_copy);

        if (resultArea != null) {
            resultArea.setClipToOutline(true);
        }

        findViewById(R.id.btn_close).setOnClickListener(v -> cancelAndClose());
        findViewById(R.id.btn_cancel).setOnClickListener(v -> cancelCurrentOperation());

        copyButton.setOnClickListener(v -> {
            String text = resultText.getText().toString();
            if (!text.isEmpty()) {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText("Transcription", text);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    android.os.PersistableBundle extras = new android.os.PersistableBundle();
                    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                    clip.getDescription().setExtras(extras);
                }
                clipboard.setPrimaryClip(clip);
                Toast.makeText(this, getString(R.string.file_copied), Toast.LENGTH_SHORT).show();
            }
        });

        Uri audioUri = getAudioUri();
        if (audioUri == null) {
            statusText.setText(getString(R.string.file_error_no_audio_received));
            progressBar.setVisibility(View.GONE);
            return;
        }

        statusText.setText(getString(R.string.file_loading_model));
        initNative(this);
    }

    private void cancelCurrentOperation() {
        cancelRequested.set(true);
        currentOpId = NEXT_OP.incrementAndGet();
        try { cancelTranscription(); } catch (Throwable ignored) { }
        PostProcessor.cancelAllFor(this);
        progressArea.setVisibility(View.VISIBLE);
        resultArea.setVisibility(View.GONE);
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
        cancelRequested.set(true);
        currentOpId = NEXT_OP.incrementAndGet();
        try { cancelTranscription(); } catch (Throwable ignored) { }

        PostProcessor.cancelAllFor(this);
        super.onDestroy();
        try { cleanupNative(); } catch (Throwable t) {
 }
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
        cancelRequested.set(true);
        currentOpId = NEXT_OP.incrementAndGet();
        try { cancelTranscription(); } catch (Throwable ignored) { }
        PostProcessor.cancelAllFor(this);
        CountDownLatch latch = pendingChunk;
        if (latch != null) latch.countDown();
        decodeStarted = true;
        resultArea.setVisibility(View.GONE);
        copyButton.setVisibility(View.GONE);
        progressArea.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.VISIBLE);
        findViewById(R.id.btn_cancel).setVisibility(View.VISIBLE);
        statusText.setText(getString(R.string.file_decoding_audio));
        startDecodeAndTranscribe();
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
                statusText.setText(status);
                if (status != null && status.startsWith("Error")) {
                    progressBar.setVisibility(View.GONE);
                }
            }
        });
    }

    public void onTextTranscribed(String text, int opId) {
        if (opId != currentOpId) return;
        runOnUiThread(() -> {
            if (opId != currentOpId) return;
            if (text != null && !text.trim().isEmpty() && !isFinishing() && !isDestroyed()) {
                chunkTexts.add(text.trim());
            }

            CountDownLatch latch = pendingChunk;
            if (latch != null) latch.countDown();
        });
    }

    private void showResult(String text) {
        progressArea.setVisibility(View.GONE);
        resultArea.setVisibility(View.VISIBLE);
        copyButton.setVisibility(View.VISIBLE);
        resultText.setText(text);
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

        new Thread(() -> {
            try {
                runOnUiThread(() -> statusText.setText(getString(R.string.file_transcribing)));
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

    private long queryDeclaredSize(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) {
                    long size = cursor.getLong(index);
                    if (size > 0) return size;
                }
            }
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    private void showError(String message) {
        runOnUiThread(() -> {
            statusText.setText(message);
            progressBar.setVisibility(View.GONE);
        });
    }

    private void decodeAndTranscribeStreaming(Uri uri, int opId) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        File tempAudioFile = null;
        MediaCodec codec = null;
        try {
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

                        BoundedSourceCopy.copyToFile(
                                in, tempAudioFile,
                                BoundedSourceCopy.MAX_SOURCE_FILE_BYTES, declaredSize);
                        extractor.setDataSource(tempAudioFile.getAbsolutePath());
                        dataSourceSet = true;
                    }
                } catch (BoundedSourceCopy.SourceTooLargeException tooLarge) {
                    throw tooLarge;
                } catch (Throwable ignored) {}
            }

            if (!dataSourceSet) {
                String scheme = uri.getScheme();
                if (!"content".equalsIgnoreCase(scheme)
                        && !"android.resource".equalsIgnoreCase(scheme)) {
                    throw new IOException("Unsupported URI scheme: " + scheme);
                }
                extractor.setDataSource(this, uri, null);
            }

            int audioTrackIndex = -1;
            MediaFormat inputFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String trackMime = format.getString(MediaFormat.KEY_MIME);
                if (trackMime != null && trackMime.startsWith("audio/")) {
                    audioTrackIndex = i;
                    inputFormat = format;
                    break;
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                Log.e(TAG, "No audio track found");
                showError(getString(R.string.file_error_no_audio));
                return;
            }
            extractor.selectTrack(audioTrackIndex);

            String mime = inputFormat.getString(MediaFormat.KEY_MIME);
            int sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            if (channelCount < 1) channelCount = 1;
            if (sampleRate <= 0) {
                throw new IOException("Input declares an invalid sample rate: " + sampleRate);
            }
            Log.i(TAG, "Audio: mime=" + mime + " rate=" + sampleRate + " channels=" + channelCount);

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(inputFormat, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            long timeoutUs = 10000;
            float[] chunk = new float[CHUNK_SECONDS * sampleRate];
            int filled = 0;
            long totalSourceFrames = 0;

            while (!outputDone) {
                if (cancelRequested.get()) throw new CancellationException();

                if (!inputDone) {
                    int inputBufferIndex = codec.dequeueInputBuffer(timeoutUs);
                    if (inputBufferIndex >= 0) {
                        ByteBuffer inputBuffer = codec.getInputBuffer(inputBufferIndex);
                        int bytesRead = extractor.readSampleData(inputBuffer, 0);
                        if (bytesRead < 0) {
                            codec.queueInputBuffer(inputBufferIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            long presentationTimeUs = extractor.getSampleTime();
                            codec.queueInputBuffer(inputBufferIndex, 0, bytesRead,
                                    presentationTimeUs, 0);
                            extractor.advance();
                        }
                    }
                }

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

                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    outputDone = true;
                }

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
                            for (int c = 0; c < channelCount; c++) {
                                sum += shortBuf.get() / 32768.0f;
                            }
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

            if (filled > 0) {
                transcribeChunk(chunk, filled, sampleRate, opId);
            }
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            extractor.release();
            if (tempAudioFile != null) {
                tempAudioFile.delete();
            }
        }

        deliverAccumulated(opId);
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
                            throw new UserVisibleDecodeException(err);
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
                    showResult(out);
                }

                @Override
                public void onError(String error) {
                    if (opId != currentOpId || cancelRequested.get()
                            || isFinishing() || isDestroyed()) return;

                    if (BuildConfig.DEBUG) {
                        Log.w(TAG, "Post-process failed, showing raw text: " + error);
                    }
                    showResult(text);
                }
            });
        } else {
            showResult(text);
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
            statusText.setText(status);
            if (status != null && status.startsWith("Error")) {
                progressBar.setVisibility(View.GONE);
            }
        });
    }

    private native void initNative(TranscribeFileActivity activity);
    private native void cleanupNative();
    private native void transcribeAudio(float[] samples, int length, int opId);
    private native void cancelTranscription();
}
