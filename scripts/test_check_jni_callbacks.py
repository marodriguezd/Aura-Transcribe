#!/usr/bin/env python3
"""Tests for scripts/check_jni_callbacks.py (the JNI callback gate)."""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import check_jni_callbacks as gate  # noqa: E402


def rust_fixture():
    return {
        "src/jni_util.rs": (
            'fn a() { call_and_clear(env, obj, "onStatusUpdate", '
            '"(Ljava/lang/String;)V", args); }\n'
            'fn b() { call_and_clear(env, obj, m, "(Ljava/lang/String;I)V", args); }\n'
            'fn c() { call_and_clear(env, obj, m, "(Ljava/lang/String;Z)V", args); }\n'
            'fn d() { call_and_clear(env, obj, m, "(FI)V", args); }\n'
            'fn e() { call_and_clear(env, obj, m, "(I)V", args); }\n'
            'fn names() { "onTextTranscribed" "onPartialText" "onAudioLevel" '
            '"onRmsChanged" "onError" "onResults" "onReadyForSpeech" '
            '"onBeginningOfSpeech" "onEndOfSpeech" "onSubtitleText" '
            '"onAutoStop" }\n'
            "fn f(env: &JNIEnv) { env.call_method(obj, m, s, args); }\n"
        ),
        "src/recog_service.rs": (
            'fn g() { call_and_clear(env, obj, "onError", "(II)V", args); }\n'
        ),
    }


def java_fixture():
    return {
        "app/src/main/java/x/Receivers.java": (
            "class Receivers {\n"
            "  void onStatusUpdate(String s) {}\n"
            "  void onStatusUpdate(String s, int id) {}\n"
            "  void onTextTranscribed(String s, int id) {}\n"
            "  void onPartialText(String s, int id) {}\n"
            "  void onAudioLevel(float level, int id) {}\n"
            "  void onRmsChanged(float rms, int id) {}\n"
            "  void onError(int code, int extra) {}\n"
            "  void onResults(String s, int id) {}\n"
            "  void onReadyForSpeech(int id) {}\n"
            "  void onBeginningOfSpeech(int id) {}\n"
            "  void onEndOfSpeech(int id) {}\n"
            "  void onSubtitleText(String s, boolean isFinal) {}\n"
            "  void onAutoStop(int id) {}\n"
            "}\n"
        ),
    }


def kotlin_fixture():
    return {
        "app/src/main/java/x/Receivers.kt": (
            "class Receivers {\n"
            "  fun onStatusUpdate(s: String?) {}\n"
            "  fun onStatusUpdate(s: String, id: Int) {}\n"
            "  fun onTextTranscribed(s: String, id: Int) {}\n"
            "  fun onPartialText(s: String, id: Int) {}\n"
            "  fun onAudioLevel(level: Float, id: Int) {}\n"
            "  fun onRmsChanged(rms: Float, id: Int) {}\n"
            "  fun onError(code: Int, extra: Int) {}\n"
            "  fun onResults(s: String, id: Int) {}\n"
            "  fun onReadyForSpeech(id: Int) {}\n"
            "  fun onBeginningOfSpeech(id: Int) {}\n"
            "  fun onEndOfSpeech(id: Int) {}\n"
            "  fun onSubtitleText(s: String, isFinal: Boolean) {}\n"
            "  fun onAutoStop(id: Int) {}\n"
            "}\n"
        ),
    }


