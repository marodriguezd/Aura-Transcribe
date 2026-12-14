package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AsrEngineBridgeTest {

    @Before
    @After
    public void resetNativeFlag() {
        AsrEngineBridge.resetForTest(false);
    }

    @Test
    public void unloadIsANoOpUntilTheNativeLibraryIsMarkedLoaded() {
        assertFalse(AsrEngineBridge.wasNativeLoadedForTest());
        assertFalse(AsrEngineBridge.unloadIfIdle());
        assertFalse(AsrEngineBridge.wasNativeLoadedForTest());

        AsrEngineBridge.markNativeLoaded();
        assertTrue(AsrEngineBridge.wasNativeLoadedForTest());
        assertFalse("no native library exists on the host JVM", AsrEngineBridge.unloadIfIdle());
    }

    @Test
    public void isScratchCommandIsFalseWithoutTheNativeLibrary() {
        assertFalse(AsrEngineBridge.isScratchCommand("borra eso"));
        assertFalse(AsrEngineBridge.isScratchCommand(null));
        assertFalse(AsrEngineBridge.isScratchCommand(""));

        AsrEngineBridge.markNativeLoaded();
        // Marked loaded but no native library exists on the host JVM:
        // the link failure is swallowed and the answer stays false — a
        // detection problem must never delete user text.
        assertFalse(AsrEngineBridge.isScratchCommand("borra eso"));
    }

    @Test
    public void correctFinalTextIsIdentityWithoutTheNativeLibrary() {
        // Not loaded: the final dictionary stage must not even try.
        assertEquals("mi arma", AsrEngineBridge.correctFinalText("mi arma"));

        AsrEngineBridge.markNativeLoaded();
        // Marked loaded but no native library exists on the host JVM:
        // the link failure is swallowed and the text survives unchanged —
        // a dictionary problem never costs the user their dictation.
        assertEquals("mi arma", AsrEngineBridge.correctFinalText("mi arma"));
        assertNull(AsrEngineBridge.correctFinalText(null));
        assertEquals("", AsrEngineBridge.correctFinalText(""));
    }
}
