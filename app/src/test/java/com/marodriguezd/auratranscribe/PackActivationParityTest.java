package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertTrue;

/**
 * A pack is a complete pipeline configuration: activating one must leave
 * post-processing switched on with the local provider selected, on every
 * activation route. The download route ({@code ModelDownloadService}) and
 * the already-installed route ({@code ModelsActivity.activatePackLocally})
 * once diverged — the local route never enabled post-processing, so the
 * pack silently behaved like a plain model download. The routes are
 * Android-bound (no Robolectric in this project), so the parity is pinned
 * structurally, like {@link StartupMigrationOrderingTest}. The local route's
 * activation body is {@code activatePackLocallyOnIoLane}: the entry point
 * only dispatches it to the I/O lane, because the activation writes markers
 * with fsync and must not run on the click thread (audit B10).
 */
public class PackActivationParityTest {

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("method is missing: " + signature, start >= 0);
        int end = source.indexOf("\n    private ", start + signature.length());
        assertTrue("method body must be followed by another member: " + signature, end > start);
        return source.substring(start, end);
    }

    private static void assertFullPackActivation(String body, String route) {
        int provider = body.indexOf("setProviderId(SettingsManager.PROVIDER_LOCAL_LLM)");
        int enabled = body.indexOf("setPostProcessEnabled(true)");
        assertTrue(route + " must select the local_llm provider", provider >= 0);
        assertTrue(route + " must switch post-processing on", enabled >= 0);
        assertTrue(route + " must select the provider before enabling post-processing,"
                + " because enabling is gated on the provider being available",
                enabled > provider);
        assertTrue(route + " must set the companion LLM active",
                body.contains("setActiveModel("));
    }

    @Test
    public void localPackActivationEnablesPostProcessing() throws IOException {
        String activity = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/ModelsActivity.kt");
        assertFullPackActivation(
                methodBody(activity, "fun activatePackLocallyOnIoLane("),
                "activatePackLocally");
    }

    @Test
    public void downloadPackActivationEnablesPostProcessing() throws IOException {
        String service = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/ModelDownloadService.kt");
        assertFullPackActivation(
                methodBody(service, "fun activatePack("), "ModelDownloadService.activatePack");
    }
}