class CallbackGateTest(unittest.TestCase):
    def test_fixture_passes(self):
        self.assertEqual(gate.check_callbacks(rust_fixture(), java_fixture()), [])

    def test_kotlin_fixture_passes(self):
        self.assertEqual(
            gate.check_callbacks(rust_fixture(), kotlin_fixture()), []
        )

    def test_kotlin_wrong_arity_is_reported(self):
        java = kotlin_fixture()
        java["app/src/main/java/x/Receivers.kt"] = java[
            "app/src/main/java/x/Receivers.kt"
        ].replace(
            "fun onSubtitleText(s: String, isFinal: Boolean) {}",
            "fun onSubtitleText(s: String) {}",
        )
        violations = gate.check_callbacks(rust_fixture(), java)
        self.assertTrue(any("onSubtitleText" in v for v in violations))

    def test_kotlin_wrong_type_is_reported(self):
        java = kotlin_fixture()
        java["app/src/main/java/x/Receivers.kt"] = java[
            "app/src/main/java/x/Receivers.kt"
        ].replace(
            "fun onError(code: Int, extra: Int) {}",
            "fun onError(message: String) {}",
        )
        violations = gate.check_callbacks(rust_fixture(), java)
        self.assertTrue(any("onError" in v for v in violations))

    def test_new_signature_literal_is_reported(self):
        rust = rust_fixture()
        rust["src/recog_service.rs"] += 'fn h() { call("(J)V"); }\n'
        violations = gate.check_callbacks(rust, java_fixture())
        self.assertTrue(any("(J)V" in v for v in violations))

    def test_removed_signature_literal_is_reported(self):
        rust = rust_fixture()
        rust["src/recog_service.rs"] = ""
        violations = gate.check_callbacks(rust, java_fixture())
        self.assertTrue(any("(II)V" in v for v in violations))

    def test_missing_java_declaration_is_reported(self):
        java = java_fixture()
        java["app/src/main/java/x/Receivers.java"] = java[
            "app/src/main/java/x/Receivers.java"
        ].replace("  void onAutoStop(int id) {}\n", "")
        violations = gate.check_callbacks(rust_fixture(), java)
        self.assertTrue(any("onAutoStop" in v for v in violations))

    def test_wrong_arity_is_reported(self):
        java = java_fixture()
        java["app/src/main/java/x/Receivers.java"] = java[
            "app/src/main/java/x/Receivers.java"
        ].replace(
            "void onSubtitleText(String s, boolean isFinal) {}",
            "void onSubtitleText(String s) {}",
        )
        violations = gate.check_callbacks(rust_fixture(), java)
        self.assertTrue(any("onSubtitleText" in v for v in violations))

    def test_onerror_string_overload_does_not_satisfy_int_pair(self):
        java = java_fixture()
        java["app/src/main/java/x/Receivers.java"] = java[
            "app/src/main/java/x/Receivers.java"
        ].replace(
            "void onError(int code, int extra) {}",
            "void onError(String message) {}",
        )
        violations = gate.check_callbacks(rust_fixture(), java)
        self.assertTrue(any("onError" in v for v in violations))

    def test_direct_call_method_elsewhere_is_reported(self):
        rust = rust_fixture()
        rust["src/engine.rs"] = "fn x() { env.call_method(o, m, s, a); }\n"
        violations = gate.check_callbacks(rust, java_fixture())
        self.assertTrue(any("engine.rs" in v for v in violations))

    def test_dropped_callback_name_is_reported(self):
        rust = rust_fixture()
        rust["src/jni_util.rs"] = rust["src/jni_util.rs"].replace(
            '"onAutoStop" ', ""
        )
        violations = gate.check_callbacks(rust, java_fixture())
        self.assertTrue(any("onAutoStop" in v for v in violations))


class SignatureParsingTest(unittest.TestCase):
    def test_params(self):
        self.assertEqual(
            gate.jni_params("(Ljava/lang/String;I)V"), ["Ljava/lang/String;", "I"]
        )
        self.assertEqual(gate.jni_params("(FI)V"), ["F", "I"])
        self.assertEqual(gate.jni_params("(I)V"), ["I"])
        self.assertEqual(gate.jni_params("()V"), [])

    def test_java_names(self):
        self.assertEqual(gate.jni_param_to_java("Ljava/lang/String;"), "String")
        self.assertEqual(gate.jni_param_to_java("Z"), "boolean")
        self.assertEqual(gate.jni_param_to_java("Ljava/io/File;"), "File")


if __name__ == "__main__":
    unittest.main()
