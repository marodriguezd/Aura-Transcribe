package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins the ViewTree-owner placement behind the 1.3.0 IME crash
 * (device, A059): showing the keyboard threw
 * {@code IllegalStateException: ViewTreeLifecycleOwner not found from
 * …/android:id/parentPanel} inside {@code setInputView}, on every
 * show.
 *
 * <p>The mechanism, verified against the compose-ui 1.13.1 /
 * lifecycle 2.10.0 bytecode: creating a composition at attach
 * resolves the window recomposer first, and that resolution anchors
 * at the direct child of {@code android.R.id.content} — in the IME
 * window the framework's {@code parentPanel}, one level
 * <b>above</b> the view the service returns — and walks up from
 * there only, so owners tagged on the returned {@code ComposeView}
 * itself are below the anchor and invisible to it. An
 * {@code InputMethodService} is a plain {@code Service}: unlike a
 * {@code ComponentActivity}, nothing installs owners on its window's
 * decor chain. The fix returns the {@code ComposeView} inside
 * {@code ImeInputAnchorFrame}, whose {@code onAttachedToWindow} —
 * which the parent's attach dispatch runs before the child's —
 * installs the host as the three owners on that anchor.
 *
 * <p>The overlay surfaces need no frame and are pinned as-is: their
 * host view is added straight to the {@code WindowManager}, so it
 * <b>is</b> its own anchor and the tags on it resolve on the first
 * step of the same walk — the pattern the bubble proved on device.
 * Wrapping one of them in a container later would silently move its
 * anchor above its tags and re-arm this crash family there, so the
 * direct {@code addView} hand-offs are guarded here too.
 *
 * <p>{@code RustInputMethodService} and the hosts are Android-bound
 * (no Robolectric in this project), so the guards are pinned
 * structurally, like {@link LiveSubtitleSessionLifecycleTest}. The
 * residual risk is stated plainly: these pins prove the code shape,
 * not the runtime attach dispatch — only a device or emulator run
 * exercises that, and the hotfix's device re-test covers it.
 */
public class ImeComposeOwnerAnchorTest {

    private static final String IME_DIR =
            "app/src/main/java/com/marodriguezd/auratranscribe/ui/ime/";

    private static String service() throws IOException {
        return RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/RustInputMethodService.kt");
    }

    private static String host() throws IOException {
        return RepoSource.read(IME_DIR + "ImeComposeHost.kt");
    }

    private static String frame() throws IOException {
        return RepoSource.read(IME_DIR + "ImeInputAnchorFrame.kt");
    }

    /** Body of the member starting at {@code signature}, up to the next member. */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("method is missing: " + signature, start >= 0);
        int end = -1;
        for (String marker : new String[]{"\n    private ", "\n    fun ", "\n    override ",
                "\n    @RequiresApi"}) {
            int candidate = source.indexOf(marker, start + signature.length());
            if (candidate > start && (end < 0 || candidate < end)) end = candidate;
        }
        assertTrue("method body must be followed by another member: " + signature, end > start);
        return source.substring(start, end);
    }

    @Test
    public void theServiceReturnsTheAnchorFrameNotTheBareComposeView() throws IOException {
        // The 1.3.0 crash shape: `return host.view` hands the
        // framework a ComposeView whose tags sit below the window
        // anchor the attach-time lookup starts from.
        String body = methodBody(service(), "override fun onCreateInputView(): View {");
        assertTrue(body.contains("return host.inputView"));
        assertFalse("the bare ComposeView must never be returned",
                body.contains("return host.view"));
    }

    @Test
    public void theHostBuildsTheFrameAroundItsComposeView() throws IOException {
        String source = host();
        assertTrue(source.contains(
                "val inputView: View = ImeInputAnchorFrame(context, this, view)"));
        // The frame's initializer dereferences `view`, so the
        // ComposeView must be constructed first.
        assertTrue(source.indexOf("val view: ComposeView")
                < source.indexOf("val inputView: View"));
    }

    @Test
    public void theFrameInstallsAllThreeOwnersOnTheAnchorAtAttach() throws IOException {
        String body = methodBody(frame(), "override fun onAttachedToWindow() {");
        assertTrue(body.contains("anchor.setViewTreeLifecycleOwner(owner)"));
        assertTrue(body.contains("anchor.setViewTreeViewModelStoreOwner(owner)"));
        assertTrue(body.contains("anchor.setViewTreeSavedStateRegistryOwner(owner)"));
    }

    @Test
    public void theFrameDerivesTheAnchorTheWayComposeDoes() throws IOException {
        // The anchor is the direct child of android.R.id.content (the
        // topmost view if the chain ends first), reached with the
        // view-tree parent for the first hop — the derivation
        // WindowRecomposer's getContentChild performs. Anchoring
        // anywhere lower re-arms the crash; anywhere higher is not
        // ours to tag.
        String source = frame();
        assertTrue(source.contains("android.R.id.content"));
        assertTrue(source.contains("getParentOrViewTreeDisjointParent"));
    }

    @Test
    public void theFramePreservesTheInputViewGeometry() throws IOException {
        // setInputView imposed MATCH_PARENT x WRAP_CONTENT on the
        // ComposeView directly; inside the frame the child must keep
        // exactly that, or the keyboard's height behaviour changes.
        assertTrue(frame().contains(
                "LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)"));
    }

    @Test
    public void theComposeViewKeepsItsOwnOwnerTags() throws IOException {
        // The composition-time lookups (LocalLifecycleOwner and
        // friends) walk up from inside the composition and are
        // answered by the ComposeView's own tags; the frame covers
        // only the attach-time window-recomposer resolution. Both
        // levels stay.
        String source = host();
        assertTrue(source.contains("setViewTreeLifecycleOwner(this@ImeComposeHost)"));
        assertTrue(source.contains("setViewTreeViewModelStoreOwner(this@ImeComposeHost)"));
        assertTrue(source.contains("setViewTreeSavedStateRegistryOwner(this@ImeComposeHost)"));
    }

    @Test
    public void overlayHostsStayWindowRootsSoTheirOwnTagsAnchor() throws IOException {
        // Bubble pill and expanded card: one host view, added
        // directly to the WindowManager — it is its own anchor.
        String bubble = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.kt");
        assertTrue(bubble.contains("mOverlayView = host.view"));
        assertTrue(bubble.contains("addView(mOverlayView, mParams)"));
        // Live subtitles: same direct hand-off.
        String subtitles = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/LiveSubtitleService.kt");
        assertTrue(subtitles.contains("windowManager.addView(host.view, params)"));
        // Bubble dismiss target: same direct hand-off.
        String dismiss = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/OverlayDismissTarget.kt");
        assertTrue(dismiss.contains("wm.addView(view, params)"));
    }
}
