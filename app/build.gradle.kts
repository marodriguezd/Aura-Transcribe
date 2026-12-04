import com.github.jk1.license.render.*
import java.io.FileInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.application)
    id("com.github.jk1.dependency-license-report") version "3.1.4"
}

// Generate the report in the same project that owns the release runtime
// configuration. This avoids asking the root-project task to resolve :app's
// configuration across project boundaries under Gradle 9.
licenseReport {
    configurations = arrayOf("releaseRuntimeClasspath")
    renderers = arrayOf<ReportRenderer>(
        InventoryHtmlReportRenderer("index.html", "Aura Transcribe"),
        JsonReportRenderer("dependencies.json", false),
        TextReportRenderer("THIRD-PARTY-NOTICES.txt")
    )
}

android {
    namespace = "dev.notune.transcribe"
    // Android 17 (API 37). The Java namespace intentionally stays
    // `dev.notune.transcribe`: it is an internal, source-level name that the
    // JNI symbol contract (Java_dev_notune_transcribe_*) and every
    // #[no_mangle] entry point in src/*.rs depend on. The *runtime* package the
    // platform sees is `applicationId` below.
    compileSdk = 37
    // Single source of truth for the NDK (P0.4): this exact version is what
    // CI installs (`.github/workflows/*.yml` -> sdkmanager ndk;28.2.13676358)
    // and what README/AGENTS document. Keep all three in sync.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.auratranscribe.app"
        minSdk = 26
        targetSdk = 37
        // JUnit4 instrumentation tests (currently the AndroidKeyStore seam of
        // the credential store). They compile in CI (via :app:assembleDebugAndroidTest)
        // but never run there — no arm64 device/emulator exists (AGENTS.md §5.4);
        // `connectedDebugAndroidTest` runs them on a connected device. Without this runner
        // the platform default would silently skip AndroidJUnit4 classes.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // versionCode 58 = v1.0.7 (2026-12-04): push-to-talk on the floating
        // pill (hold to record, release to submit), the pill steps out of
        // password fields, and a single dictation is capped at five minutes
        // with a last-minute warning before the automatic submit.
        // versionCode 57 = v1.0.6 (2026-12-03): text-field scope for the
        // floating bubble (appears next to a focused text field, steps aside
        // otherwise, always-visible switch), keyboard windows no longer read
        // as focus loss, and CI unit-test failures reported as annotations.
        // versionCode 56 = v1.0.5 (2026-12-03): floating overlay redesigned as
        // a dictation surface (waveform pill, transcript card growing 1->6
        // lines, compact resting pill, Inserted confirmation, cross-window blur
        // behind the card, shared surface and labels with the voice keyboard).
        // versionCode 55 = v1.0.4 (2026-12-03): isolated on-device LLM
        // post-processing (libaura_llm.so over llama.cpp, optional and lazily
        // loaded), GGUF models imported into filesDir/llm_models/ instead of
        // being bundled, memory reclaimed on trim and after inference, no disk
        // IO on the main thread during sessions, and local-LLM telemetry.
        // versionCode 54 = v1.0.3: live-subtitle native cache-aware
        // streaming (80 ms ticks), adaptive noise-floor VAD, hybrid punctuation
        // and prosody segmentation, source-language stopword detection with
        // session memory and audio-language selector, progressive target-only
        // translation with sliding context window and ML Kit pre-warming, and
        // Local Agreement-2 visual stabilization with monotonic scroll.
        // versionCode must always increase.
        versionCode = 58
        versionName = "1.0.7"
        ndk {
            // Android 17 requires 16 KB page-size alignment, which the native
            // build already produces (see RUSTFLAGS below). Only arm64-v8a is
            // shipped; x86/x86_64 are deliberately excluded because
            // check_cpu_features requires dotprod+fp16 (ARMv8.2, ~2018+) and
            // would SIGILL mid-inference on anything older. Lint's
            // [ChromeOsAbiSupport] warning is the expected consequence: an x86
            // Chromebook cannot run this app, and adding the ABI to silence the
            // warning would ship a library that aborts on load.
            abiFilters += "arm64-v8a"
        }
    }

    // Whether a release keystore is available at all. Hoisted out of
    // signingConfigs so buildTypes can consult the same answer: a signing
    // config whose storeFile was never set cannot be attached to a build type,
    // because AGP then fails validateSigningRelease with "Keystore file not set
    // for signing config release" — which broke `assembleRelease` on a fresh
    // clone (and on F-Droid's buildserver, which builds from source and signs
    // the APK itself). Without a keystore the release variant now produces an
    // UNSIGNED apk, as documented in AGENTS.md.
    val releaseKeystoreFile = rootProject.file("release.keystore")
    val hasReleaseKeystore = releaseKeystoreFile.exists()

    signingConfigs {
        getByName("debug") {
            val debugKsFile = rootProject.file("keystore/debug.keystore")
            if (debugKsFile.exists()) {
                storeFile = debugKsFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }

        create("release") {
            val ksFile = releaseKeystoreFile
            if (hasReleaseKeystore) {
                // Security hardening (2026-08-06): never fall back to default
                // credentials. A release signed with the well-known
                // "password"/"release" defaults would let anyone who obtains
                // the APK ship updates that Android accepts as the same app.
                // When the keystore exists but a signing env var is missing,
                // release builds fail fast with a clear message instead. The
                // GitHub Actions release workflow always decodes the keystore
                // from KEYSTORE_BASE64 and exports all three credentials; local
                // maintainers must export them too. See android_release.yml.
                val envStorePass = System.getenv("STORE_PASS")
                val envKeyAlias = System.getenv("KEY_ALIAS")
                val envKeyPass = System.getenv("KEY_PASS")
                // Detect every task that actually produces a release artifact
                // (reusing the same predicate as model download wiring). Debug
                // and verification-only tasks stay exempt so local debug builds
                // and tests work without exported release signing credentials.
                val taskTargetsRelease = shouldWireModelDownload(gradle.startParameter.taskNames)
                if (taskTargetsRelease
                    && (envStorePass == null || envKeyAlias == null || envKeyPass == null)
                ) {
                    throw GradleException(
                        "release.keystore found but STORE_PASS/KEY_ALIAS/KEY_PASS is missing. " +
                            "Refusing to sign a release with default credentials. Export the " +
                            "three env vars (or use the CI workflow, which decodes KEYSTORE_BASE64)."
                    )
                }
                storeFile = ksFile
                storePassword = envStorePass ?: "password"
                keyAlias = envKeyAlias ?: "release"
                keyPassword = envKeyPass ?: "password"
            } else {
                println("WARNING: release.keystore not found — the release variant " +
                    "will build an UNSIGNED apk. Provide release.keystore + " +
                    "STORE_PASS/KEY_ALIAS/KEY_PASS, or let the CI workflow decode " +
                    "KEYSTORE_BASE64, to produce a signable release.")
            }
        }
    }

    buildTypes {
        release {
            // Release optimisation (P0). R8 shrinks + obfuscates Java/Kotlin and
            // the resource shrinker strips unreferenced resources. The keep
            // rules that this app genuinely needs (JNI entry points, the Java
            // callbacks Rust invokes by name, and the manifest-referenced
            // components) live in proguard-rules.pro — narrowly scoped, with a
            // reason on every rule.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Only attach the release signing config when a keystore actually
            // backs it. Attaching an empty one makes AGP fail the build instead
            // of emitting an unsigned apk.
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        // BuildConfig.DEBUG is used to gate transcript/PP-error logging to
        // debug builds only (privacy, 2026-08-04). AGP 8.x disables
        // BuildConfig generation by default; without this flag the
        // referenced classes do not compile.
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Source sets — the Rust-built .so files land in jniLibs via cargo-ndk.
    // The bundled speech model is included only in release builds; debug builds
    // ship without it to keep the APK under Telegram's 50 MB file-size limit.
    // The app downloads the model from Hugging Face on first run in debug mode.
    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("src/main/jniLibs")
            assets.srcDirs("src/main/assets")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false          // extractNativeLibs=false (16KB safe)
            keepDebugSymbols += "**/*.so"
        }
    }

    // Per-app language picker (Android 13+): the curated list in
    // res/xml/locales_config.xml (wired via android:localeConfig in the
    // manifest and kept in sync with LocalePrefs.SUPPORTED) wins over the
    // AGP-derived list, so auto-generation stays off — enabling both fails
    // the manifest merge (locale config requested twice).
    androidResources {
        generateLocaleConfig = false
    }

    // Play Asset Delivery: large model files go into a separate asset pack
    // so the base module stays under the 200 MB Play Store limit.
    assetPacks += listOf(":model_assets")

    testOptions {
        unitTests {
            // Lets plain-JUnit tests access the merged R/assets without a device,
            // matching the Handy-Android guantelete harness (AGENTS.md §3).
            isIncludeAndroidResources = true
            // Let android.jar methods (notably android.util.Log) return default
            // values instead of throwing "Method not mocked", so the
            // PostProcessor HTTP suite (P1.3) can exercise the real error paths
            // on the JVM. No existing test relies on the "not mocked" throw.
            isReturnDefaultValues = true
        }
    }

    lint {
        // Rational release-quality baseline: errors fail the build, warnings are
        // reported (so real problems stay visible) without blocking on cosmetic
        // advice. This replaces the previous `ignoreWarnings = true` +
        // ~46-check blanket disable, which hid genuine platform problems
        // (NewApi, MissingPermission, unregistered receivers, exported
        // components, hard-coded text, clickable accessibility, ...).
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
        ignoreWarnings = false
        checkAllWarnings = false
        checkDependencies = false
        ignoreTestSources = true
        disable += setOf(
            // Dependency/AGP version bumps are deliberate decisions made through
            // gradle/libs.versions.toml, not something lint should nag about.
            "GradleDependency",
            "AndroidGradlePluginVersion",
            // The launcher icon is a hand-authored vector with intentionally
            // dense paths; density lint is not actionable for vector art.
            "VectorPath",
            // The `audio/*` SEND/VIEW filters are mime handlers, not app links:
            // there is no http(s) host to verify, so this is a false positive
            // (documented inline in AndroidManifest.xml too).
            "AppLinkUrlError",
            // Overdraw suppression was informational only; kept disabled because
            // the translucent overlay/voice-panel surfaces are intentionally
            // layered.
            "Overdraw"
        )
    }
}

