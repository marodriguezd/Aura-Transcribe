package com.marodriguezd.auratranscribe;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LocalLlmBridgeTest {

    private List<String> loadCalls;

    @Before
    public void setUp() {
        loadCalls = new ArrayList<>();
        LocalLlmBridge.resetForTest(name -> {
            loadCalls.add(name);
            throw new UnsatisfiedLinkError("simulated missing native lib: " + name);
        });
    }

    @After
    public void tearDown() {
        LocalLlmBridge.resetForTest(null);
    }

    @Test
    public void unloadIsANoOpBeforeAnyLoadAttempt() {
        LocalLlmBridge.unloadIfLoaded();
        LocalLlmBridge.unload();
        LocalLlmBridge.cancel();

        assertFalse(LocalLlmBridge.isLibraryLoadedForTest());
        assertFalse(LocalLlmBridge.wasLoadAttemptedForTest());
        assertTrue(loadCalls.isEmpty());
    }

    @Test
    public void missingNativeLibraryFailsGracefullyAfterOneLoadAttempt() {
        assertFalse(LocalLlmBridge.isNativeAvailable());
        assertTrue(LocalLlmBridge.wasLoadAttemptedForTest());
        assertFalse(LocalLlmBridge.isLibraryLoadedForTest());
        assertEquals(List.of("c++_shared", "aura_llm"), loadCalls);

        assertFalse(LocalLlmBridge.loadModel("/tmp/model.gguf", 4, 2048));
        assertNull(LocalLlmBridge.generate("system", "hello world", 128));
        assertEquals("dlopen must be attempted once, not per call", 2, loadCalls.size());
    }

    @Test
    public void emptyInputsShortCircuitBeforeTouchingTheNativeLibrary() {
        assertFalse(LocalLlmBridge.loadModel(null, 4, 2048));
        assertFalse(LocalLlmBridge.loadModel("   ", 4, 2048));
        assertNull(LocalLlmBridge.generate("system", null, 128));
        assertNull(LocalLlmBridge.generate("system", "", 128));
        assertTrue(loadCalls.isEmpty());
    }

    @Test
    public void parametersAreClampedToMobileGuardrails() {
        assertEquals(4, LocalLlmBridge.clampThreads(-1));
        assertEquals(1, LocalLlmBridge.clampThreads(1));
        assertEquals(8, LocalLlmBridge.clampThreads(32));
        assertEquals(512, LocalLlmBridge.clampContextSize(128));
        assertEquals(4096, LocalLlmBridge.clampContextSize(16384));
        assertEquals(512, LocalLlmBridge.clampMaxTokens(0));
        assertEquals(16, LocalLlmBridge.clampMaxTokens(2));
        assertEquals(1024, LocalLlmBridge.clampMaxTokens(8192));
    }
}
