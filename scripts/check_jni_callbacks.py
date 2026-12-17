#!/usr/bin/env python3
"""JNI callback gate: the methods Rust invokes on Java objects by name.

`scripts/check_jni_parity.py` pins the `native` declarations (Java ->
Rust exports). This gate pins the reverse direction: callbacks Rust
calls on Java objects through `jni_util::call_and_clear` — the single
funnel every app callback passes through. Renaming a callback or
changing its arity on either side compiles fine and breaks at runtime,
so the (name, JNI signature) pairs are pinned here explicitly:

  * every pinned pair must have a matching Java declaration;
  * the JNI signature literals in the two funnel files
    (`src/jni_util.rs`, `src/recog_service.rs`) must be exactly the
    pinned set — a new or changed literal fails until the pin is
    updated in the same change;
  * every pinned name must still appear as a literal in the Rust tree;
  * `call_method` may appear only in the funnel (`src/jni_util.rs`)
    and in `src/assets.rs` (Android framework calls, not app
    callbacks), so a new direct invocation site cannot bypass the pin.

Exit status: 0 when clean, 1 on any violation.
"""

import os
import re
import sys

# The pinned contract (AGENTS.md §6). Name -> set of JNI signatures.
PINNED_CALLBACKS = {
    "onStatusUpdate": {"(Ljava/lang/String;)V", "(Ljava/lang/String;I)V"},
    "onTextTranscribed": {"(Ljava/lang/String;I)V"},
    "onPartialText": {"(Ljava/lang/String;I)V"},
    "onAudioLevel": {"(FI)V"},
    "onRmsChanged": {"(FI)V"},
    "onError": {"(II)V"},
    "onResults": {"(Ljava/lang/String;I)V"},
    "onReadyForSpeech": {"(I)V"},
    "onBeginningOfSpeech": {"(I)V"},
    "onEndOfSpeech": {"(I)V"},
    "onSubtitleText": {"(Ljava/lang/String;Z)V"},
    "onAutoStop": {"(I)V"},
}

FUNNEL_FILES = ("src/jni_util.rs", "src/recog_service.rs")
CALL_METHOD_FILES = {"src/jni_util.rs", "src/assets.rs"}
RUST_ROOTS = ("src", "crates")
JAVA_ROOT = "app/src/main/java"

SIGNATURE_LITERAL_RE = re.compile(r'"(\((?:[^()"]*)\)[A-Za-z0-9/$\[\];]*)"')

JNI_TYPE_MAP = {
    "Ljava/lang/String;": "String",
    "I": "int",
    "F": "float",
    "Z": "boolean",
    "J": "long",
    "D": "double",
    "B": "byte",
    "C": "char",
    "S": "short",
}


def pinned_signatures():
    sigs = set()
    for values in PINNED_CALLBACKS.values():
        sigs.update(values)
    return sigs


def jni_params(signature):
    """Splits a JNI method signature into its parameter type tokens."""
    inner = signature[1 : signature.index(")")]
    params = []
    i = 0
    while i < len(inner):
        if inner[i] == "L":
            end = inner.index(";", i)
            params.append(inner[i : end + 1])
            i = end + 1
        elif inner[i] == "[":
            j = i
            while inner[j] == "[":
                j += 1
            if inner[j] == "L":
                end = inner.index(";", j)
                params.append(inner[i : end + 1])
                i = end + 1
            else:
                params.append(inner[i : j + 1])
                i = j + 1
        else:
            params.append(inner[i])
            i += 1
    return params


def jni_param_to_java(token):
    if token in JNI_TYPE_MAP:
        return JNI_TYPE_MAP[token]
    if token.startswith("L"):
        return token[1:-1].rsplit("/", 1)[-1]
    return token


# Kotlin primitive names map onto the Java names the pins compare
# against; reference types (String, File …) keep their simple name.
KOTLIN_PRIMITIVE_MAP = {
    "Int": "int",
    "Float": "float",
    "Boolean": "boolean",
    "Long": "long",
    "Double": "double",
    "Byte": "byte",
    "Char": "char",
    "Short": "short",
}


def _kotlin_param_type(chunk):
    """Type token of a Kotlin ``name: Type`` parameter chunk.

    Drops the default value (``= …``), the nullable marker (``?``) and
    any package prefix, mirroring the Java normalisation below.
    """
    type_part = chunk.split(":", 1)[1].split("=", 1)[0].strip()
    tokens = type_part.split()
    if not tokens:
        return ""
    token = tokens[0].rstrip("?").replace("...", "").replace("[]", "")
    token = token.rsplit(".", 1)[-1]
    return KOTLIN_PRIMITIVE_MAP.get(token, token)


