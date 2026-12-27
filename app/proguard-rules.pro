# ============================================================================
# Aura Transcribe — R8 / ProGuard configuration (release builds)
# ============================================================================
# Every rule below exists because a concrete mechanism in this app depends on a
# name that R8 would otherwise rename or remove. Nothing here disables shrinking
# globally. Keep this file minimal: a broad `-keep class com.marodriguezd.auratranscribe.**`
# would defeat the whole point of enabling R8.

# ----------------------------------------------------------------------------
# 1. JNI entry points
# ----------------------------------------------------------------------------
# Native methods are looked up by exact symbol name
# (Java_com_marodriguezd_auratranscribe_<Class>_<method>) by both ART and our Rust
# `#[no_mangle]` exports. Renaming them silently breaks the JNI handshake.
-keepclasseswithmembernames,allowoptimization,includedescriptorclasses class * {
    native <methods>;
}

# ----------------------------------------------------------------------------
# 2. Java callbacks invoked from Rust by name
# ----------------------------------------------------------------------------
# src/jni_util.rs, src/recog_service.rs and src/main_activity.rs call
# `env.call_method(obj, "<name>", "<signature>", ..)`. The lookup is by string at
# call time, so the *names* (not the classes) must survive obfuscation. These are
# the complete callback surfaces; adding a new JNI callback means adding it here.
-keepclassmembers class com.marodriguezd.auratranscribe.** {
    public void onStatusUpdate(java.lang.String);
    public void onStatusUpdate(java.lang.String, int);
    public void onTextTranscribed(java.lang.String, int);
    public void onPartialText(java.lang.String, int);
    public void onAudioLevel(float, int);
    public void onAutoStop(int);
    public void onSubtitleText(java.lang.String, boolean);
    public void onRmsChanged(float, int);
    public void onReadyForSpeech(int);
    public void onBeginningOfSpeech(int);
    public void onEndOfSpeech(int);
    public void onResults(java.lang.String, int);
    public void onError(int, int);
}

# ----------------------------------------------------------------------------
# 3. Android components referenced by name outside the code
# ----------------------------------------------------------------------------
# AGP already keeps manifest-declared Activities/Services/Receivers and their
# constructors. These two are referenced by name from *resource* XML rather than
# the manifest, which R8 does not inspect:
#   - res/xml/method.xml        -> android:settingsActivity="…MainActivity"
#   - res/xml/recognition_service.xml and accessibility_service_config.xml
#     reference string resources only, so no class rule is needed for them.
-keep class com.marodriguezd.auratranscribe.MainActivity { <init>(...); }

# IME and AccessibilityService subclasses are instantiated by the framework from
# the manifest and receive additional framework-only entry points; keep their
# lifecycle methods intact so the framework dispatch keeps working.
-keepclassmembers class * extends android.inputmethodservice.InputMethodService {
    public void on*(...);
}
-keepclassmembers class * extends android.accessibilityservice.AccessibilityService {
    public void on*(...);
}

# ----------------------------------------------------------------------------
# 4. Third-party libraries with a reflection surface
# ----------------------------------------------------------------------------
# ML Kit's on-device translation loads its native language packs reflectively.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.internal.mlkit_translate** { *; }
-dontwarn com.google.mlkit.**

# androidx.security-crypto / Tink resolve their primitives reflectively.
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Room databases are instantiated reflectively: Room builds the generated
# <Database>_Impl class name at runtime (StringBuilder + Class.forName) and
# calls Class.newInstance(), which needs the no-arg constructor. Room's own
# consumer rule keeps the class names but not the constructors, and that
# reflective call is invisible to R8. In 1.3.12 WorkManager was not part of
# the merged app at all (no initializer in the manifest, no classes in the
# dex); the LiteRT-LM-era graph brought it in, initializer included, while
# R8 shrank the constructor away — WorkManager died at startup (release
# 1.4.0, verified on device and on the shipped APK's dex). Keep the
# constructors of every RoomDatabase subclass, generated implementations
# included.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# LiteRT-LM's JNI layer resolves Java classes and methods by name at runtime:
# liblitertlm_jni.so looks up the configuration getters (SamplerConfig's
# getTopK/getTopP/getTemperature/…, the penalty/thinking configs), the
# conversation callbacks (onMessage/onNext/onDone/onError) and the config and
# message classes themselves (EngineConfig, ConversationConfig, Contents,
# Message) with GetMethodID/FindClass string lookups. The AAR ships no
# consumer ProGuard rules, so R8 renamed or removed exactly that surface:
# in the shipped 1.4.0 dex, SamplerConfig kept its class name but its
# members were renamed to a/b/c, and ConversationConfig & friends lost
# even their class names. The first lookup at conversation creation
# returned a null method ID and ART aborted the process
# ("JNI DETECTED ERROR: mid == null in CallIntMethodV", from
# LiteRtLmJni.nativeCreateConversation; verified on device and on the
# shipped APK's dex). The JNI surface spans the whole package and is not
# enumerable class by class without fragility, so — like ML Kit and Tink
# above — the package is kept whole.
-keep class com.google.ai.edge.litertlm.** { *; }

# OkHttp: consumer rules ship with the AAR, but the optional platform add-ons it
# probes at runtime are absent in this project.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ----------------------------------------------------------------------------
# 5. Debug/quality of life
# ----------------------------------------------------------------------------
# Keep source file names and line numbers so release crash reports stay usable
# without exposing the full source. Adjust via the mapping file upload to Play.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
