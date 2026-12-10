package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Guards the visibility contract of the counters that decide whether a
 * callback belongs to the session that is still running. They are written on
 * the UI thread and read from JNI/cpal callback threads, so a missing
 * {@code volatile} or {@code synchronized} is a real data race on arm64, not a
 * style choice.
 */
public class SessionIdVisibilityTest {

    @Test
    public void overlaySessionIdIsVolatile() throws Exception {
        Field field = OverlaySessionController.class.getDeclaredField("sessionId");
        assertTrue("OverlaySessionController.sessionId is read from native callback threads",
                Modifier.isVolatile(field.getModifiers()));
        assertEquals(int.class, field.getType());
    }

    @Test
    public void recognitionSessionCounterIsGuarded() throws Exception {
        for (String name : new String[]{"begin", "cancel", "accepts"}) {
            Method method = null;
            for (Method candidate : RecognitionSessionPolicy.class.getDeclaredMethods()) {
                if (candidate.getName().equals(name)) method = candidate;
            }
            assertTrue("RecognitionSessionPolicy." + name + " must be synchronized", method != null);
            assertTrue("RecognitionSessionPolicy." + name + " must be synchronized",
                    Modifier.isSynchronized(method.getModifiers()));
        }
        Field field = RecognitionSessionPolicy.class.getDeclaredField("currentSessionId");
        assertTrue(Modifier.isPrivate(field.getModifiers()));
    }
}
