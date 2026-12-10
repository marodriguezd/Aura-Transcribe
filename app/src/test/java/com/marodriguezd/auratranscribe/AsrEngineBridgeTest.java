package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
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
}
