package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The ML Kit subtitle translator's bookkeeping, driven through a fake
 * {@link OnDeviceSubtitleTranslator.Backend}: download-on-demand per
 * pair, visible pair states, failure latching and generation guards —
 * the degradation contract {@code LiveSubtitleService} relies on
 * (subtitles never block on translation).
 */
public class OnDeviceSubtitleTranslatorTest {

    private static final class FakeClient implements OnDeviceSubtitleTranslator.Backend.Client {
        boolean downloadSucceeds = true;
        boolean deferDownload = false;
        OnDeviceSubtitleTranslator.Backend.ResultCallback pendingDownload;
        int downloadCalls = 0;
        int translateCalls = 0;
        boolean closed = false;
        Throwable translateError = null;

        @Override
        public void downloadModel(OnDeviceSubtitleTranslator.Backend.ResultCallback callback) {
            downloadCalls++;
            if (deferDownload) {
                pendingDownload = callback;
            } else if (downloadSucceeds) {
                callback.onResult(true, null);
            } else {
                callback.onResult(false, new RuntimeException("download failed"));
            }
        }

        @Override
        public void translate(String text, OnDeviceSubtitleTranslator.Backend.TextCallback cb) {
            translateCalls++;
            if (translateError != null) {
                cb.onResult(null, translateError);
            } else {
                cb.onResult("T:" + text, null);
            }
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class FakeBackend implements OnDeviceSubtitleTranslator.Backend {
        boolean available = true;
        boolean returnNullClient = false;
        boolean throwOnCreate = false;
        final FakeClient client = new FakeClient();
        int createCalls = 0;

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public Client createClient(String sourceCode, String targetCode) {
            createCalls++;
            if (throwOnCreate) throw new RuntimeException("create failed");
            return returnNullClient ? null : client;
        }
    }

    private static final class RecordingCallback implements SubtitleTranslator.Callback {
        final List<String> successes = new ArrayList<>();
        final List<Throwable> failures = new ArrayList<>();
        int unavailableCalls = 0;

        @Override
        public void onSuccess(String translatedText) {
            successes.add(translatedText);
        }

        @Override
        public void onFailure(Throwable error) {
            failures.add(error);
        }

        @Override
        public void onUnavailable() {
            unavailableCalls++;
        }
    }

    private static final class RecordingPrewarm
            implements OnDeviceSubtitleTranslator.PrewarmCallback {
        int ready = 0;
        int unavailable = 0;
        int downloading = 0;

        @Override public void onReady() { ready++; }
        @Override public void onUnavailable() { unavailable++; }
        @Override public void onDownloading() { downloading++; }
    }

    @Test
    public void emptyAndSameLanguagePassThrough() {
        FakeBackend backend = new FakeBackend();
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("", "en", "es", cb);
        translator.translate("hello", "en", "en", cb);
        translator.translate("hello", null, "es", cb);

        assertEquals(3, cb.successes.size());
        assertEquals(0, backend.createCalls);
        assertTrue(cb.failures.isEmpty());
    }

    @Test
    public void unavailableBackendReportsUnavailableAndFailure() {
        FakeBackend backend = new FakeBackend();
        backend.available = false;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hello", "en", "es", cb);

        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertTrue(cb.successes.isEmpty());
        assertEquals(OnDeviceSubtitleTranslator.PairState.UNAVAILABLE,
                translator.pairState("en", "es"));
    }

    @Test
    public void firstTranslateDownloadsThenTranslates() {
        FakeBackend backend = new FakeBackend();
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hola", "es", "en", cb);

        assertEquals(1, backend.client.downloadCalls);
        assertEquals(1, backend.client.translateCalls);
        assertEquals(1, cb.successes.size());
        assertEquals("T:hola", cb.successes.get(0));
        assertEquals(OnDeviceSubtitleTranslator.PairState.READY,
                translator.pairState("es", "en"));
    }

    @Test
    public void downloadedPairSkipsTheDownload() {
        FakeBackend backend = new FakeBackend();
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);

        translator.translate("hola", "es", "en", new RecordingCallback());
        RecordingCallback cb = new RecordingCallback();
        translator.translate("mundo", "es", "en", cb);

        assertEquals(1, backend.client.downloadCalls);
        assertEquals(2, backend.client.translateCalls);
        assertEquals("T:mundo", cb.successes.get(0));
    }