def java_declared_params(java_text, name):
    """All parameter-type lists declared for methods called ``name``.

    A declaration's parameter chunk starts with a type token (``String``,
    ``int`` …); a call site's chunk starts with an argument expression,
    which does not match a pinned type list except by coincidence of a
    variable named exactly like a type — accepted precision for a
    guardrail, and the gate's own tests pin the behaviour. Kotlin
    declarations (``name: Type`` chunks, the 1.3.0 migration) are read
    with the same normalisation.
    """
    found = []
    for match in re.finditer(r"\b%s\s*\(([^)]*)\)" % re.escape(name), java_text):
        raw = match.group(1).strip()
        if not raw:
            found.append([])
            continue
        params = []
        for chunk in raw.split(","):
            if ":" in chunk:
                params.append(_kotlin_param_type(chunk))
                continue
            tokens = chunk.strip().split()
            if not tokens:
                continue
            type_token = tokens[0]
            if type_token == "final" and len(tokens) > 1:
                type_token = tokens[1]
            type_token = type_token.replace("...", "").replace("[]", "")
            params.append(type_token.rsplit(".", 1)[-1])
        found.append(params)
    return found


def check_callbacks(rust_texts, java_texts):
    """Runs the gate over in-memory sources; returns violation strings.

    ``rust_texts`` maps repo-relative path -> text for the Rust tree;
    ``java_texts`` maps path -> text for the Java tree.
    """
    violations = []

    funnel_sigs = set()
    for path in FUNNEL_FILES:
        text = rust_texts.get(path)
        if text is None:
            violations.append("funnel file '%s' is missing" % path)
            continue
        funnel_sigs.update(SIGNATURE_LITERAL_RE.findall(text))
    expected_sigs = pinned_signatures()
    for sig in sorted(funnel_sigs - expected_sigs):
        violations.append(
            "JNI signature literal %s appears in the Rust funnel files but "
            "is not pinned in scripts/check_jni_callbacks.py; pin it (and "
            "its callback name) in the same change" % sig
        )
    for sig in sorted(expected_sigs - funnel_sigs):
        violations.append(
            "pinned JNI signature %s no longer appears in the Rust funnel "
            "files; remove or correct the pin in "
            "scripts/check_jni_callbacks.py" % sig
        )

    rust_all = "\n".join(rust_texts.values())
    for name in PINNED_CALLBACKS:
        if '"%s"' % name not in rust_all:
            violations.append(
                "pinned callback '%s' no longer appears as a literal in "
                "the Rust tree" % name
            )

    for path, text in rust_texts.items():
        if "call_method" in text and path not in CALL_METHOD_FILES:
            violations.append(
                "'%s' calls call_method directly; app callbacks must go "
                "through the jni_util funnel so this gate sees them" % path
            )

    java_all = "\n".join(java_texts.values())
    for name, sigs in PINNED_CALLBACKS.items():
        declared = java_declared_params(java_all, name)
        for sig in sigs:
            wanted = [jni_param_to_java(tok) for tok in jni_params(sig)]
            if wanted not in declared:
                violations.append(
                    "no Java/Kotlin declaration matches Rust callback '%s' "
                    "with signature %s (parameters %s)"
                    % (name, sig, ", ".join(wanted) or "none")
                )
    return violations


def collect_texts(repo_root, roots, suffix):
    texts = {}
    for root in roots:
        base = os.path.join(repo_root, root)
        for dirpath, _dirnames, filenames in os.walk(base):
            for filename in filenames:
                if filename.endswith(suffix):
                    full = os.path.join(dirpath, filename)
                    rel = os.path.relpath(full, repo_root)
                    with open(full, "r", encoding="utf-8", errors="replace") as handle:
                        texts[rel] = handle.read()
    return texts


def main(argv=None):
    repo_root = os.getcwd()
    rust_texts = collect_texts(repo_root, RUST_ROOTS, ".rs")
    java_texts = collect_texts(repo_root, (JAVA_ROOT,), ".java")
    # Kotlin sources (1.3.0 migration) declare callbacks too; they are
    # scanned with the same pins, keyed by their own paths.
    java_texts.update(collect_texts(repo_root, (JAVA_ROOT,), ".kt"))
    violations = check_callbacks(rust_texts, java_texts)
    if violations:
        for violation in violations:
            print("VIOLATION: %s" % violation)
        print(
            "::error::JNI callback gate FAILED with %d violation(s). "
            "Callback names/signatures are a pinned contract (AGENTS.md "
            "§6): change both sides and the pin together." % len(violations)
        )
        return 1
    print(
        "OK: JNI callback pins hold (%d name/signature pairs)."
        % sum(len(v) for v in PINNED_CALLBACKS.values())
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
