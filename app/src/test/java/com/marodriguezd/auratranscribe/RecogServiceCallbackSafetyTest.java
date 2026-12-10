package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A pending JNI exception left behind by one Java callback aborts every later
 * JNI call, so the recognition service routes each callback through the shared
 * clearing helper. The per-callback error paths are not observable from a JVM
 * unit test without a JavaVM, so this guards the invariant structurally.
 */
public class RecogServiceCallbackSafetyTest {

    @Test
    public void everyCallbackGoesThroughTheClearingHelper() throws IOException {
        String service = RepoSource.read("src/recog_service.rs");
        assertTrue("recog_service must use jni_util::call_and_clear",
                RecogServiceCallbackSafetyTest.occurrences(service, "jni_util::call_and_clear(")
                        >= 5);
    }

    @Test
    public void theClearingHelperAlwaysClearsThePendingException() throws IOException {
        String util = RepoSource.read("src/jni_util.rs");
        int helper = util.indexOf("pub fn call_and_clear");
        assertTrue("jni_util::call_and_clear is missing", helper >= 0);
        int end = util.indexOf("\n}\n", helper);
        assertTrue("the helper has no body", end > helper);
        String body = util.substring(helper, end);

        assertTrue("the helper must perform the Java callback",
                body.contains("call_method("));
        assertTrue("the helper must clear whatever the callback left pending",
                body.contains("clear_pending_exception(env)"));

        int clear = util.indexOf("fn clear_pending_exception");
        assertTrue("clear_pending_exception is missing", clear >= 0);
        String clearBody = util.substring(clear, util.indexOf("\n}\n", clear));
        assertTrue("clear_pending_exception must check exception_check()",
                clearBody.contains("exception_check()"));
        assertEquals("clear_pending_exception must clear exactly once", 1,
                occurrences(clearBody, "exception_clear()"));
    }

    private static int occurrences(String haystack, String needle) {
        return RepoSource.occurrences(haystack, needle);
    }
}