    @Test
    public void downloadFailureLatchesThePairAsFailed() {
        FakeBackend backend = new FakeBackend();
        backend.client.downloadSucceeds = false;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hola", "es", "en", cb);

        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertTrue(cb.successes.isEmpty());
        assertEquals(OnDeviceSubtitleTranslator.PairState.FAILED,
                translator.pairState("es", "en"));

        // A failed pair is not retried within the session: the next
        // request reports unavailability without a new download attempt.
        RecordingCallback cb2 = new RecordingCallback();
        translator.translate("mundo", "es", "en", cb2);
        assertEquals(1, backend.client.downloadCalls);
        assertEquals(1, cb2.unavailableCalls);
        assertEquals(1, cb2.failures.size());
    }

    @Test
    public void translateFailureReportsUnavailableAndFailure() {
        FakeBackend backend = new FakeBackend();
        backend.client.translateError = new RuntimeException("engine error");
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hola", "es", "en", cb);

        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertTrue(cb.successes.isEmpty());
    }

    @Test
    public void unsupportedPairReportsUnavailable() {
        FakeBackend backend = new FakeBackend();
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hello", "xx", "es", cb);

        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertEquals(0, backend.createCalls);
    }

    @Test
    public void brokenBackendLatchesThePairAsFailed() {
        FakeBackend backend = new FakeBackend();
        backend.throwOnCreate = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hola", "es", "en", cb);

        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertEquals(OnDeviceSubtitleTranslator.PairState.FAILED,
                translator.pairState("es", "en"));
    }

    @Test
    public void cancelAllInvalidatesAnInFlightDownload() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();

        translator.translate("hola", "es", "en", cb);
        assertEquals(OnDeviceSubtitleTranslator.PairState.DOWNLOADING,
                translator.pairState("es", "en"));

        translator.cancelAll();
        assertTrue(backend.client.closed);
        backend.client.pendingDownload.onResult(true, null);

        // The stale completion must not deliver a translation.
        assertTrue(cb.successes.isEmpty());
        assertTrue(cb.failures.isEmpty());
        assertEquals(OnDeviceSubtitleTranslator.PairState.UNKNOWN,
                translator.pairState("es", "en"));
    }

    @Test
    public void prewarmReportsDownloadingThenReady() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingPrewarm cb = new RecordingPrewarm();

        translator.prewarm("en", "es", cb);