// ---------------------------------------------------------------------------
// Bundled-model delivery: which packaging path is this invocation producing?
// ---------------------------------------------------------------------------
// Two delivery mechanisms exist and they are mutually exclusive per artifact:
//
//   * An APK has to carry the GGUF inside the base module, because AGP ignores
//     asset packs when it packages an APK. That is the mechanism behind the
//     ~560 MB APK attached to GitHub Releases, so it must keep working.
//   * An AAB must carry the GGUF ONLY in the :model_assets asset pack (a
//     separate install-time delivery), so the base module stays compact.
//     Adding the same directory to the base module as well would deliver
//     ~560 MB to the user twice.
//
// Both artifacts are packaged from the same `release` variant, so the choice can
// only be made per *invocation*. The previous implementation sniffed the whole
// command line for "bundle" and silently preferred that branch, which made
// `./gradlew assembleRelease bundleRelease` (and anything else that merely
// mentioned a bundle task) produce a 32 MB APK with NO bundled model — and still
// report success. Verified before the fix: 32 MB and no assets/builtin-model.
//
// The rules below replace that silent guess. They are intentionally reluctant:
// the only way to get a model-less release APK out of this build is to say so
// with -Pauratranscribe.allowModelLessReleaseApk=true.
//
// "bundle" appears in several task names (bundleRelease, bundle, installReleaseBundle,
// publishReleaseBundle...), so bundle-ness is tested first and anything that also
// looks like an APK producer makes the invocation ambiguous.
//
// The classification is the `packagingDecision()` helper at the bottom of this file,
// not an inline filter chain, so the `verifyPackagingDecision` gate can drive the
// exact same implementation with a table of task lists. A regression test that
// re-implemented the rule would be worse than no test: it would pass forever while
// the build drifted. (A function, not a top-level `val`: script properties are
// initialised in declaration order, so one declared below this line would still be
// null here.)
val requestedTaskNames = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }
val (apkTaskNames, bundleTaskNames, packagingMode) = packagingDecision(requestedTaskNames)
if (packagingMode == "ambiguous") {
    throw GradleException(
        "This invocation asks for an APK and an app bundle at the same time, and they cannot both " +
            "carry the bundled model correctly: the APK needs the GGUF in the base module, while the " +
            "AAB must keep it only in the :model_assets asset pack:\n" +
            "  APK tasks:    ${apkTaskNames.joinToString(", ")}\n" +
            "  bundle tasks: ${bundleTaskNames.joinToString(", ")}\n" +
            "Packaging the same ~560 MB model twice would either bloat or break the artifact, so the " +
            "build stops here. Build the two artifacts in separate invocations (this is what the CI " +
            "workflows do):\n" +
            "  ./gradlew assembleRelease\n" +
            "  ./gradlew bundleRelease"
    )
}
val isBundle = packagingMode == "bundle"
if (!isBundle) {
    android.sourceSets.getByName("release") {
        assets.srcDirs(rootProject.file("model_assets/src/main/assets"))
    }
}

dependencies {
    // AndroidX baseline (explicit so the adaptive-window and edge-to-edge APIs
    // used by the UI are not pulled in only transitively through Material).
    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)

    // Material Components (Material 3 / Material You). Pulls in AppCompat.
    implementation(libs.material)

    // AI post-processing layer (fork addition): HTTP client for the
    // OpenAI-compatible /chat/completions endpoint.
    implementation(libs.okhttp)

    // Live-subtitle translation (fork addition): on-device text translation
    // (ML Kit). Language packs are downloaded through Google Play Services on
    // first use; the actual translation runs fully on-device and works offline
    // afterwards. On devices without Play Services the translator falls back
    // to showing the original subtitle text (see OnDeviceSubtitleTranslator).
    implementation(libs.mlkit.translate)

    // One-time compatibility migration for API keys saved by v0.1.19–v0.1.21
    // in EncryptedSharedPreferences. New writes go through the encrypted
    // SecureCredentialStore (AES-256-GCM + AndroidKeyStore); this dependency is
    // retained ONLY so upgrades can read the old format during the one-time
    // migration instead of silently turning post-processing into
    // unauthenticated 401 requests.
    implementation(libs.androidx.security.crypto)

    // Unit test harness
    testImplementation(libs.junit)
    // Controlled HTTP server for the post-processing cancellation-isolation
    // tests (P0.1) and payload/fallback tests (P1.3).
    testImplementation(libs.okhttp.mockwebserver)
    // Real org.json for the JVM tests: the android.jar copy is stubbed, so
    // JSONObject.toString() would return null/defaults and the PostProcessor
    // payload tests would fail (android.jar sits last on the test classpath,
    // so this shadows it).
    testImplementation(libs.json)

    // Instrumentation tests (run on a device/emulator; not part of CI, which
    // has no arm64 device — see AGENTS.md §3).
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)

    // Material/AppCompat transitively pull the legacy kotlin-stdlib-jdk7/jdk8:1.6.21
    // (via kotlinx-coroutines-android), whose classes were folded into
    // kotlin-stdlib in Kotlin 1.8 — causing duplicate-class build failures.
    // Align them with the resolved kotlin-stdlib (1.8.22), where they are empty
    // stubs. See https://kotlinlang.org/docs/whatsnew18.html#kotlin-stdlib
    constraints {
        implementation(libs.kotlin.stdlib.jdk7)
        implementation(libs.kotlin.stdlib.jdk8)
    }
}

// ---------------------------------------------------------------------------
// Rust / cargo-ndk build task
// ---------------------------------------------------------------------------

// Name of the NDK host-toolchain directory under toolchains/llvm/prebuilt.
// Resolved from the host OS/arch instead of hardcoding linux-x86_64 (P0.4),
// so the sysroot/libc++ wiring works on every officially supported NDK host:
// linux-x86_64, linux-aarch64 (where the NDK ships it), darwin-x86_64,
// darwin-arm64 and windows. An unsupported host fails fast with a clear
// message instead of silently pointing at a non-existent directory.
fun ndkPrebuiltDir(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val isArm64 = arch.contains("aarch64") || arch.contains("arm64")
    return when {
        os.contains("mac") || os.contains("darwin") ->
            if (isArm64) "darwin-arm64" else "darwin-x86_64"
        os.contains("win") -> "windows"
        os.contains("linux") -> if (isArm64) "linux-aarch64" else "linux-x86_64"
        else -> throw GradleException("Unsupported build host: $os/$arch")
    }
}

/**
 * Resolves the Android SDK directory the same way AGP does, so the NDK path can
 * be derived without `android.ndkDirectory` (removed in AGP 9).
 */
