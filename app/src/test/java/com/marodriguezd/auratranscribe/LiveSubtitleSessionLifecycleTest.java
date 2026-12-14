package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertTrue;

/**
 * Pins the live-subtitle session lifecycle invariants behind audit
 * findings M4–M7. {@code LiveSubtitleService} is Android-bound (no
 * Robolectric in this project), so the guards are pinned structurally,
 * like {@link PackActivationParityTest}; the queue half of M6 has plain
 * behavioural coverage in {@link SubtitleTranslationQueueTest}.
 */
public class LiveSubtitleSessionLifecycleTest {

    private static String service() throws IOException {
        return RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/LiveSubtitleService.java");
    }

    /** Body of the member starting at {@code signature}, up to the next member. */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("method is missing: " + signature, start >= 0);
        int end = -1;
        for (String marker : new String[]{"\n    private ", "\n    public ", "\n    @Override"}) {
            int candidate = source.indexOf(marker, start + signature.length());
            if (candidate > start && (end < 0 || candidate < end)) end = candidate;
        }
        assertTrue("method body must be followed by another member: " + signature, end > start);
        return source.substring(start, end);
    }

    @Test
    public void sessionStartRefusesToStackASecondSession() throws IOException {
        // M4: the start guard covers the zombie case (capture loop dead,
        // session not yet torn down), not only a session still recording.
        String body = methodBody(service(), "void startSubtitleSession(");
        assertTrue(body.contains("if (mSessionActive) return;"));
        assertTrue(body.contains("mSessionActive = true;"));
    }

    @Test
    public void audioLoopDeathTearsTheSessionDown() throws IOException {
        // M4: a capture loop that dies on its own must dismantle the
        // session (overlay, projection, native state), not zombify it.
        String source = service();
        assertTrue(methodBody(source, "void audioLoop(").contains("onAudioLoopEnded();"));
        String ended = methodBody(source, "void onAudioLoopEnded(");
        assertTrue(ended.contains("if (!mSessionActive || isRecording) return;"));
        assertTrue(ended.contains("stopSubtitleSession();"));
        assertTrue(ended.contains("stopSelf();"));
    }

    @Test
    public void nativeCallbacksAreGenerationGuarded() throws IOException {
        // M5: subtitle callbacks run under the session generation
        // captured at callback time, like the bubble's postForSession.
        String source = service();
        assertTrue(methodBody(source, "void onStatusUpdate(").contains("postForSession(gen,"));
        assertTrue(methodBody(source, "void onSubtitleText(").contains("postForSession(gen,"));
        String guard = methodBody(source, "void postForSession(");
        assertTrue(guard.contains("sessionGeneration != mSessionGeneration"));
    }

    @Test
    public void translationCallbacksCheckCurrencyBeforeApplying() throws IOException {
        // M6 (service side): both final-translation callbacks check
        // isCurrent before applying; the queue side is behavioural.
        String body = methodBody(service(), "void pumpTranslationQueue(");
        assertTrue(RepoSource.occurrences(body, "!mTranslationQueue.isCurrent(job)") >= 2);
    }

    @Test
    public void sessionStopIsIdempotentWithOneNativeCleanup() throws IOException {
        // M7: releaseProjection fires the projection's own onStop, which
        // posts a second stop, and onDestroy stops again — only the
        // first stop per session may reach the native cleanup.
        String body = methodBody(service(), "void stopSubtitleSession(");
        int guard = body.indexOf("if (!mSessionActive) return;");
        int cleanup = body.indexOf("cleanupNative()");
        assertTrue("stop must be guarded by the session-active flag", guard >= 0);
        assertTrue("the native cleanup must sit behind the guard", cleanup > guard);
    }

    @Test
    public void projectionStopStillDismantlesALiveSession() throws IOException {
        // M7's other half: when the system stops the projection on its
        // own, its onStop must still tear the (active) session down.
        String body = methodBody(service(), "boolean obtainMediaProjection(");
        assertTrue(body.contains("stopSubtitleSession();"));
        assertTrue(body.contains("stopSelf();"));
    }
}