        assertEquals(1, cb.downloading);
        assertEquals(0, cb.ready);
        backend.client.pendingDownload.onResult(true, null);
        assertEquals(1, cb.ready);
        assertEquals(0, cb.unavailable);
        assertEquals(OnDeviceSubtitleTranslator.PairState.READY,
                translator.pairState("en", "es"));
    }

    @Test
    public void prewarmReportsUnavailableOnDownloadFailure() {
        FakeBackend backend = new FakeBackend();
        backend.client.downloadSucceeds = false;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingPrewarm cb = new RecordingPrewarm();

        translator.prewarm("en", "es", cb);

        assertEquals(1, cb.downloading);
        assertEquals(1, cb.unavailable);
        assertEquals(0, cb.ready);
    }

    @Test
    public void prewarmSameLanguageIsImmediatelyReady() {
        OnDeviceSubtitleTranslator translator =
                new OnDeviceSubtitleTranslator(new FakeBackend());
        RecordingPrewarm cb = new RecordingPrewarm();

        translator.prewarm("en", "en", cb);

        assertEquals(1, cb.ready);
        assertEquals(0, cb.downloading);
    }

    @Test
    public void concurrentTranslatesShareOneDownload() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb1 = new RecordingCallback();
        RecordingCallback cb2 = new RecordingCallback();

        translator.translate("hola", "es", "en", cb1);
        translator.translate("mundo", "es", "en", cb2);

        // The second request joins the in-flight download instead of
        // launching a duplicate on the same client.
        assertEquals(1, backend.client.downloadCalls);
        assertTrue(cb1.successes.isEmpty());
        assertTrue(cb2.successes.isEmpty());

        backend.client.pendingDownload.onResult(true, null);

        // The one download serves both waiters, each with its own text.
        assertEquals(1, cb1.successes.size());
        assertEquals("T:hola", cb1.successes.get(0));
        assertEquals(1, cb2.successes.size());
        assertEquals("T:mundo", cb2.successes.get(0));
        assertEquals(2, backend.client.translateCalls);
        assertEquals(OnDeviceSubtitleTranslator.PairState.READY,
                translator.pairState("es", "en"));
    }

    @Test
    public void prewarmJoinsAnInFlightTranslateDownload() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();
        RecordingPrewarm prewarm = new RecordingPrewarm();

        translator.translate("hola", "es", "en", cb);
        translator.prewarm("es", "en", prewarm);

        assertEquals(1, backend.client.downloadCalls);
        assertEquals(1, prewarm.downloading);

        backend.client.pendingDownload.onResult(true, null);

        assertEquals(1, cb.successes.size());
        assertEquals(1, prewarm.ready);
        assertEquals(0, prewarm.unavailable);
    }

    @Test
    public void secondPrewarmWhileDownloadingDoesNotRedownload() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingPrewarm first = new RecordingPrewarm();
        RecordingPrewarm second = new RecordingPrewarm();

        translator.prewarm("en", "es", first);
        translator.prewarm("en", "es", second);

        assertEquals(1, backend.client.downloadCalls);

        backend.client.pendingDownload.onResult(true, null);

        assertEquals(1, first.ready);
        assertEquals(1, second.ready);
    }

    @Test
    public void sharedDownloadFailureServesEveryWaiter() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb = new RecordingCallback();
        RecordingPrewarm prewarm = new RecordingPrewarm();

        translator.translate("hola", "es", "en", cb);
        translator.prewarm("es", "en", prewarm);
        assertEquals(1, backend.client.downloadCalls);

        backend.client.pendingDownload.onResult(false, new RuntimeException("boom"));

        // No waiter is left hanging: the translate reports
        // unavailable + failure and the prewarm reports unavailable.
        assertEquals(1, cb.unavailableCalls);
        assertEquals(1, cb.failures.size());
        assertTrue(cb.successes.isEmpty());
        assertEquals(1, prewarm.unavailable);
        assertEquals(0, prewarm.ready);
        assertEquals(OnDeviceSubtitleTranslator.PairState.FAILED,
                translator.pairState("es", "en"));
    }

    @Test
    public void staleCompletionDoesNotDisturbTheNewDownload() {
        FakeBackend backend = new FakeBackend();
        backend.client.deferDownload = true;
        OnDeviceSubtitleTranslator translator = new OnDeviceSubtitleTranslator(backend);
        RecordingCallback cb1 = new RecordingCallback();

        translator.translate("hola", "es", "en", cb1);
        OnDeviceSubtitleTranslator.Backend.ResultCallback staleDownload =
                backend.client.pendingDownload;

        translator.cancelAll();

        RecordingCallback cb2 = new RecordingCallback();
        translator.translate("mundo", "es", "en", cb2);
        assertEquals(2, backend.client.downloadCalls);
        assertEquals(OnDeviceSubtitleTranslator.PairState.DOWNLOADING,
                translator.pairState("es", "en"));

        // The cancelled session's download completes late: it must
        // neither serve the new waiter nor clear its downloading state.
        staleDownload.onResult(true, null);
        assertTrue(cb2.successes.isEmpty());
        assertEquals(OnDeviceSubtitleTranslator.PairState.DOWNLOADING,
                translator.pairState("es", "en"));

        backend.client.pendingDownload.onResult(true, null);
        assertEquals(1, cb2.successes.size());
        assertEquals("T:mundo", cb2.successes.get(0));
        assertEquals(OnDeviceSubtitleTranslator.PairState.READY,
                translator.pairState("es", "en"));
    }
}