fun androidSdkDir(): String {
    System.getenv("ANDROID_HOME")?.takeIf { it.isNotEmpty() }?.let { return it }
    System.getenv("ANDROID_SDK_ROOT")?.takeIf { it.isNotEmpty() }?.let { return it }
    project.findProperty("sdk.dir")?.toString()?.let { return it }
    val localProps = rootProject.file("local.properties")
    if (localProps.exists()) {
        val props = Properties()
        localProps.inputStream().use { props.load(it) }
        props.getProperty("sdk.dir")?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return ""
}

val cargoNdkBuildLlm = tasks.register<Exec>("cargoNdkBuildLlm") {
    description = "Build isolated on-device LLM native library (libaura_llm.so) via cargo-ndk"
    group = "build"

    workingDir = rootProject.projectDir

    val ndkDir = project.findProperty("ndk.dir")?.toString()
        ?: System.getenv("ANDROID_NDK_HOME")
        ?: System.getenv("ANDROID_NDK")
        ?: androidSdkDir().takeIf { it.isNotEmpty() }?.let { "$it/ndk/${android.ndkVersion}" }
        ?: ""
    val jniLibsDir = project.file("src/main/jniLibs")
    val llmSoFile = File(jniLibsDir, "arm64-v8a/libaura_llm.so")
    val llmSources = rootProject.fileTree(rootProject.projectDir) {
        include("crates/aura-llm/src/**/*.rs")
        include("crates/aura-llm/Cargo.toml")
        include("crates/aura-llm/build.rs")
        include("crates/aura-llm/exports.map")
        include("Cargo.toml")
        include("Cargo.lock")
        include(".cargo/config.toml")
    }

    inputs.files(llmSources)
        .withPropertyName("llmRustSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    inputs.property("androidAbi", "arm64-v8a")
    inputs.property("targetPlatform", "26")
    inputs.property("rustFlags", "-C target-feature=+neon,+fp16,+dotprod -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-lc++_shared")
    inputs.property("ggmlArmArch", "armv8.2-a+dotprod+fp16")
    inputs.property("ndkVersion", android.ndkVersion)

    outputs.file(llmSoFile).withPropertyName("llmNativeLibrary")

    if (ndkDir.isNotEmpty()) {
        environment("ANDROID_NDK_HOME", ndkDir)
        environment("ANDROID_NDK_ROOT", ndkDir)
        environment("ANDROID_NDK", ndkDir)
        environment("CMAKE_ANDROID_NDK", ndkDir)
        environment("NDK_HOME", ndkDir)
        environment("CMAKE_TOOLCHAIN_FILE", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CMAKE_TOOLCHAIN_FILE_aarch64_linux_android", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CMAKE_TOOLCHAIN_FILE_aarch64_unknown_linux_android", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CARGO_NDK_PLATFORM", "26")
        environment("GGML_CPU_ARM_ARCH", "armv8.2-a+dotprod+fp16")
        environment("RUSTFLAGS", "-C target-feature=+neon,+fp16,+dotprod -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-lc++_shared")
    }

    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-o", jniLibsDir.absolutePath,
        "build", "--release", "-p", "aura-llm"
    )
}

val cargoNdkBuild = tasks.register<Exec>("cargoNdkBuild") {
    description = "Build Rust native code via cargo-ndk"
    group = "build"
    dependsOn(cargoNdkBuildLlm)

    workingDir = rootProject.projectDir   // Cargo.toml lives at project root

    // Detect the NDK from an explicit override, then from the SDK + the single
    // pinned ndkVersion declared above (which is also what CI installs).
    val ndkDir = project.findProperty("ndk.dir")?.toString()
        ?: System.getenv("ANDROID_NDK_HOME")
        ?: System.getenv("ANDROID_NDK")
        ?: androidSdkDir().takeIf { it.isNotEmpty() }?.let { "$it/ndk/${android.ndkVersion}" }
        ?: ""
    val prebuiltDir = ndkPrebuiltDir()
    val jniLibsDir = project.file("src/main/jniLibs")
    val soFile = File(jniLibsDir, "arm64-v8a/libandroid_transcribe_app.so")
    val rustSources = rootProject.fileTree(rootProject.projectDir) {
        include("src/**/*.rs")
        include("crates/aura-core/**/*.rs")
        include("Cargo.toml")
        include("Cargo.lock")
        include("build.rs")
        include("crates/aura-core/Cargo.toml")
        include(".cargo/config.toml")
    }

    inputs.files(rustSources)
        .withPropertyName("rustSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    // Capture critical toolchain environment settings as inputs so changes trigger rebuild
    inputs.property("androidAbi", "arm64-v8a")
    inputs.property("targetPlatform", "26")
    inputs.property("rustFlags", "-C target-feature=+neon,+fp16,+dotprod -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-lc++_shared")
    inputs.property("cmakeArgs", "-DCMAKE_TOOLCHAIN_FILE=$ndkDir/build/cmake/android.toolchain.cmake -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_shared -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16 -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS_RELEASE=-O3 -DCMAKE_CXX_FLAGS_RELEASE=-O3 -DGGML_NATIVE=OFF -DGGML_BUILD_TESTS=OFF -DGGML_BUILD_EXAMPLES=OFF")
    inputs.property("ndkVersion", android.ndkVersion)

    outputs.file(soFile).withPropertyName("nativeLibrary")
    outputs.file(File(jniLibsDir, "arm64-v8a/libc++_shared.so")).withPropertyName("libCppShared")

    if (ndkDir.isNotEmpty()) {
        environment("ANDROID_NDK_HOME", ndkDir)
        environment("ANDROID_NDK_ROOT", ndkDir)
        environment("ANDROID_NDK", ndkDir)
        environment("CMAKE_ANDROID_NDK", ndkDir)
        environment("NDK_HOME", ndkDir)
        environment("CMAKE_TOOLCHAIN_FILE", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CMAKE_TOOLCHAIN_FILE_aarch64_linux_android", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CMAKE_TOOLCHAIN_FILE_aarch64_unknown_linux_android", "$ndkDir/build/cmake/android.toolchain.cmake")
        environment("CARGO_NDK_PLATFORM", "26")
        environment("RUSTFLAGS", "-C target-feature=+neon,+fp16,+dotprod -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-lc++_shared")
        environment("TRANSCRIBE_CMAKE_ARGS", "-DCMAKE_TOOLCHAIN_FILE=$ndkDir/build/cmake/android.toolchain.cmake -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_shared -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16 -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS_RELEASE=-O3 -DCMAKE_CXX_FLAGS_RELEASE=-O3 -DGGML_NATIVE=OFF -DGGML_BUILD_TESTS=OFF -DGGML_BUILD_EXAMPLES=OFF")
    }

    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-o", jniLibsDir.absolutePath,
        "build", "--release"
    )

    // Copy libc++_shared.so from NDK (needed because Rust links against it
    // dynamically). Path is host-architecture and NDK-version aware.
    doLast {
        if (ndkDir.isNotEmpty()) {
            val candidates = listOf(
                file("$ndkDir/toolchains/llvm/prebuilt/$prebuiltDir/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"),
                file("$ndkDir/toolchains/llvm/prebuilt/$prebuiltDir/sysroot/usr/lib/aarch64-linux-android/26/libc++_shared.so"),
                file("$ndkDir/sources/cxx-stl/llvm-libc++/libs/arm64-v8a/libc++_shared.so")
            )
            val libcpp = candidates.firstOrNull { it.exists() }
            val destDir = File(jniLibsDir, "arm64-v8a")
            destDir.mkdirs()
            if (libcpp != null && libcpp.exists()) {
                libcpp.copyTo(File(destDir, "libc++_shared.so"), overwrite = true)
                println("Copied libc++_shared.so from NDK at: ${libcpp.absolutePath}")
            } else {
                val found = file(ndkDir).walkTopDown().firstOrNull {
                    it.name == "libc++_shared.so" && (it.path.contains("aarch64") || it.path.contains("arm64-v8a"))
                }
                if (found != null && found.exists()) {
                    found.copyTo(File(destDir, "libc++_shared.so"), overwrite = true)
                    println("Copied fallback libc++_shared.so from NDK at: ${found.absolutePath}")
                } else {
                    println("WARNING: libc++_shared.so not located in NDK directory, proceeding")
                }
            }
        }
    }
}

// Wire the cargo-ndk build into the Android build lifecycle for APK/AAB builds
// (skipping heavy Rust compilation during pure unit testing/linting to conserve CPU).
// Mixed invocations (e.g. `assembleDebug testDebugUnitTest`) must compile native code.
if (needsNativeBuild(requestedTaskNames)) {
    tasks.named("preBuild") {
        dependsOn(cargoNdkBuild)
    }
}

// ---------------------------------------------------------------------------
// Model asset download task
// ---------------------------------------------------------------------------
// The bundled model is only downloaded for release builds. Debug builds ship
// without it to keep the APK under Telegram's 50 MB file-size limit; the app
// downloads the model from Hugging Face on first run.

data class ModelFile(val name: String, val sha256: String)

// The bundled GGUF goes into the model_assets asset pack so the base module
// stays under the Play Store 200 MB compressed-download limit.
//
// Default model: Nemotron 3.5 ASR Streaming 0.6B in Q5_K_M (the quantization
// with the optimal accuracy/resource trade-off: 25.5% smaller than Q8_0,
// saving ~210 MiB RAM while maintaining streaming precision).
// Cache-aware streaming + native language detection (40 language-locales);
// the engine falls back to the device-locale hint for Canary-family models
// without native detection. SHA-256 is the HF LFS oid of the file.
val modelPackFiles = listOf(
    ModelFile("nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf",
        "86429e8c4f7fdcf9b3312269ad1ca6669478ba7805331c4aea7a2e33e9910d65"),
)

// Pinned to a verified immutable commit, not `resolve/main`: a later
// upstream push must not be able to change what this build downloads.
// The SHA-256 below (the HF LFS oid at that commit) proves the bytes.
val huggingFaceRepo =
    "https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd"

fun downloadToDir(assetsDir: File, files: List<ModelFile>) {
    assetsDir.mkdirs()
    // Remove stale GGUF files not in the current list: an app upgrade can
    // swap the bundled model, and a leftover old file would otherwise be
    // picked up by the engine's single-GGUF lookup.
    assetsDir.listFiles()?.forEach { f ->
        if (f.isFile && f.extension.equals("gguf", ignoreCase = true)
            && files.none { it.name == f.name }) {
            println("  - removing stale model asset ${f.name}")
            f.delete()
        }
    }
    files.forEach { model ->
        val destFile = File(assetsDir, model.name)
        if (destFile.exists() && model.sha256.isNotEmpty()) {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(destFile).use { fis ->
                val buf = ByteArray(8192)
                var read: Int
                while (fis.read(buf).also { read = it } != -1) {
                    digest.update(buf, 0, read)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash == model.sha256) {
                println("  ✓ ${model.name} already downloaded and verified")
                return@forEach
            } else {
                println("  ✗ ${model.name} checksum mismatch, re-downloading...")
                destFile.delete()
            }
        }

        if (!destFile.exists()) {
            println("  ↓ Downloading ${model.name}...")
            val downloadUrl = "$huggingFaceRepo/${model.name}?download=true"
            val proc = ProcessBuilder("curl", "-L", "-f", "-o", destFile.absolutePath, downloadUrl)
                .inheritIO()
                .start()
            val exitCode = proc.waitFor()
            if (exitCode != 0) {
                throw GradleException("Failed to download ${model.name} (curl exit code $exitCode)")
            }

            if (model.sha256.isNotEmpty()) {
                val digest = MessageDigest.getInstance("SHA-256")
                FileInputStream(destFile).use { fis ->
                    val buf = ByteArray(8192)
                    var read: Int
                    while (fis.read(buf).also { read = it } != -1) {
                        digest.update(buf, 0, read)
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (hash != model.sha256) {
                    throw GradleException(
                        "Checksum verification failed for ${model.name}:\n" +
                        "  Expected: ${model.sha256}\n" +
                        "  Got:      $hash"
                    )
                }
                println("  ✓ ${model.name} verified")
            }
        }
    }
}

val downloadModels = tasks.register("downloadModels") {
    description = "Download the built-in speech model (GGUF)"
    group = "build"

    // The GGUF -> asset pack (separate install-time delivery)
    val packAssetsDir = rootProject.file("model_assets/src/main/assets/builtin-model")
    outputs.dir(packAssetsDir)

    doLast {
        downloadToDir(packAssetsDir, modelPackFiles)
    }
}

// QA gate that mirrors Handy-Android's `checkModelCatalog` (AGENTS.md §3
// "Validación y estilo"). It verifies the SHA-256 of every *present* bundled
// model asset against the hash declared in `modelPackFiles` and fails the build
// on any mismatch. When no asset is present (e.g. a plain debug assemble, where
// `downloadModels` is intentionally skipped to keep the APK small) it is a safe
// no-op and the runtime download path is responsible for fetching/verifying.
val checkModels = tasks.register("checkModels") {
    description = "QA gate: verify bundled model asset SHA-256 matches declared hash"
    group = "verification"

    val packAssetsDir = rootProject.file("model_assets/src/main/assets/builtin-model")

    doLast {
        var checked = 0
        for (model in modelPackFiles) {
            val asset = File(packAssetsDir, model.name)
            if (!asset.exists()) continue
            checked++

            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(asset).use { fis ->
                val buf = ByteArray(8192)
                var n: Int
                while (fis.read(buf).also { n = it } != -1) {
                    digest.update(buf, 0, n)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash != model.sha256) {
                throw GradleException(
                    "checkModels: checksum mismatch for ${model.name}\n" +
                        "  Expected: ${model.sha256}\n" +
                        "  Got:      $hash"
                )
            }
            println("  checkModels: \u2713 ${model.name} SHA-256 verified")
        }
        if (checked == 0) {
            println("checkModels: no bundled model asset present (verification skipped; runtime downloads verify on first run)")
        }
    }
}

// Run the model-hash gate as part of `check` so CI invokes it alongside tests.
tasks.named("check") {
    dependsOn(checkModels)
}

// ---------------------------------------------------------------------------
// Artifact-level model gates
// ---------------------------------------------------------------------------
// `checkModels` above validates the *source* asset. That is necessary but not
// sufficient: a correct source file proves nothing about what ended up inside
// the thing we are about to publish, and the packaging path is exactly where the
// APK/AAB divergence lives. These two gates therefore open the produced archive
// and assert the model is inside it — and, for the AAB, that it is inside it
// exactly once (a second copy in the base module would be delivered twice).
//
// Each gate is wired as a dependency of the lifecycle task that produces its
// artifact, so a release artifact cannot be produced without its gate having
// run and passed. A failure therefore names the delivery problem instead of
// silently shipping a smaller APK.
// Read once, at configuration time (a CLI property cannot change mid-build).
val allowModelLessReleaseApk =
    (providers.gradleProperty("auratranscribe.allowModelLessReleaseApk").orNull ?: "false")
        .toBoolean()

val verifyReleaseApkModel = tasks.register("verifyReleaseApkModel") {
    description = "Gate: the release APK must contain the bundled GGUF exactly once"
    group = "verification"
    dependsOn("packageRelease")

    val outputsDir = layout.buildDirectory.dir("outputs/apk/release")
    val modelSourceDir = rootProject.file("model_assets/src/main/assets/builtin-model")
    val modelDocuments = linkedMapOf(
        "MODEL_LICENSE.md" to rootProject.file("MODEL_LICENSE.md"),
        "MODEL_NOTICE.md" to rootProject.file("MODEL_NOTICE.md"),
    )

    doLast {
        val artifacts = newestArchives(outputsDir.get().asFile, ".apk")
        if (artifacts.isEmpty()) {
            throw GradleException(
                "verifyReleaseApkModel: packageRelease produced no APK in " +
                    "${outputsDir.get().asFile}. The gate cannot verify anything."
            )
        }
        val expected = modelPackFiles.associate { it.name to File(modelSourceDir, it.name).length() }
        artifacts.forEach { apk ->
            verifyModelInArchive(
                apk, expected, "APK",
                allowModelLess = allowModelLessReleaseApk,
                optOutProperty = "auratranscribe.allowModelLessReleaseApk",
            )
            verifyModelDocumentsInArchive(apk, "APK", modelDocuments)
        }
    }
}

val verifyReleaseBundleModel = tasks.register("verifyReleaseBundleModel") {
    description = "Gate: the release AAB must carry the bundled GGUF in the asset pack, exactly once"
    group = "verification"
    // `packageReleaseBundle` only writes an *intermediate* bundle
    // (intermediates/intermediary_bundle/release/packageReleaseBundle/…). The
    // file under outputs/bundle/release is written by `signReleaseBundle`, which
    // also runs when there is no signing config (it then just aligns/copies).
    // Depending on the packaging task alone opened the output path while it was
    // still being written and failed with "zip END header not found"; verified
    // empirically by inspecting the bundle intermediates directory.
    dependsOn("signReleaseBundle")

    val outputsDir = layout.buildDirectory.dir("outputs/bundle/release")
    val modelSourceDir = rootProject.file("model_assets/src/main/assets/builtin-model")
    val modelDocuments = linkedMapOf(
        "MODEL_LICENSE.md" to rootProject.file("MODEL_LICENSE.md"),
        "MODEL_NOTICE.md" to rootProject.file("MODEL_NOTICE.md"),
    )

    doLast {
        val artifacts = newestArchives(outputsDir.get().asFile, ".aab")
        if (artifacts.isEmpty()) {
            throw GradleException(
                "verifyReleaseBundleModel: packageReleaseBundle produced no AAB in " +
                    "${outputsDir.get().asFile}. The gate cannot verify anything."
            )
        }
        val expected = modelPackFiles.associate { it.name to File(modelSourceDir, it.name).length() }
        // No opt-out here: an AAB without the model is not a valid delivery for
        // this app, and its whole point is the install-time asset pack.
        artifacts.forEach { aab ->
            verifyModelInArchive(aab, expected, "AAB", allowModelLess = false, optOutProperty = null)
            verifyModelDocumentsInArchive(aab, "AAB", modelDocuments)
        }
    }
}

// Wire the gates into the lifecycle tasks that produce their artifact. These are
// dependencies rather than finalizers on purpose: a failure has to fail the task
// the user actually asked for.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn(verifyReleaseApkModel)
}
tasks.matching { it.name == "bundleRelease" }.configureEach {
    dependsOn(verifyReleaseBundleModel)
}

// ---------------------------------------------------------------------------
// Regression gate for the packaging decision and the model verifier
// ---------------------------------------------------------------------------
// The APK/AAB hazard is only really fixed if a future edit cannot reintroduce it,
// so this gate drives the *same* `packagingDecision()` the build itself uses and
// the *same* `verifyModelInArchive()` that guards the release artifacts, against a
// table of cases and a set of synthetic archives.
//
// Both halves matter and neither is a copy of the implementation:
//   * the decision table pins the invocation classification (APK-only, AAB-only,
//     combined, debug-only, verification-only, aggregators, no tasks at all);
//   * the archive table pins accept/reject behaviour for a correctly placed
//     model, an asset-pack AAB, a model delivered twice (base + pack), a model in
//     the wrong directory, a nested path that only *ends* in the expected suffix,
//     the wrong module for the artifact kind, a valid copy accompanied by a stray
//     duplicate, a truncated entry, and a missing model — including the documented
//     model-less escape hatch, which must only be honoured when it is explicitly
//     enabled and only for archives with no model at all.
//
// It is a Gradle task rather than a JVM unit test on purpose: the logic lives in
// this script, and a JVM test could only ever exercise a re-implementation. It
// needs no model download, no SDK and no native build — it writes a handful of
// tiny zips into the build directory.
val verifyPackagingDecision = tasks.register("verifyPackagingDecision") {
    description =
        "QA gate: exercise the APK/AAB packaging decision and the bundled-model verifier"
    group = "verification"

    doLast {
        runPackagingDecisionGate(layout.buildDirectory.dir("tmp/packaging-decision-gate").get().asFile)
    }
}

// Native packaging gate: every shipped .so must be 16 KB page-size aligned
// (Android 17 requirement). `extractNativeLibs=false` + a 16 KB max-page-size
// link is what makes this true; this task proves it on the built artifact
// instead of trusting the flags.
//
// IMPORTANT (Gradle Kotlin DSL): nothing may be registered *after* the last
// top-level `fun` declaration in this script. A script body stops being
// executed at that point, so every `tasks.register { }` must appear above the
// helper functions, which are therefore kept at the very bottom of the file.
// The original bug was exactly this: `checkNativeAlignment` was registered
// below `verifyNativeAlignment()`, so it never existed as a task at all and
// `check` silently did not depend on it.
//
// The project's own arm64-v8a libraries, as produced by cargoNdkBuild: the Rust
// engine and the dynamically linked NDK C++ runtime (Bionic does not bundle
// libc++, and transcribe-cpp links it dynamically). Both are required for every
// variant - an APK/AAB missing either fails at load time. Dependency-contributed
// .so files exist only in AGP's merged output and are never a substitute.
val REQUIRED_PROJECT_NATIVE_LIBS =
    listOf("libandroid_transcribe_app.so", "libaura_llm.so", "libc++_shared.so")

/** Outcome of one native-alignment pass (see [nativeAlignmentVerdict]). */
data class NativeAlignmentReport(
    val missingRequired: List<String>,
    val verified: List<String>,
    val failures: List<String>,
) {
    val ok: Boolean get() = missingRequired.isEmpty() && failures.isEmpty()
}

val checkNativeAlignment = tasks.register("checkNativeAlignment") {
    description = "QA gate: verify native libraries are 16 KB page-size aligned"
    group = "verification"

    // Self-sufficient by design: the gate pulls in the native build so it can
    // never verify an empty set. It used to inventory `src/main/jniLibs` at
    // CONFIGURATION time, which is empty on a fresh checkout (jniLibs is
    // gitignored) and stayed empty even after cargoNdkBuild wrote the .so files
    // later in the same invocation; the old `checked == 0` guard was then
    // satisfied by dependency libraries from the merged output. The release
    // workflow ran exactly that way - gate before the first build - and greened
    // on mlkit's libtranslate_jni.so while the Rust engine did not exist yet.
    // cargoNdkBuild is registered unconditionally above; on an invocation whose
    // build already produced the .so files this dependency is UP-TO-DATE and
    // costs nothing.
    dependsOn(cargoNdkBuild)

    // The gate inspects AGP's *merged* native libraries rather than a previously
    // packaged APK. The merged output is the exact set of .so files that gets
    // copied into the APK/AAB, and it is regenerated for every variant this
    // build produces. Scanning a stale APK left over from an earlier build
    // would fail the gate for a reason unrelated to the artifact being built
    // now - which is precisely what happened when mlkit-translate was upgraded:
    // the leftover debug APK still contained the old 4 KB-aligned library.
    val mergedNativeLibs = layout.buildDirectory.dir("intermediates/merged_native_libs")

    doLast {
        // Recompute at EXECUTION time, not configuration time: the directory is
        // written by cargoNdkBuild, which may only run after configuration.
        val projectLibs = file("src/main/jniLibs/arm64-v8a")
            .listFiles { f -> f.isFile && f.extension == "so" }
            ?.sortedBy { it.name }
            ?: emptyList()

        // Dependency-contributed libraries, taken from the merged output of
        // every variant (the merge tasks are forced to run first, below). This
        // is the source that caught mlkit-translate 17.0.2 shipping a 4 KB
        // aligned libtranslate_jni.so (fixed in 17.0.3).
        val mergedLibs = mutableListOf<Pair<File, String>>()
        val mergedRoot = mergedNativeLibs.get().asFile
        if (mergedRoot.exists()) {
            mergedRoot.listFiles()?.forEach { variant ->
            variant.listFiles()?.forEach { mergeTask ->
                val arm64 = File(mergeTask, "out/lib/arm64-v8a")
                arm64.listFiles { f -> f.isFile && f.extension == "so" }
                    ?.sortedBy { it.name }
                    ?.forEach { so ->
                        mergedLibs.add(so to "${variant.name}/arm64-v8a/${so.name}")
                    }
            }
        }
        }

        val report = nativeAlignmentVerdict(projectLibs, mergedLibs) { so, label ->
            verifyNativeAlignment(so, label)
        }
        if (!report.ok) {
            throw GradleException(nativeAlignmentFailureMessage(report))
        }
        println(
            "  checkNativeAlignment: ${report.verified.size} native libraries verified " +
                "(project: ${projectLibs.joinToString(", ") { it.name }})"
        )
    }
}

// Regression gate for the native-alignment logic above. Like
// verifyPackagingDecision it drives the REAL production functions
// (missingRequiredProjectLibs + nativeAlignmentVerdict) against synthetic
// inputs, so it needs no native build, no SDK and no model download - it is a
// hard gate in the cheap validate jobs of both workflows.
val verifyNativeAlignmentGate = tasks.register("verifyNativeAlignmentGate") {
    description =
        "QA gate: exercise the required project-library set and the native-alignment verdict"
    group = "verification"

    doLast {
        runNativeAlignmentGate(layout.buildDirectory.dir("tmp/native-alignment-gate").get().asFile)
    }
}

// Regression gate for the model-download predicate. It drives the REAL
// `shouldWireModelDownload` used by the `preBuild` wiring above over a table of
// task names, so a future edit cannot quietly make `bundleDebug` (or a
// lint-only run) fetch 560 MB again, or make a release build skip it.
val verifyModelDownloadDecision = tasks.register("verifyModelDownloadDecision") {
    description =
        "QA gate: exercise which invocations wire the bundled-model download into preBuild"
    group = "verification"

    doLast {
        val cases = listOf(
            Triple("bundleDebug", listOf("bundleDebug"), false),
            Triple("assembleDebug", listOf("assembleDebug"), false),
            Triple("packageDebug", listOf("packageDebug"), false),
            Triple("debug bundle + debug test", listOf("bundleDebug", "testDebugUnitTest"), false),
            Triple("bundleRelease", listOf("bundleRelease"), true),
            Triple("assembleRelease", listOf("assembleRelease"), true),
            Triple("installRelease", listOf("installRelease"), true),
            Triple("publishReleaseBundle", listOf("publishReleaseBundle"), true),
            Triple("project-qualified :app:bundleRelease", listOf(":app:bundleRelease"), true),
            Triple("mixed debug + release", listOf("assembleDebug", "assembleRelease"), true),
            Triple("umbrella build", listOf("build"), true),
            Triple("umbrella assemble", listOf("assemble"), true),
            Triple("umbrella bundle", listOf("bundle"), true),
            Triple("testReleaseUnitTest", listOf("testReleaseUnitTest"), false),
            Triple("lintRelease", listOf("lintRelease"), false),
            Triple("checkModels", listOf("checkModels"), false),
            Triple("tasks", listOf("tasks"), false),
            Triple("empty invocation", emptyList(), false),
        )

        var failures = 0
        for ((label, tasks, expected) in cases) {
            val actual = shouldWireModelDownload(tasks)
            if (actual != expected) {
                failures++
                println(
                    "  verifyModelDownloadDecision: FAIL '$label' $tasks -> $actual, expected $expected"
                )
            } else {
                println("  verifyModelDownloadDecision: ok   '$label' -> $actual")
            }
        }
        if (failures > 0) {
            throw GradleException(
                "verifyModelDownloadDecision: $failures of ${cases.size} cases wrong. " +
                    "A debug/verification invocation must not download the 560 MB model, " +
                    "and a release invocation must download it."
            )
        }
        println("  verifyModelDownloadDecision: ${cases.size} task-selection cases verified")
    }
}

tasks.named("check") {
    dependsOn(checkNativeAlignment)
    dependsOn(verifyPackagingDecision)
    dependsOn(verifyNativeAlignmentGate)
    dependsOn(verifyModelDownloadDecision)
}

// Only download the bundled model when the invocation actually produces a
// *release* artifact. The debug variant ships without a model on purpose (it
// downloads one at first run), so `bundleDebug`/`assembleDebug` must never
// fetch 560 MB.
//
// Two earlier predicates were wrong in opposite directions:
//   * `taskNames.any { it.contains("Debug") }` skipped the download for
//     `assembleDebug assembleRelease`, so the release APK in that invocation had
//     no model — silently, exactly like the bundle/APK confusion above;
//   * `contains("Release") || contains("bundle")` matched any task name with
//     "bundle" in it, so a plain `./gradlew bundleDebug` downloaded the model.
// `shouldWireModelDownload` (bottom of this file) now derives the answer from the
// release variant only, and `verifyModelDownloadDecision` exercises it.
val copyModelLicense = tasks.register<Copy>("copyModelLicense") {
    description = "Copies MODEL_LICENSE.md and MODEL_NOTICE.md into model_assets for release packaging"
    group = "build"
    val licenseSrc = rootProject.file("MODEL_LICENSE.md")
    val noticeSrc = rootProject.file("MODEL_NOTICE.md")
    doFirst {
        if (!licenseSrc.isFile || !noticeSrc.isFile) {
            throw GradleException(
                "copyModelLicense: MODEL_LICENSE.md and MODEL_NOTICE.md must both exist at the " +
                    "repository root; the model cannot be distributed without them."
            )
        }
    }
    from(licenseSrc)
    from(noticeSrc)
    into(rootProject.file("model_assets/src/main/assets"))
}

if (shouldWireModelDownload(requestedTaskNames)) {
    tasks.named("preBuild") {
        dependsOn(downloadModels)
        dependsOn(copyModelLicense)
    }
}

// ---------------------------------------------------------------------------
// Helper functions. Keep them LAST: the script body is not executed past the
// final top-level `fun` (see the note above `checkNativeAlignment`).
// ---------------------------------------------------------------------------

/**
 * Reads the alignment of every PT_LOAD segment of an ELF shared object.
 *
 * The alignment is the LAST whitespace-separated token of a `readelf -l` LOAD
 * row, e.g.
 *
 *   LOAD  0x0b1f80 0x0b5f80 0x0b5f80 0x258480 0x258480 R E 0x4000
 *
 * (Type, Offset, VirtAddr, PhysAddr, FileSiz, MemSiz, Flg, Align). Note the Flg
 * column may itself contain a space ("R E"), which is why the row is split on
 * whitespace and only the tail token is read.
 */
fun readLoadAlignments(so: File): List<Long> {
    val process = ProcessBuilder("readelf", "-lW", so.absolutePath)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().readText()
    process.waitFor()
    val aligns = mutableListOf<Long>()
    for (line in output.lineSequence()) {
        if (!line.trimStart().startsWith("LOAD")) continue
        val last = line.trim().split(Regex("\\s+")).lastOrNull() ?: continue
        val value = last.removePrefix("0x").toLongOrNull(16) ?: continue
        aligns.add(value)
    }
    return aligns
}

/**
 * Throws when any PT_LOAD segment of [so] is aligned to less than 16 KB.
 *
 * Split out as a top-level function on purpose: a local function declared inside
 * a `tasks.register { }` configuration lambda silently prevented the task from
 * being registered at all in the Kotlin DSL, which made the gate invisible
 * rather than failing loudly.
 */
fun verifyNativeAlignment(so: File, label: String) {
    val aligns = readLoadAlignments(so)
    val min = aligns.minOrNull()
    if (min == null) {
        throw GradleException("checkNativeAlignment: no LOAD segments found in $label")
    }
    if (min < 16384) {
        throw GradleException(
            "checkNativeAlignment: $label has a LOAD alignment of $min bytes (< 16384). " +
                "Android 17 requires 16 KB page-size aligned native libraries. " +
                "For a dependency library, upgrade it to a release that is 16 KB aligned."
        )
    }
    println("  checkNativeAlignment: OK $label LOAD alignment ${min}B")
}

/**
 * Returns the required project libraries that [presentLibNames] does not
 * contain. Pure so the regression gate drives the exact rule the task uses: an
 * empty or partial `src/main/jniLibs/arm64-v8a` directory must fail, no matter
 * which dependency libraries exist in the merged output.
 */
fun missingRequiredProjectLibs(presentLibNames: List<String>): List<String> =
    REQUIRED_PROJECT_NATIVE_LIBS.filterNot { it in presentLibNames }

/**
 * Runs [verifier] over every project library (labeled with its file name) and
 * over every merged dependency library (labeled by the caller, e.g.
 * `debug/arm64-v8a/libtranslate_jni.so`), collecting failures instead of
 * stopping at the first one.
 *
 * The report fails when a required project library is absent or when the
 * verifier rejects any library. Checking the required set by name is what
 * replaces the old `checked == 0` count: a count was satisfiable by an
 * unrelated dependency .so while the Rust engine had not even been built -
 * exactly how this gate used to pass in the release workflow, where it ran
 * before the first build. Callers must hand in the directory listings taken at
 * execution time.
 */
fun nativeAlignmentVerdict(
    projectLibs: List<File>,
    mergedLibs: List<Pair<File, String>>,
    verifier: (File, String) -> Unit,
): NativeAlignmentReport {
    val missing = missingRequiredProjectLibs(projectLibs.map { it.name })
    val verified = mutableListOf<String>()
    val failures = mutableListOf<String>()
    projectLibs.forEach { so ->
        try {
            verifier(so, so.name)
            verified.add(so.name)
        } catch (e: Exception) {
            failures.add("${so.name}: ${e.message}")
        }
    }
    mergedLibs.forEach { (so, label) ->
        try {
            verifier(so, label)
            verified.add(label)
        } catch (e: Exception) {
            failures.add("$label: ${e.message}")
        }
    }
    return NativeAlignmentReport(missing, verified, failures)
}

/** Builds the failure message for a rejected [NativeAlignmentReport]. */
fun nativeAlignmentFailureMessage(report: NativeAlignmentReport): String {
    val parts = mutableListOf<String>()
    if (report.missingRequired.isNotEmpty()) {
        parts.add(
            "checkNativeAlignment: the project's own native libraries are missing from " +
                "src/main/jniLibs/arm64-v8a: ${report.missingRequired.joinToString(", ")}. " +
                "Both the Rust engine (libandroid_transcribe_app.so) and the NDK C++ runtime " +
                "(libc++_shared.so) are required for every variant; dependency .so files from " +
                "the merged output never satisfy this gate. cargoNdkBuild is a dependency of " +
                "this task, so a missing file means that build did not produce it (e.g. the " +
                "NDK's libc++_shared.so was not found)."
        )
    }
    if (report.failures.isNotEmpty()) {
        parts.add(
            "checkNativeAlignment: 16 KB alignment failures: " +
                report.failures.joinToString("; ")
        )
    }
    return parts.joinToString("\n")
}

/**
 * Asserts one [nativeAlignmentVerdict] outcome in BOTH directions: a gate that
 * suddenly accepts a missing Engine is as broken as one that rejects a correct
 * pair, and only the happy path would hide the first.
 */
fun expectNativeAlignmentOutcome(
    caseLabel: String,
    projectLibs: List<File>,
    mergedLibs: List<Pair<File, String>>,
    failingLabels: Set<String>,
    shouldPass: Boolean,
    expectedMissing: List<String>,
    expectedFailureLabels: List<String> = emptyList(),
    expectedVerified: List<String> = emptyList(),
) {
    val verifier: (File, String) -> Unit = { _, label ->
        if (label in failingLabels) {
            throw GradleException("synthetic misalignment: $label")
        }
    }
    val report = nativeAlignmentVerdict(projectLibs, mergedLibs, verifier)
    if (report.ok != shouldPass) {
        throw GradleException(
            "verifyNativeAlignmentGate: '$caseLabel' must " +
                (if (shouldPass) "pass" else "fail") +
                " but was ${if (report.ok) "accepted" else "rejected"} " +
                "(missing=${report.missingRequired}, failures=${report.failures})."
        )
    }
    if (report.missingRequired != expectedMissing) {
        throw GradleException(
            "verifyNativeAlignmentGate: '$caseLabel' reported missing " +
                "${report.missingRequired} but expected $expectedMissing."
        )
    }
    for (expected in expectedFailureLabels) {
        if (report.failures.none { it.startsWith("$expected:") }) {
            throw GradleException(
                "verifyNativeAlignmentGate: '$caseLabel' must name $expected in its failures, " +
                    "but reported ${report.failures}."
            )
        }
    }
    for (expected in expectedVerified) {
        if (expected !in report.verified) {
            throw GradleException(
                "verifyNativeAlignmentGate: '$caseLabel' must verify $expected, " +
                    "but verified only ${report.verified}."
            )
        }
    }
    if (!report.ok) {
        // A gate that fails without naming what is wrong is barely a gate: the
        // message the task throws must mention every missing/failed library.
        val message = nativeAlignmentFailureMessage(report)
        for (named in report.missingRequired + expectedFailureLabels) {
            if (named !in message) {
                throw GradleException(
                    "verifyNativeAlignmentGate: '$caseLabel' failure message does not name " +
                        "$named: $message"
                )
            }
        }
    }
}

/**
 * Body of the `verifyNativeAlignmentGate` gate: drives the real
 * [missingRequiredProjectLibs] and [nativeAlignmentVerdict] over a fixed table
 * of synthetic inputs. Everything is microscopic (a handful of stub files in
 * the build directory), so it runs in every CI job with no native build.
 */
fun runNativeAlignmentGate(workDir: File) {
    workDir.mkdirs()

    val engine = "libandroid_transcribe_app.so"
    val llmEngine = "libaura_llm.so"
    val cppShared = "libc++_shared.so"
    val unrelated = "libtranslate_jni.so"

    val lib: (String) -> File = { name ->
        File(workDir, name).apply {
            parentFile?.mkdirs()
            writeText("synthetic")
        }
    }

    // 1. Empty project dir: fail deterministically, naming ALL required libs.
    expectNativeAlignmentOutcome(
        "empty project dir", emptyList(), emptyList(), emptySet(), false,
        listOf(engine, llmEngine, cppShared),
    )

    // 2. Only libc++_shared.so present: both Rust libraries must be demanded,
    //    even though another project lib exists.
    expectNativeAlignmentOutcome(
        "only libc++_shared.so", listOf(lib(cppShared)), emptyList(), emptySet(), false,
        listOf(engine, llmEngine),
    )

    // 3. Only the ASR Engine present: libaura_llm.so and libc++_shared.so are required.
    expectNativeAlignmentOutcome(
        "only the Rust engine", listOf(lib(engine)), emptyList(), emptySet(), false,
        listOf(llmEngine, cppShared),
    )

    // 4. This is the original defect: dependency .so files from the merged
    //    output exist and verify fine, but the project's own libs were never
    //    built. Unrelated libraries must never satisfy the gate.
    val mergedOnly = listOf(lib(unrelated) to "debug/arm64-v8a/$unrelated")
    expectNativeAlignmentOutcome(
        "unrelated dependency libraries only", emptyList(), mergedOnly, emptySet(), false,
        listOf(engine, llmEngine, cppShared),
    )

    // 5. All required project libraries present and aligned: pass, and the dependency
    //    libraries from the merged output keep being verified (mlkit-translate
    //    regression coverage).
    expectNativeAlignmentOutcome(
        "all project libraries present", listOf(lib(engine), lib(llmEngine), lib(cppShared)),
        mergedOnly, emptySet(), true, emptyList(),
        expectedVerified = listOf(engine, llmEngine, cppShared, "debug/arm64-v8a/$unrelated"),
    )

    // 6. The verifier rejects one project lib: fail naming it (the other libs are
    //    still verified instead of aborting the whole pass).
    expectNativeAlignmentOutcome(
        "misaligned Rust engine", listOf(lib(engine), lib(llmEngine), lib(cppShared)),
        emptyList(), setOf(engine), false, emptyList(),
        expectedFailureLabels = listOf(engine),
        expectedVerified = listOf(llmEngine, cppShared),
    )

    // 7. The verifier rejects a merged dependency lib: fail naming its variant
    //    label, while all project libs were verified.
    val mergedMisaligned = listOf(lib(unrelated) to "release/arm64-v8a/$unrelated")
    expectNativeAlignmentOutcome(
        "misaligned dependency library", listOf(lib(engine), lib(llmEngine), lib(cppShared)),
        mergedMisaligned, setOf("release/arm64-v8a/$unrelated"), false, emptyList(),
        expectedFailureLabels = listOf("release/arm64-v8a/$unrelated"),
        expectedVerified = listOf(engine, llmEngine, cppShared),
    )

    // 8. Every project library is verified, not just the required set.
    expectNativeAlignmentOutcome(
        "extra project library",
        listOf(lib(engine), lib(llmEngine), lib(cppShared), lib("libextra.so")),
        emptyList(), emptySet(), true, emptyList(),
        expectedVerified = listOf(engine, llmEngine, cppShared, "libextra.so"),
    )

    println(
        "  verifyNativeAlignmentGate: 8 required-lib and verdict cases verified " +
            "(accept and reject)"
    )
}

/**
 * Returns the newest archive with [extension] inside [dir], as a single-element
 * list (or an empty list when there is none).
 *
 * Only the newest file is returned on purpose. The packaging output directory is
 * not cleaned between builds, so an older APK/AAB — possibly one produced by an
 * earlier, broken invocation — can still be sitting there. Verifying every file
 * found would fail the gate for a reason that has nothing to do with the
 * artifact this build just produced; verifying the newest one tests exactly what
 * was packaged now. Extra files are reported so a stale artifact is still
 * visible rather than silently ignored.
 */
fun newestArchives(dir: File, extension: String): List<File> {
    val candidates = dir.listFiles { f -> f.isFile && f.name.endsWith(extension) }
        ?.sortedByDescending { it.lastModified() }
        ?: return emptyList()
    if (candidates.isEmpty()) return emptyList()
    val newest = candidates.first()
    if (candidates.size > 1) {
        println(
            "  newestArchives: ${candidates.size} *$extension files in ${dir.name}; " +
                "verifying the newest (${newest.name}); others: " +
                candidates.drop(1).joinToString(", ") { it.name }
        )
    }
    return listOf(newest)
}

/**
 * Opens [archive] and asserts that every model in [expected] (asset name to
 * uncompressed byte length) is packaged **exactly** at the artifact's packaging
 * path — with no suffix tolerance:
 *
 * * APK → `assets/builtin-model/<name>` (the release source set folds
 *   `model_assets/src/main/assets/` into the base module's `assets/` directory,
 *   see the `if (!isBundle)` block above);
 * * AAB → `model_assets/assets/builtin-model/<name>` (the install-time asset
 *   pack; a bundle stores each module's assets under `<module>/assets/`).
 *
 * A suffix match is deliberately not enough: a nested or wrong-module path that
 * *ends* in the expected suffix satisfies `endsWith`, yet the runtime would
 * never read the model from there. Duplicate delivery is detected by file name
 * anywhere in the archive, so a valid copy accompanied by a stray copy
 * elsewhere is rejected too. This mirrors `scripts/verify_release_artifact.py`,
 * which applies the same rule and additionally compares the content hash.
 *
 * Deliberately not a `tasks.register { }`-local function: see the note above
 * `checkNativeAlignment` about declarations truncating the Kotlin DSL script.
 */
fun verifyModelInArchive(
    archive: File,
    expected: Map<String, Long>,
    kind: String,
    allowModelLess: Boolean,
    optOutProperty: String?,
) {
    val allowedPrefix = if (kind.equals("AAB", ignoreCase = true)) {
        "model_assets/assets/builtin-model/"
    } else {
        "assets/builtin-model/"
    }
    // Fail closed: a malformed or unreadable archive must fail the gate with a
    // diagnostic instead of escaping as a raw IO stack trace.
    val zip = try {
        ZipFile(archive)
    } catch (e: IOException) {
        throw GradleException("$kind ${archive.name} is not a readable zip: ${e.message}", e)
    }
    zip.use {
        val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
        for ((modelName, expectedBytes) in expected) {
            val expectedPath = allowedPrefix + modelName
            // Any entry whose file name equals the model's is a copy of it,
            // wherever it sits: this is what catches nested and stray duplicates.
            val copies = entries.filter { it.name.substringAfterLast('/') == modelName }

            if (copies.none { it.name == expectedPath }) {
                if (copies.isNotEmpty()) {
                    // Present but misplaced: not "missing", so the model-less
                    // opt-in must not paper over it either.
                    val hatch = if (allowModelLess) {
                        " The model-less opt-in (-P$optOutProperty=true) only covers archives " +
                            "with no model at all."
                    } else {
                        ""
                    }
                    throw GradleException(
                        "$kind ${archive.name} packages $modelName at " +
                            copies.joinToString(", ") { it.name } + ", but the only valid " +
                            "delivery path for this artifact is $expectedPath — a path that " +
                            "merely ends in the expected suffix is not accepted." + hatch
                    )
                }
                if (allowModelLess) {
                    println(
                        "  $kind ${archive.name}: WARNING no $modelName inside — allowed by " +
                            "-P$optOutProperty=true. This artifact is NOT distributable."
                    )
                    continue
                }
                val cannotBeMissing = if (optOutProperty == null) {
                    "There is no opt-out for this delivery path ($kind): the install-time asset " +
                        "pack is the only correct way to ship it."
                } else {
                    "To build an artifact WITHOUT the model for local testing only, pass " +
                        "-P$optOutProperty=true — never distribute that one."
                }
                throw GradleException(
                    "$kind ${archive.name} does not contain $expectedPath. A release $kind must " +
                        "ship the bundled model. If the GGUF was never fetched, run " +
                        "`./gradlew downloadModels` (a release build wires it into preBuild " +
                        "automatically). If the model was removed from " +
                        "model_assets/src/main/assets/builtin-model by hand, restore it. " +
                        cannotBeMissing
                )
            }
            if (copies.size > 1) {
                throw GradleException(
                    "$kind ${archive.name} contains $modelName ${copies.size} times " +
                        "(${copies.joinToString(", ") { it.name }}). The model must be delivered " +
                        "exactly once: an APK carries it at $expectedPath, an AAB only in the " +
                        ":model_assets asset pack. Packaging both copies ships ~560 MB twice."
                )
            }

            val entry = copies.first { it.name == expectedPath }
            if (expectedBytes > 0 && entry.size != expectedBytes) {
                throw GradleException(
                    "$kind ${archive.name} packages $expectedPath at ${entry.size} bytes, but the " +
                        "source asset is $expectedBytes bytes. The packaged model is truncated " +
                        "or stale; re-run `./gradlew downloadModels` (it verifies the SHA-256 on " +
                        "download)."
                )
            }
            println(
                "  $kind ${archive.name}: OK ${entry.name} (${entry.size} bytes, " +
                    "delivered once)"
            )
        }

        // Directory-level guard: `assets/builtin-model/` may appear only at the
        // artifact's allowed location. Catches undeclared leftovers (e.g. a
        // stale GGUF merged into an unexpected module) that name matching alone
        // would miss.
        val stray = entries.filter {
            "assets/builtin-model/" in it.name && !it.name.startsWith(allowedPrefix)
        }
        if (stray.isNotEmpty()) {
            throw GradleException(
                "$kind ${archive.name} contains the bundled-model directory outside " +
                    "$allowedPrefix (${stray.joinToString(", ") { it.name }}). The model must " +
                    "be delivered only at $allowedPrefix<model>."
            )
        }
    }
}

/**
 * Asserts that each model document in [documents] is packaged at the exact
 * artifact path, exactly once, and is byte-identical to its repository source.
 *
 * The license and NOTICE are small, so content equality (not just length) is
 * cheap and catches a stale copy generated by an earlier build. They live next
 * to the GGUF in the APK's `assets/` or the AAB's `model_assets/assets/`.
 */
fun verifyModelDocumentsInArchive(archive: File, kind: String, documents: Map<String, File>) {
    val prefix = if (kind.equals("AAB", ignoreCase = true)) {
        "model_assets/assets/"
    } else {
        "assets/"
    }
    val zip = try {
        ZipFile(archive)
    } catch (e: IOException) {
        throw GradleException("$kind ${archive.name} is not a readable zip: ${e.message}", e)
    }
    zip.use {
        val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
        for ((name, source) in documents) {
            if (!source.isFile) {
                throw GradleException(
                    "$kind ${archive.name}: source document $name is missing at " +
                        "${source.absolutePath}; refusing to verify an archive without it."
                )
            }
            val expectedPath = prefix + name
            val copies = entries.filter { it.name.substringAfterLast('/') == name }
            if (copies.none { it.name == expectedPath }) {
                throw GradleException(
                    "$kind ${archive.name} does not contain $expectedPath. The model license " +
                        "and NOTICE must ship next to the model at exactly that path."
                )
            }
            if (copies.size > 1) {
                throw GradleException(
                    "$kind ${archive.name} contains $name ${copies.size} times " +
                        "(${copies.joinToString(", ") { it.name }}); it must be delivered once."
                )
            }
            val packaged = zip.getInputStream(copies.single()).readBytes()
            if (!packaged.contentEquals(source.readBytes())) {
                throw GradleException(
                    "$kind ${archive.name} packages $expectedPath with stale or corrupted " +
                        "content; it must be byte-identical to ${source.absolutePath}."
                )
            }
            println("  $kind ${archive.name}: OK $expectedPath (${packaged.size} bytes, exact copy)")
        }
    }
}

/**
 * Splits an invocation's task names into `(apkProducers, bundleProducers)`.
 *
 * Accepts raw Gradle names (`:app:assembleRelease`) as well as already stripped
 * ones (`assembleRelease`): the configuration block passes stripped names, but
 * the regression table below deliberately exercises both, so the function must
 * not depend on its caller having normalised them.
 *
 * A name is a bundle producer if it mentions `bundle` (bundleRelease, bundle,
 * installReleaseBundle, publishReleaseBundle, …). It is an APK producer if it
 * looks like packaging/lifecycle work but does not mention `bundle` — `assemble`
 * and `install` cover assembleRelease and the installRelease* tasks, `package`
 * covers the packaging tasks, and the bare `build` aggregator builds every
 * variant including release. Anything else (`clean`, `test*`, `lint*`,
 * `checkModels`, …) belongs to neither set.
 *
 * Deliberately conservative: `assembleDebug bundleRelease` is reported as
 * ambiguous even though the debug APK needs no model, because guessing which
 * artifact the caller meant is what produced the original 32 MB model-less APK.
 */
fun packagingTaskSets(taskNames: List<String>): Pair<List<String>, List<String>> {
    val bare = taskNames.map { it.substringAfterLast(':') }
    val bundles = bare.filter { it.contains("bundle", ignoreCase = true) }
    val apks = bare.filter { name ->
        !name.contains("bundle", ignoreCase = true) && (
            name.startsWith("assemble") ||
                name.startsWith("install") ||
                name.startsWith("package") ||
                name == "build"
            )
    }
    return apks to bundles
}

/**
 * The complete APK-vs-app-bundle decision for one Gradle invocation:
 * `Triple(apkProducers, bundleProducers, mode)` where `mode` is `"apk"`,
 * `"bundle"`, `"ambiguous"` or `"neither"`.
 *
 * `"ambiguous"` is the state the configuration block refuses to build: a single
 * invocation that asks for both artifacts cannot give the APK its base-module
 * model and keep the AAB's model only in the asset pack at the same time.
 *
 * Declared as a function rather than a top-level `val` on purpose: script-level
 * properties are initialised in declaration order, so one declared at the bottom
 * of this file would still be null where the decision is consumed near the top.
 */
fun packagingDecision(taskNames: List<String>): Triple<List<String>, List<String>, String> {
    val (apks, bundles) = packagingTaskSets(taskNames)
    val mode = when {
        apks.isNotEmpty() && bundles.isNotEmpty() -> "ambiguous"
        bundles.isNotEmpty() -> "bundle"
        apks.isNotEmpty() -> "apk"
        else -> "neither"
    }
    return Triple(apks, bundles, mode)
}

/** Writes a tiny ZIP containing exactly [entries] (entry path to raw content). */
fun writeProbeArchive(target: File, entries: List<Pair<String, ByteArray>>) {
    target.parentFile?.mkdirs()
    ZipOutputStream(target.outputStream().buffered()).use { zip ->
        for ((path, bytes) in entries) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(bytes)
            zip.closeEntry()
        }
    }
}

/**
 * Runs [verifyModelInArchive] over a probe archive and asserts the outcome.
 *
 * [shouldPass] is the contract under test in BOTH directions: a gate that
 * suddenly accepts a model-less artifact is as broken as one that rejects a
 * correct one, and only asserting the happy path would hide the first.
 *
 * [kind] is the artifact shape under test ("APK" or "AAB") — it selects the
 * exact packaging path the probe must be held to, so a probe can pin the
 * wrong-module cases in both directions.
 */
fun expectModelGateOutcome(
    archive: File,
    expected: Map<String, Long>,
    kind: String,
    allowModelLess: Boolean,
    label: String,
    shouldPass: Boolean,
) {
    val outcome = runCatching {
        verifyModelInArchive(
            archive,
            expected,
            kind,
            allowModelLess,
            if (allowModelLess) "auratranscribe.allowModelLessReleaseApk" else null,
        )
    }
    if (shouldPass && outcome.isFailure) {
        throw GradleException(
            "verifyPackagingDecision: '$label' must pass the bundled-model gate, but it was " +
                "rejected: ${outcome.exceptionOrNull()?.message ?: "no message"}"
        )
    }
    if (!shouldPass && outcome.isSuccess) {
        throw GradleException(
            "verifyPackagingDecision: '$label' must be REJECTED by the bundled-model gate, but it " +
                "passed. The gate no longer protects against this packaging mistake."
        )
    }
}

fun expectModelDocumentsGateOutcome(
    archive: File,
    kind: String,
    documents: Map<String, File>,
    label: String,
    shouldPass: Boolean,
) {
    val outcome = runCatching { verifyModelDocumentsInArchive(archive, kind, documents) }
    if (shouldPass && outcome.isFailure) {
        throw GradleException(
            "verifyPackagingDecision: '$label' must pass the model-document gate, but it was " +
                "rejected: ${outcome.exceptionOrNull()?.message ?: "no message"}"
        )
    }
    if (!shouldPass && outcome.isSuccess) {
        throw GradleException(
            "verifyPackagingDecision: '$label' must be REJECTED by the model-document gate, but " +
                "it passed. The license/NOTICE delivery is no longer protected."
        )
    }
}

/**
 * Body of the `verifyPackagingDecision` gate: drives the real
 * [packagingDecision] and the real [verifyModelInArchive] over a fixed table.
 *
 * Everything here is synthetic and microscopic (a few 4 KB zips in the build
 * directory), so the gate runs in every CI job without downloading the 560 MB
 * model or building a single native library.
 */
fun runPackagingDecisionGate(workDir: File) {
    workDir.mkdirs()

    // ---- 1. Which artifact is this invocation producing? -------------------
    val invocationCases = listOf(
        Triple(listOf("assembleRelease"), "apk", "APK-only release build"),
        Triple(listOf(":app:assembleRelease"), "apk", "APK-only release build with a project prefix"),
        Triple(listOf("bundleRelease"), "bundle", "app-bundle-only release build"),
        Triple(listOf(":app:bundleRelease"), "bundle", "app-bundle-only build with a project prefix"),
        Triple(listOf("installReleaseBundle"), "bundle", "bundle install task"),
        Triple(listOf("publishReleaseBundle"), "bundle", "bundle publish task"),
        Triple(listOf("assembleRelease", "bundleRelease"), "ambiguous", "APK and bundle at once"),
        Triple(listOf("assembleDebug", "bundleRelease"), "ambiguous", "debug APK and release bundle at once"),
        Triple(listOf("assembleDebug"), "apk", "debug-only build"),
        Triple(listOf("installDebug"), "apk", "debug install"),
        Triple(listOf("assembleDebugAndroidTest"), "apk", "debug androidTest APK build"),
        Triple(listOf("assemble"), "apk", "bare assemble aggregator"),
        Triple(listOf("build"), "apk", "bare build aggregator"),
        Triple(listOf("clean", "assembleRelease"), "apk", "clean plus a release build"),
        Triple(listOf("testDebugUnitTest", "lintDebug"), "neither", "verification-only run"),
        Triple(listOf("checkModels"), "neither", "bundled-model hash check alone"),
        Triple(emptyList(), "neither", "no task names (IDE sync / tooling)"),
    )
    for ((taskNames, expectedMode, label) in invocationCases) {
        val (apks, bundles, mode) = packagingDecision(taskNames)
        if (mode != expectedMode) {
            throw GradleException(
                "verifyPackagingDecision: '$label' ${taskNames} was classified as '$mode' " +
                    "but must be '$expectedMode' (apk=$apks, bundle=$bundles). This is the rule " +
                    "that stops a model-less release APK from being packaged silently."
            )
        }
    }
    println("  verifyPackagingDecision: ${invocationCases.size} invocation cases classified correctly")

    // ---- 2. Does the model verifier accept and reject the right archives? ---
    val sourceDir = File(workDir, "source").apply { mkdirs() }
    val modelName = "synthetic-model.gguf"
    val secondModelName = "synthetic-second-model.gguf"
    val modelBytes = ByteArray(4096) { index -> (index % 251).toByte() }
    val secondModelBytes = ByteArray(512) { index -> (index % 97).toByte() }
    File(sourceDir, modelName).writeBytes(modelBytes)
    File(sourceDir, secondModelName).writeBytes(secondModelBytes)

    val oneModel = mapOf(modelName to modelBytes.size.toLong())
    val bothModels = mapOf(
        modelName to modelBytes.size.toLong(),
        secondModelName to secondModelBytes.size.toLong(),
    )
    val baseModulePath = "assets/builtin-model/$modelName"
    val assetPackPath = "model_assets/assets/builtin-model/$modelName"

    // APK-shaped archive: the model at the APK's exact packaging path.
    val apkArchive = File(workDir, "apk-ok.zip")
    writeProbeArchive(apkArchive, listOf(baseModulePath to modelBytes))
    expectModelGateOutcome(
        apkArchive, oneModel, "APK", false,
        "APK with the model at assets/builtin-model", true,
    )

    // AAB-shaped archive: the model only in the :model_assets pack.
    val aabArchive = File(workDir, "aab-ok.zip")
    writeProbeArchive(aabArchive, listOf(assetPackPath to modelBytes))
    expectModelGateOutcome(
        aabArchive, oneModel, "AAB", false,
        "AAB with the model only in the :model_assets pack", true,
    )

    // Delivered twice (base module plus asset pack): the user downloads ~560 MB twice.
    val duplicated = File(workDir, "aab-duplicated.zip")
    writeProbeArchive(
        duplicated,
        listOf(assetPackPath to modelBytes, "base/assets/builtin-model/$modelName" to modelBytes),
    )
    expectModelGateOutcome(
        duplicated, oneModel, "AAB", false,
        "AAB with the model in both the base module and the asset pack", false,
    )

    // Present, but somewhere the runtime never looks it up.
    val misplaced = File(workDir, "wrong-directory.zip")
    writeProbeArchive(misplaced, listOf("assets/model/$modelName" to modelBytes))
    expectModelGateOutcome(
        misplaced, oneModel, "APK", false,
        "archive with the model outside assets/builtin-model", false,
    )

    // Right place, wrong bytes (a truncated or stale copy).
    val truncated = File(workDir, "truncated.zip")
    writeProbeArchive(truncated, listOf(baseModulePath to modelBytes.copyOf(64)))
    expectModelGateOutcome(
        truncated, oneModel, "APK", false,
        "archive whose packaged model is truncated", false,
    )

    // No model at all — and the documented escape hatch must honour it only when set.
    val missing = File(workDir, "no-model.zip")
    writeProbeArchive(missing, listOf("assets/unrelated.txt" to ByteArray(8)))
    expectModelGateOutcome(
        missing, oneModel, "APK", false,
        "archive with no model at all", false,
    )
    expectModelGateOutcome(
        missing, oneModel, "APK", true,
        "model-less archive with -Pauratranscribe.allowModelLessReleaseApk=true", true,
    )

    // Every declared model must be present, not just the first one in the map.
    val multiOk = File(workDir, "multi-ok.zip")
    writeProbeArchive(
        multiOk,
        listOf(
            baseModulePath to modelBytes,
            "assets/builtin-model/$secondModelName" to secondModelBytes,
        ),
    )
    expectModelGateOutcome(
        multiOk, bothModels, "APK", false,
        "archive with every declared model present", true,
    )

    val multiIncomplete = File(workDir, "multi-incomplete.zip")
    writeProbeArchive(multiIncomplete, listOf(baseModulePath to modelBytes))
    expectModelGateOutcome(
        multiIncomplete, bothModels, "APK", false,
        "archive missing one of the declared models", false,
    )

    // ---- 3. Exact-path strictness (suffix matches are NOT enough) ----------
    // Each of these ends with the expected suffix, or would be accepted by a
    // looser check — they pin the audit fix: only the artifact's exact packaging
    // path is valid, and any other copy of the model is a failure.

    // Nested path that happens to end with the expected suffix.
    val nested = File(workDir, "nested-suffix.zip")
    writeProbeArchive(nested, listOf("prefix/deeper/assets/builtin-model/$modelName" to modelBytes))
    expectModelGateOutcome(
        nested, oneModel, "APK", false,
        "APK with the model at a nested path ending in the expected suffix", false,
    )

    // The asset-pack path is AAB-only delivery; an APK reading it never happens.
    val wrongModuleApk = File(workDir, "apk-wrong-module.zip")
    writeProbeArchive(wrongModuleApk, listOf(assetPackPath to modelBytes))
    expectModelGateOutcome(
        wrongModuleApk, oneModel, "APK", false,
        "APK with the model only at the asset-pack path", false,
    )

    // Conversely, an AAB whose model lives only in the base module: wrong
    // delivery channel (it would ship from the base module, not the pack).
    val baseOnlyAab = File(workDir, "aab-base-only.zip")
    writeProbeArchive(baseOnlyAab, listOf("base/assets/builtin-model/$modelName" to modelBytes))
    expectModelGateOutcome(
        baseOnlyAab, oneModel, "AAB", false,
        "AAB with the model only in the base module", false,
    )

    // Nested inside an extra directory *within* the pack: starts with the right
    // module and ends with the right suffix — still not the exact pack path.
    val nestedPack = File(workDir, "aab-nested-pack.zip")
    writeProbeArchive(
        nestedPack,
        listOf("model_assets/extra/assets/builtin-model/$modelName" to modelBytes),
    )
    expectModelGateOutcome(
        nestedPack, oneModel, "AAB", false,
        "AAB with the pack path nested inside an extra directory", false,
    )

    // A perfect delivery plus a stray second copy that does not even match the
    // suffix: still duplicate delivery.
    val strayDuplicate = File(workDir, "apk-dup-stray.zip")
    writeProbeArchive(
        strayDuplicate,
        listOf(baseModulePath to modelBytes, "stray/$modelName" to modelBytes),
    )
    expectModelGateOutcome(
        strayDuplicate, oneModel, "APK", false,
        "APK with the valid copy plus an unexpected extra copy elsewhere", false,
    )

    // The model-less escape hatch covers archives with NO model; a model parked
    // at a wrong path is a packaging bug and must fail even with the opt-in.
    val misplacedOptIn = File(workDir, "misplaced-opt-in.zip")
    writeProbeArchive(
        misplacedOptIn,
        listOf("prefix/assets/builtin-model/$modelName" to modelBytes),
    )
    expectModelGateOutcome(
        misplacedOptIn, oneModel, "APK", true,
        "misplaced model with -Pauratranscribe.allowModelLessReleaseApk=true", false,
    )

    println("  verifyPackagingDecision: 15 archive cases verified (accept and reject)")

    // ---- 3b. Model license + NOTICE delivery -------------------------------
    val docSourceDir = File(workDir, "doc-source").apply { mkdirs() }
    val licenseBytes = "synthetic model license\n".toByteArray()
    val noticeBytes = "synthetic model notice\n".toByteArray()
    val licenseSource = File(docSourceDir, "MODEL_LICENSE.md").apply { writeBytes(licenseBytes) }
    val noticeSource = File(docSourceDir, "MODEL_NOTICE.md").apply { writeBytes(noticeBytes) }
    val modelDocuments = linkedMapOf(
        "MODEL_LICENSE.md" to licenseSource,
        "MODEL_NOTICE.md" to noticeSource,
    )

    val apkDocs = File(workDir, "apk-docs-ok.zip")
    writeProbeArchive(
        apkDocs,
        listOf(
            "assets/MODEL_LICENSE.md" to licenseBytes,
            "assets/MODEL_NOTICE.md" to noticeBytes,
        ),
    )
    expectModelDocumentsGateOutcome(
        apkDocs, "APK", modelDocuments,
        "APK with the model license and NOTICE at assets/", true,
    )

    val aabDocs = File(workDir, "aab-docs-ok.zip")
    writeProbeArchive(
        aabDocs,
        listOf(
            "model_assets/assets/MODEL_LICENSE.md" to licenseBytes,
            "model_assets/assets/MODEL_NOTICE.md" to noticeBytes,
        ),
    )
    expectModelDocumentsGateOutcome(
        aabDocs, "AAB", modelDocuments,
        "AAB with the model license and NOTICE in the asset pack", true,
    )

    val apkDocsWrongPath = File(workDir, "apk-docs-wrong-path.zip")
    writeProbeArchive(
        apkDocsWrongPath,
        listOf(
            "model_assets/assets/MODEL_LICENSE.md" to licenseBytes,
            "model_assets/assets/MODEL_NOTICE.md" to noticeBytes,
        ),
    )
    expectModelDocumentsGateOutcome(
        apkDocsWrongPath, "APK", modelDocuments,
        "APK with the model documents only at the AAB path", false,
    )

    val apkDocsStale = File(workDir, "apk-docs-stale.zip")
    writeProbeArchive(
        apkDocsStale,
        listOf(
            "assets/MODEL_LICENSE.md" to licenseBytes,
            "assets/MODEL_NOTICE.md" to "stale notice\n".toByteArray(),
        ),
    )
    expectModelDocumentsGateOutcome(
        apkDocsStale, "APK", modelDocuments,
        "APK with a stale model NOTICE", false,
    )

    val apkDocsDuplicate = File(workDir, "apk-docs-duplicate.zip")
    writeProbeArchive(
        apkDocsDuplicate,
        listOf(
            "assets/MODEL_LICENSE.md" to licenseBytes,
            "assets/MODEL_NOTICE.md" to noticeBytes,
            "stray/MODEL_NOTICE.md" to noticeBytes,
        ),
    )
    expectModelDocumentsGateOutcome(
        apkDocsDuplicate, "APK", modelDocuments,
        "APK with a duplicate model NOTICE", false,
    )

    println("  verifyPackagingDecision: 5 model-document cases verified (accept and reject)")

    // ---- 4. Task selection for native compilation (needsNativeBuild) --------
    val nativeBuildCases = listOf(
        Pair(listOf("testDebugUnitTest"), false),
        Pair(listOf("lintDebug"), false),
        Pair(listOf("testDebugUnitTest", "lintDebug"), false),
        Pair(listOf(":app:testDebugUnitTest"), false),
        Pair(listOf("checkModels"), false),
        Pair(listOf("assembleDebug"), true),
        Pair(listOf(":app:assembleRelease"), true),
        Pair(listOf("bundleRelease"), true),
        Pair(listOf("assembleDebug", "testDebugUnitTest"), true),
        Pair(listOf("lintDebug", "packageRelease"), true),
        Pair(listOf("connectedDebugAndroidTest"), true),
        Pair(listOf("installDebug"), true),
        Pair(listOf("build"), true),
        Pair(listOf("assemble"), true),
        Pair(listOf("verifyPackagingDecision"), false),
        Pair(listOf("packageRelease"), true),
        Pair(listOf(":app:assembleDebugAndroidTest"), true),
        Pair(listOf("customTask"), true),
        Pair(emptyList<String>(), true)
    )
    for ((taskNames, expectedNeedsNative) in nativeBuildCases) {
        val actual = needsNativeBuild(taskNames)
        if (actual != expectedNeedsNative) {
            throw GradleException(
                "verifyPackagingDecision: needsNativeBuild($taskNames) was $actual but expected $expectedNeedsNative. " +
                    "Mixed invocations must trigger native compilation if any task produces/runs native artifacts, " +
                    "while pure test/lint runs must skip it."
            )
        }
    }
    println("  verifyPackagingDecision: ${nativeBuildCases.size} native task selection cases verified")
}

/**
 * True when the only thing an invocation does is verify/lint/test the code.
 * Such a run must never download the 560 MB model.
 */
fun isVerificationOnlyRun(taskNames: List<String>): Boolean =
    taskNames.isNotEmpty() && taskNames.map { it.substringAfterLast(':') }.all { name ->
        name.contains("lint", ignoreCase = true) ||
            name.contains("test", ignoreCase = true) ||
            name.contains("checkModels", ignoreCase = true)
    }

/**
 * True when the invocation genuinely needs the bundled GGUF on disk.
 *
 * The model is only used by the *release* variant: `assembleRelease`,
 * `bundleRelease`, `installRelease`, `publishReleaseBundle` and so on. The debug
 * variant deliberately ships without it (the app downloads one at first run), so
 * `bundleDebug` must not fetch it - that was the bug this predicate replaced
 * (`contains("bundle")` matched `bundleDebug`).
 *
 * Variant-agnostic umbrella tasks (`build`, `assemble`, `bundle`) do include the
 * release variant, so they still get the download; excluding them would let them
 * fail later at `verifyReleaseApkModel` instead of fetching what they need.
 */
fun needsBundledModel(taskNames: List<String>): Boolean {
    val umbrella = setOf("build", "assemble", "bundle", "package", "publish")
    return taskNames.any { raw ->
        val name = raw.substringAfterLast(':')
        name in umbrella || name.contains("Release")
    }
}

/** The single decision the `preBuild` wiring uses. */
fun shouldWireModelDownload(taskNames: List<String>): Boolean =
    needsBundledModel(taskNames) && !isVerificationOnlyRun(taskNames)

/**
 * Determines whether the Gradle invocation requires building the native Rust library.
 *
 * Test-only, lint-only, and model-check invocations skip heavy native compilation to conserve CPU.
 * However, mixed invocations (e.g. `assembleDebug testDebugUnitTest`) MUST compile native code because
 * an APK/AAB is being produced.
 *
 * If no task names are given (e.g. IDE sync/tooling) or any build/assembly/install/packaging/device-test task
 * is requested, returns true.
 */
fun needsNativeBuild(taskNames: List<String>): Boolean {
    if (taskNames.isEmpty()) return true
    val bare = taskNames.map { it.substringAfterLast(':') }
    val isVerificationOnly = bare.all { name ->
        name.contains("lint", ignoreCase = true) ||
            name.contains("test", ignoreCase = true) ||
            name.contains("check", ignoreCase = true) ||
            name.contains("verify", ignoreCase = true)
    }
    val requestsBuildArtifact = bare.any { name ->
        name.startsWith("assemble") ||
            name.startsWith("bundle") ||
            name.startsWith("install") ||
            name.startsWith("package") ||
            name.contains("AndroidTest", ignoreCase = true) ||
            name == "build"
    }
    return requestsBuildArtifact || !isVerificationOnly
}
