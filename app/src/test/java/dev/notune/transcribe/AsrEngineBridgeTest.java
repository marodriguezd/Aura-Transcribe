package dev.notune.transcribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * JVM unit tests for {@link AsrEngineBridge}: verifies that {@code unloadIfIdle()}
 * is a strict no-op when the native ASR library has never been marked loaded, and
 * fails closed (returns {@code false}) on the host JVM when JNI symbols are absent.
 */
public class AsrEngineBridgeTest {

    @Before
    public void setUp() {
        AsrEngineBridge.resetForTest(false);
    }

    @After
    public void tearDown() {
        AsrEngineBridge.resetForTest(false);
    }

    @Test
    public void unloadIfIdleIsStrictNoOpBeforeNativeLoaded() {
        assertFalse(AsrEngineBridge.wasNativeLoadedForTest());
        assertFalse(AsrEngineBridge.unloadIfIdle());
        assertFalse(AsrEngineBridge.wasNativeLoadedForTest());
    }

    @Test
    public void markNativeLoadedUpdatesFlagAndHandlesMissingJniGracefully() {
        AsrEngineBridge.markNativeLoaded();
        assertTrue(AsrEngineBridge.wasNativeLoadedForTest());
        // On plain JVM there is no libandroid_transcribe_app.so loaded:
        // UnsatisfiedLinkError must be caught and return false.
        assertFalse(AsrEngineBridge.unloadIfIdle());

        AsrEngineBridge.resetForTest(false);
        assertFalse(AsrEngineBridge.wasNativeLoadedForTest());
    }
}
