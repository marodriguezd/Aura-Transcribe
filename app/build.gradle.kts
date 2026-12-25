import com.github.jk1.license.render.*
import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.screenshot)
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

// Opt-in switch for compiling ggml's Vulkan backend into the local
// LLM library: -PauraLlmVulkan=true. Read once here; the defaultConfig
// BuildConfig field and the cargoNdkBuildLlm task both consume this
// one value so the UI can never claim a backend the binary lacks.
val auraLlmVulkanEnabled =
    project.findProperty("auraLlmVulkan")?.toString()?.toBooleanStrictOrNull() ?: false

android {
    namespace = "com.marodriguezd.auratranscribe"
    // Compose Preview Screenshot Testing (piece R1, route A): opt this
    // module into the official plugin's screenshotTest source set. The
    // matching gradle.properties switch sits next to the other
    // android.* flags; the tool's documented setup requires both.
    experimentalProperties["android.experimental.enableScreenshotTest"] = true
    // Android 17 (API 37). The app identity is `com.marodriguezd.auratranscribe`
    // (Miguel's standard pattern across his apps): the Java namespace here, the
    // `applicationId` below and the JNI symbol contract
    // (Java_com_marodriguezd_auratranscribe_* and every #[no_mangle] entry point
    // in src/*.rs) all hang on this one name — never change one without the
    // others. It replaced the inherited fork names (`dev.notune.transcribe` /
    // `com.auratranscribe.app`) in the 2026-12-10 identity rename.
    // Compose 1.13 requires compiling against a minor API level of 37.1 or
    // later (AAR metadata gate); 37.2 is the current stable minor level.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    // Single source of truth for the NDK (P0.4): this exact version is what
    // CI installs (`.github/workflows/*.yml` -> sdkmanager ndk;28.2.13676358)
    // and what README/AGENTS document. Keep all three in sync.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.marodriguezd.auratranscribe"
        // Whether this build compiles ggml's Vulkan backend into the
        // local LLM library (aura-llm's `vulkan` Cargo feature). Driven
        // by the -PauraLlmVulkan Gradle property so the shipped default
        // stays CPU-only until the device measurement earns the GPU
        // backend a place in the release; the Models screen reads this
        // field to offer the backend selector only when the backend is
        // actually in the binary. See crates/aura-llm/Cargo.toml.
        buildConfigField("boolean", "AURA_LLM_VULKAN", auraLlmVulkanEnabled.toString())
        minSdk = 26
        targetSdk = 37
        // JUnit4 instrumentation tests (currently the AndroidKeyStore seam of
        // the credential store). They compile in CI (via :app:assembleDebugAndroidTest)
        // but never run there — no arm64 device/emulator exists (AGENTS.md §5.4);
        // `connectedDebugAndroidTest` runs them on a connected device. Without this runner
        // the platform default would silently skip AndroidJUnit4 classes.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // versionCode 76 = v1.3.10 (2026-12-20): the
        // Nano migration. The default speech model is
        // the Cohere Transcribe 2 Nano on a second
        // native runtime, CrispASR 0.8.61 compiled from
        // its pinned source (the official prebuilt
        // libraries fail the 16 KB alignment gate),
        // dispatched per model inside Engine at load;
        // transcribe.cpp stays for the rest of the
        // catalogue, Parakeet included as a
        // downloadable alternative. The measured basis
        // (A059, the maintainer's voice): ES WER 5.90%
        // against Parakeet's 6.94%, about twice the
        // speed, clean silence. The correction pipeline
        // is Handy's, ported literally: the
        // deterministic proximity stage (n-grams,
        // Levenshtein + Soundex at a 30% discount,
        // threshold 0.18) runs pre-LLM in the single
        // position and is the only stage that replaces
        // words; the deterministic cleanup gains
        // Handy's two filler tiers and its stutter
        // collapse. The history keeps the original
        // wording beside the final text, marks the
        // pairs the proximity stage placed, and records
        // a dictation that failed (the bubble wires its
        // terminal engine error) instead of letting it
        // vanish. The bubble offers a five-second copy
        // of the delivered text after each delivery.
        // The pack table is rebuilt on the M10 audit:
        // Super Lite (Canary alone, its card stating
        // the missing Italian/Chinese), Basic (Nano
        // alone), Standard (Nano + Qwen3-0.6B),
        // IME/Subtitles (Nemotron + Qwen3-0.6B),
        // Maximum (Whisper Turbo + Qwen3-0.6B); an
        // install whose active model is a Parakeet
        // resolves to the Nano when the Nano is
        // already downloaded, history, dictionary and
        // settings untouched and old files kept. The
        // dictionary's term chips turn tonal, discarding
        // a learned suggestion asks first, and the
        // bottom bar's block sits ~3 dp from the glass
        // edge like Mountain's. Handy's MIT attribution
        // ships in the third-party notices. Updates
        // 1.3.9 in place: same identity, same key.
        // versionCode 75 = v1.3.9 (2026-12-19): the
        // refinement release — two points from Miguel's
        // verdict on the installed 1.3.8. Grouped blocks
        // gain the divider hairline: the fine line that
        // separated Settings' Appearance rows was an
        // ad-hoc HorizontalDivider in SettingsScreen, now
        // factored into the kit as AuraBlockDivider
        // (outlineVariant, 1 dp, the group card's padding
        // supplying the inset) and seated wherever a
        // block gathers several rows — Settings' General
        // group between its six switch rows, Home's setup
        // card between its three rows, the Style context
        // card between its manual and automatic zones,
        // the Dictionary candidate rows, and the Models
        // language card between its picker and its
        // switch, the direct analogue of Tema/Idioma;
        // Settings consumes the factored component at
        // its four original seats with zero visual
        // change. And the filled buttons return to
        // Mountain's button register: RF-2's measurement
        // showed the deep container green (#295017 /
        // #C0F0A5) that VC-1 borrowed in 1.3.8 is
        // Mountain's selection register — its bar block,
        // selected chips and selected option card —
        // while every Mountain action button wears
        // bright green with dark text; Miguel decided
        // option A, so AuraButton and the bubble card's
        // Insert wear primary / onPrimary again (flat
        // #A5D48B, #123802 text), inherited by the
        // button's twenty-one seats untouched, and the
        // bar block and the chips' selected state keep
        // the container, which is selection's. Updates
        // 1.3.8 in place: same identity, same key.
        // versionCode 74 = v1.3.8 (2026-12-19): the visual
        // correction pass — Mountain's measure, applied.
        // Miguel's verdict on his own 1.3.6 captures was
        // that the app wore Mountain's palette without its
        // measure, and the pass takes his five points. The
        // bar's selected block fills its segment at
        // Mountain's measured proportion: the SIM-3 cap at
        // Mountain's absolute 72 dp is superseded by his
        // 15:00 specification — Mountain's block is its
        // destination pitch minus some 7 dp (91.0% fill),
        // and Aura's block now takes its slot the same way
        // (pitch minus the shell's 8 dp of padding, ≈91%
        // on the A059). Filled buttons wear the dark
        // container register (#295017 / #C0F0A5) instead of
        // solid primary: measured on Mountain's captures,
        // bright green is an accent (switch tracks, ring
        // arcs, tints) or one gradient hero, and committed
        // actions and selections wear the container — and
        // the honest finding of that piece is that the
        // style card Miguel flagged already sampled exactly
        // #295017 (24,356 pixels, modal), so the offenders
        // were the buttons: AuraButton at some twenty
        // full-width seats, plus the bubble card's one raw
        // Insert. Clickables wear the house squircle, not
        // capsules: the kit's buttons and chip, the Style
        // context selector as a squircle slab with a
        // squircle block inside, the term chip's outline,
        // Models' Import and the bubble card's buttons,
        // with the Dictionary search field aligned to
        // Home's 16 dp field; the survivors are the §11.1
        // bubble pill and its action circles, the
        // round-by-nature record discs, status dots and
        // medallions, M3 switches and radios, progress
        // rings and container-less icon buttons — each
        // justified in the piece's inventory. Syne steps
        // back to exactly four registers (the screens' main
        // titles, the Home state word, the stats numeral,
        // dialog headlines and the subtitles title);
        // section headers take Mountain's measured
        // register — labelSmall, bold, uppercase,
        // letterspaced, primary-tinted — in-card headers
        // take titleSmall and card titles titleMedium. The
        // Home hero is rebuilt as Mountain's ring: 232 dp,
        // the measured gradient on its 10 dp band, the dark
        // radial interior (#2A2F2F to #1E1F27) and the
        // waveform mark at 104 dp in the light register —
        // presence without the sticker disc — and
        // Dictionary's text walls breathe on the new shared
        // AuraSpacing scale (4/8/12/16/24/32/48), its two
        // family sections opening at the 32 dp chapter
        // break. The orchestra's merges reconciled shape
        // and colour landing on the same button and two
        // import collisions, keeping both halves each time.
        // Updates 1.3.7 in place: same identity, same key.
        // versionCode 73 = v1.3.7 (2026-12-19): the stats
        // counter auto-fits on one line. The grouped device
        // pass found StatsRow's counter unprotected: the
        // whole count string as one Text at displaySmall
        // Syne ExtraBold, with no line limit, no auto-size
        // and no width sharing — with "0 palabras" it
        // already nearly touched the detail column on the
        // A059, and a real count (444 words and beyond,
        // thousands separator and all) would have wrapped
        // to a second line or squeezed that column. The
        // counter now sits in the row's weighted slot
        // (fill = false), so the detail column is measured
        // first at its own width and the slot is what the
        // row truly leaves it; the text is measured once
        // at its base size with a TextMeasurer, and the
        // pure HomeStatsFit.fontSizeSp decision returns
        // the base size while it fits, the base scaled by
        // the width ratio when it does not, and never
        // below the 18 sp floor — half the 36 sp base,
        // above the column's bodyLarge so the counter
        // stays the row's dominant voice, and binding
        // only past any reachable history (the 500-entry,
        // five-minute-capped ceiling of some 375,000 words
        // still fits above it). The line is single by
        // construction (maxLines 1, no soft wrap); counts
        // that fit render exactly as before. Register,
        // strings and the Insights click are untouched.
        // Updates 1.3.6 in place: same identity, same key.
        // versionCode 72 = v1.3.6 (2026-12-19): the safety
        // release — deleting from the history asks first. The
        // entry trash and the clear-history action deleted on
        // the tap, no confirmation and no undo, and the 1.3.4
        // device pass lost the phone's test history to exactly
        // that. Both affordances now only raise a confirmation
        // state in HomeScreen (pendingDelete /
        // clearConfirmationShown, plain remember, so a rotation
        // closes the dialog undeleted — the fail-safe way), and
        // the delete callbacks live solely behind the confirm
        // action of one shared HistoryDeleteConfirmationDialog:
        // the house's frosted dialog in the Models delete's
        // shape, a Compose AlertDialog handing its window to
        // the kit's DIALOG frost through FrostedDialogWindow,
        // the destructive verb as its confirm action and Cancel
        // as the way out. Cancelling, the scrim and Back delete
        // nothing; after a confirm the delete path is the old
        // one, unchanged. Four new strings (the delete and
        // clear titles and bodies, naming the loss and its
        // irreversibility) in all six locales, and a structural
        // pin in the Home contract holds the wiring. Updates
        // 1.3.5 in place: same identity, same key.
        // versionCode 71 = v1.3.5 (2026-12-19): the similarity pass —
        // Aura learns Mountain's dialect by measurement, not by
        // copying. In-flow surfaces split from the glass by seat:
        // the kit gains a flat register (the tint token at full
        // opacity, no hairline, no sheen) and every in-flow card,
        // group and the Home status line with its model chip
        // paints it, the two in-flow searches becoming flat filled
        // fields; glass stays where surfaces float — the bar, the
        // dialogs, the window surfaces — and Dictionary's term
        // chips stay glass too, their register being the
        // maintainer's parked D1 decision, pinned both ways
        // rather than drifted. Headlines are set in Syne 2.200
        // (Bold and ExtraBold, the two weights with a consumer;
        // OFL 1.1, inventoried) across the display, headline and
        // title-large registers and the house T3 headline and
        // state word, with Home's word-count numeral at ExtraBold
        // — Mountain's own map of its display voice; body, labels,
        // the caption ribbon and the IME keys keep the platform
        // family. The floating bar takes Mountain's measured
        // corner and light: a circular arc (R ≈ 24.4 dp by
        // least-squares fit) instead of the fuller squircle, no
        // sheen and an edge at the measured whisper (the shipped
        // recipe's edge line measured ≈ +30 of luminance over the
        // body where Mountain's is +4 — the grey, boxed read), and
        // the selected block capped at the measured 72 dp against
        // the shipped 85, so glass shows at both sides. And the
        // canvas runs edge to edge: the Compose background already
        // measured Mountain's #11131A, and the neutral cast was a
        // #131313 band the classic toolbar painted from the
        // wallpaper palette through DynamicColors; a single
        // aura_canvas register (#11131A at night, the light
        // scheme's background by the standing L2 derivation) now
        // paints the toolbar, the app bars, the canvas roots and
        // the window background directly. Updates 1.3.4 in place:
        // same identity, same key.
        // versionCode 70 = v1.3.4 (2026-12-19): the material pass —
        // the glass stops imitating and starts frosting. A polish
        // audit measured Mountain's rendered device captures
        // against every surface and found the tint-only glass
        // wanting; the kit now carries a real backdrop mode on
        // Haze 2.2.0 (Apache-2.0, adopted under the maintainer's
        // library policy after a clean OSV vulnerability check),
        // and the bottom bar floats over the content so what
        // scrolls beneath it blurs through the glass, while
        // dialogs frost the screen behind them through their own
        // windows; surfaces the mode does not reach keep the
        // pre-pass tint chain verbatim as the fallback. The Home
        // hero and the IME's record button trade their flat bright
        // fills for Mountain's measured primary gradient (#A3D58F
        // → #95D69D → #88D8AC, dark #123802 content) — the old
        // scheme pair measured iso-luminant (≈190 at both ends),
        // which is why the disc read as candy — with the depth
        // moved inside (top sheen, dark edge, foot shadow) and
        // the invisible halo gone; the active Style profile's
        // protagonism is the house container fill (#295017) now,
        // not a ring. Updates 1.3.3 in place: same identity,
        // same key.
        // versionCode 69 = v1.3.3 (2026-12-19): the polish pass from
        // real use of 1.3.2. The keyboard's dictation panel gains
        // real frosted glass — blur-behind is feasible on the IME's
        // own window after all (the service owns its SoftInputWindow
        // attributes; nothing strips the flags), gated exactly like
        // the overlays with the tint as the invisible fallback. The
        // waveform dances again: its feed was sound, but at the
        // panel's width the silent bar height parked every bar at
        // ~27 of 33 dp and crushed the range to ~6 dp; the envelope
        // cap restores ~21 dp. The panel's X and check retire — the
        // check was the record tap's own stop-and-process callback,
        // parity-checked before the funnel moved — so the record
        // button rules alone (vivid green at rest, red recording)
        // and Cancel sits at the status row's leading edge. The
        // bottom bar is re-measured against Mountain: the selected
        // destination is now its dark-green block (#295017, icon
        // over label, centred) in a 64 dp bar tinted to the same
        // frosted register. Updates 1.3.2 in place: same identity,
        // same key.
        // versionCode 68 = v1.3.2 (2026-12-18): the visual phase —
        // every surface now wears one tinted-glass Verdigrís material
        // from a single glass kit (app and IME by tinted translucency,
        // the two overlay windows with real blur-behind where the
        // device offers it). Home is record-first with the amber
        // attention card and names the active model; Dictionary reads
        // as two families, Style profiles are cards with the editor's
        // budget meter running the write path's own token count,
        // Settings groups and Notes are glass cards, model packs
        // carry a ring whose arc is progress while the size stays a
        // number, the bubble is one glass material in two sizes with
        // its touch contract intact, the keyboard grows a dictation
        // panel where only the signal moves, and the caption ribbon
        // is glass with the in-flight word in mint. Updates 1.3.1 in
        // place: same identity, same key.
        // versionCode 67 = v1.3.1 (2026-12-18): hotfix for the two
        // defects the 1.3.0 device pass caught — showing the voice
        // keyboard could crash the app (the Compose owners now
        // install on the IME window anchor the composition actually
        // consults), and the floating bubble ignored every tap (its
        // Material3 Surface swallowed touches before they reached
        // the service's touch listener; replaced with a
        // paint-identical surface without the touch blocker).
        // Updates 1.3.0 in place: same identity, same key.
        // versionCode 66 = v1.3.0 (2026-12-18): the whole app is
        // rebuilt native — every screen, the voice keyboard itself,
        // the floating bubble and live subtitles are now Kotlin and
        // Jetpack Compose wearing the Verdigrís house theme, no Java
        // remains, and the Rust engine moves to edition 2024. The
        // Standard pack offers a single-engine choice (Nemotron,
        // Parakeet or both), the history comparison is labelled
        // "Before refinement", the local model's idle-unload window
        // is configurable, a guardrail keeps local refinement from
        // reordering sentences, custom prompt bodies are bounded to
        // the local context, and the app wears a new icon. Updates
        // 1.2.0 in place: same identity, same key.
        // versionCode 65 = v1.2.0 (2026-12-15): the Standard pack
        // becomes a dual-recognizer pack (Nemotron on the keyboard,
        // Parakeet on the bubble, Qwen3 0.6B cleaning up), the Light
        // pack's Canary download works again (its pinned file name had
        // the wrong case for Hugging Face), the bubble no longer
        // vanishes after a paste, live-subtitle translation returns
        // (ML Kit, on-device), history shows the raw transcript, the
        // dictionary gains a terms list, and dictated number phrases
        // become digits deterministically. Updates 1.1.2 in place:
        // same identity, same key.
        // versionCode 64 = v1.1.2 (2026-12-13): the floating bubble
        // without accessibility now follows the keyboard on devices
        // whose platform never dispatches IME insets to the overlay
        // window (device-verified on the Nothing Phone 3a): a 400 ms
        // WindowManager metrics poll feeds the same visibility path,
        // and the metrics height counts only while the IME inset is
        // visible. Updates 1.1.1 in place: same identity, same key.
        // versionCode 63 = v1.1.1 (2026-12-12): the GPL-3.0 relicense
        // reaches a published build (ML Kit Translate removed; subtitle
        // translation reports unavailable until the free Bergamot engine
        // lands), the UI language set closes to the six reviewed locales
        // (Portuguese and Russian removed), and the F-Droid preparation
        // (audit, draft recipe, fastlane metadata, store icon) lands in
        // the repo. Updates 1.1.0 in place: same identity, same key.
        // NOTE (2026-12-13): the maintainer has since reversed the ML Kit
        // removal — F-Droid is dropped as a distribution channel and the
        // proprietary ML Kit Translate SDK is deliberately back in the
        // build for live-subtitle translation (the Bergamot plan is
        // superseded); the application's own code remains GPL-3.0-only
        // and ML Kit's provider terms are inventoried in
        // THIRD_PARTY_NOTICES.md §4. The 1.1.1 build described above
        // still shipped without it; the engine returns with the 1.2
        // round.
        // versionCode 62 = v1.1.0 (2026-12-11): first public release since
        // 1.0.4 — audit hardening, the ten Wispr-parity blocks (snippets,
        // dictionary v2, full history, deterministic cleanup on by default,
        // automatic style context, notes + backup, insights, SRT export,
        // optional cloud ASR BYOK for files, native provider presets) and
        // the full identity rename to com.marodriguezd.auratranscribe,
        // which installs as a new app rather than updating the old one.
        // versionCode 61 = v1.0.10 (2026-12-09): Wispr-Flow-style redesign
        // complete — Home with dictation stats and Today history, searchable
        // Dictionary with per-context Style, floating bubble with compact
        // pill and expanded card modes — plus the transcribe-cpp 0.6.0
        // engine and the first-run model chooser in cards, validated on A059.
        // versionCode 60 = v1.0.9 (2026-12-09): Wispr-Flow-style craft pass
        // across the floating bubble (organic 9-bar waveform, capsule chips,
        // dedicated floating card surface, motion) and the main/secondary
        // screens, plus StrictMode-clean marker I/O.
        // versionCode 59 = v1.0.8 (2026-12-09): Wispr-style collapsed dictation
        // pill capsule ([X] · waveform · [✓] on inverse surface), Formal/Casual/
        // Very casual post-processing presets, model-free APK/AAB delivery, and
        // the 1.0.8 code-size programme (-25.5% production lines, unchanged
        // runtime behaviour).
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
        // versionCode 77 = v1.3.11 (2026-12-23): the
        // CrispASR dispatch fix. In 1.3.10 the Nano
        // could never load: the runtime probe returns
        // the backend name (cohere_v2) while the
        // allowlist held the GGUF architecture string
        // (cohere-transcribe-v2), so every Cohere
        // model fell through to transcribe-cpp and
        // failed there. The allowlist now holds the
        // backend name, and the route tests pin the
        // detector's real outputs. Also in this
        // version: the content-first redesign of
        // Home, Dictionary, Style and Settings, the
        // About & licenses screen, and the Material 3
        // Expressive finesse pass (expressive theme
        // and motion, the button press morph, the
        // native segmented control in Style, wavy
        // progress in Models, the 12 dp chip squircle
        // and the card corner).
        // versionCode 78 = v1.3.12 (2026-12-24): the
        // robust release. The local LLM's C++ boundary
        // is guarded: a foreign exception inside
        // llama.cpp/ggml now returns as an error
        // instead of aborting the process (the Vulkan
        // diagnostic crash of the measurement bench
        // was a std::out_of_range escaping into Rust).
        // The vendored llama.cpp base is current, the
        // six surfaces follow the approved glass-over-
        // aurora visual reference, and the packs carry
        // the quantizations measured on-device that
        // day: the Nano in q4_k and the Canary in
        // Q4_K_M, in a ladder of three packs.
        versionCode = 78
        versionName = "1.3.12"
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
                val taskTargetsRelease = producesReleaseArtifact(gradle.startParameter.taskNames)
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
        // Jetpack Compose (1.3.0 pass 0): the compiler plugin is applied
        // above and the BOM is on the classpath; no Compose sources exist
        // yet — the build is ready for the first migrated screen.
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Source sets — the Rust-built .so files land in jniLibs via cargo-ndk.
    // No build variant bundles a speech model: models are downloaded in-app
    // from the pinned catalogue (see AGENTS.md §5).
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

// Kotlin (1.3.0 pass 0): AGP 9's built-in Kotlin is live before any .kt
// source exists, so the migration's first Kotlin file needs no build
// change; the KGP version (2.5.0) is pinned on the root buildscript
// classpath, since applying the kotlin-android plugin is forbidden by
// AGP 9. The toolchain and target match the Java side (17, see
// compileOptions above).
kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// The tasks this invocation runs, read once at configuration time: the
// release-signing guard below consults it.
val requestedTaskNames = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }

dependencies {
    // AndroidX baseline (explicit so the adaptive-window and edge-to-edge APIs
    // used by the UI are not pulled in only transitively through Material).
    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)

    // Material Components (Material 3 / Material You). Pulls in AppCompat.
    implementation(libs.material)

    // Jetpack Compose (1.3.0 pass 0): versions come from the BOM platform;
    // tooling is debug-only, its preview annotations ship with the app so
    // the first migrated screens can use @Preview from day one.
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // The floating bubble's Compose host (P4) drives a Lifecycle,
    // ViewModelStore and SavedStateRegistry by hand inside the overlay
    // window, and the pill animates through animation-core: all four are
    // used directly, so they are declared explicitly instead of arriving
    // transitively through activity-compose / Material3.
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.savedstate)
    implementation(libs.androidx.compose.animation.core)

    // Haze: the backdrop capture/blur engine of the glass kit's
    // backdrop mode (polish pass P1). Consumed only through the kit —
    // ui/theme/GlassBackdrop.kt provides the source, and
    // ui/components/AuraGlassSurface.kt paints the effect; no screen
    // calls the library directly. Apache-2.0; adoption and the
    // vulnerability check are recorded in THIRD_PARTY_NOTICES.md §4.
    implementation(libs.haze)
    implementation(libs.haze.blur)

    // AI post-processing layer (fork addition): HTTP client for the
    // OpenAI-compatible /chat/completions endpoint.
    implementation(libs.okhttp)

    // Live-subtitle translation (fork addition): on-device text translation
    // (ML Kit). Language packs are downloaded through Google Play Services on
    // first use; the actual translation runs fully on-device and works offline
    // afterwards. On devices without Play Services the translator falls back
    // to showing the original subtitle text (see OnDeviceSubtitleTranslator).
    // Proprietary Google SDK, deliberately reintroduced by the maintainer's
    // decision of 2026-12-13 (see the versionCode 63 note below and
    // THIRD_PARTY_NOTICES.md §4); the app's own code stays GPL-3.0-only.
    implementation(libs.mlkit.translate)

    // One-time compatibility migration for API keys saved by v0.1.19–v0.1.21
    // in EncryptedSharedPreferences. New writes go through the encrypted
    // SecureCredentialStore (AES-256-GCM + AndroidKeyStore); this dependency is
    // retained ONLY so upgrades can read the old format during the one-time
    // migration instead of silently turning post-processing into
    // unauthenticated 401 requests.
    implementation(libs.androidx.security.crypto)

    // On-device LLM, second engine (piece M2): the LiteRT-LM Kotlin
    // runtime for .litertlm models, driven by LiteRtLlmBridge behind
    // the LocalLlmRunner seam. The llama.cpp engine (libaura_llm.so)
    // keeps serving GGUF models; the two coexist until M4 retires
    // the old path. Apache-2.0; the adoption and vulnerability check
    // are recorded in THIRD_PARTY_NOTICES.md §4.
    implementation(libs.litertlm.android)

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

    // Screenshot tests (piece R1, route A): the official Compose Preview
    // Screenshot Testing harness — @PreviewTest previews under
    // src/screenshotTest render to reference PNGs on the host, and
    // validateDebugScreenshotTest fails on drift against a committed
    // reference. Test-only; never packaged. Apache-2.0 (AOSP); the
    // adoption and vulnerability check are recorded in
    // THIRD_PARTY_NOTICES.md §4.
    screenshotTestImplementation(libs.screenshot.validation.api)
    screenshotTestImplementation(libs.androidx.compose.ui.tooling)

    // Material/AppCompat transitively pull the legacy kotlin-stdlib-jdk7/jdk8:1.6.21
    // (via kotlinx-coroutines-android), whose classes were folded into
    // kotlin-stdlib in Kotlin 1.8 — causing duplicate-class build failures.
    // Align them with the resolved kotlin-stdlib (2.5.0), where they are empty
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
    inputs.property("auraLlmVulkan", auraLlmVulkanEnabled)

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

    if (auraLlmVulkanEnabled) {
        // The vendored sys crate's build.rs cross-compiles ggml's
        // Vulkan backend for Android only with these inputs present
        // (Vulkan-Hpp headers, SPIRV-Headers and a glslc to compile
        // the shaders); they come from the build environment, the
        // same places CI provisions them from.
        listOf("VULKAN_INCLUDE_DIR", "SPIRV_HEADERS_DIR", "VULKAN_GLSLC").forEach { name ->
            System.getenv(name)?.let { environment(name, it) }
            (project.findProperty(name.lowercase())?.toString())?.let { environment(name, it) }
        }
    }

    val llmCargoArgs = mutableListOf(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-o", jniLibsDir.absolutePath,
        "build", "--release", "-p", "aura-llm"
    )
    if (auraLlmVulkanEnabled) {
        llmCargoArgs += listOf("--features", "vulkan")
    }
    commandLine(llmCargoArgs)
}

// CrispASR (M1): the second ASR runtime's libraries, compiled from the
// pinned source by scripts/build_crispasr.sh — the official prebuilt
// libraries are 4 KB-aligned and fail the 16 KB gate below, so they are
// never downloaded as binaries. The Rust crate links -lcrispasr from the
// jniLibs directory this task populates, so cargoNdkBuild depends on it.
val buildCrispASR = tasks.register<Exec>("buildCrispASR") {
    description = "Build CrispASR runtime libraries (pinned v0.8.61 source) for the ASR engine"
    group = "build"

    workingDir = rootProject.projectDir

    val ndkDir = project.findProperty("ndk.dir")?.toString()
        ?: System.getenv("ANDROID_NDK_HOME")
        ?: System.getenv("ANDROID_NDK")
        ?: androidSdkDir().takeIf { it.isNotEmpty() }?.let { "$it/ndk/${android.ndkVersion}" }
        ?: ""
    val jniLibsDir = project.file("src/main/jniLibs")
    val crispLibNames = listOf(
        "libcrispasr.so", "libggml.so", "libggml-base.so", "libggml-cpu.so", "libomp.so"
    )

    inputs.file(rootProject.file("scripts/build_crispasr.sh"))
        .withPropertyName("buildScript")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("crispasrVersion", "0.8.61")
    inputs.property("crispasrCommit", "1c8cfaab997d4bec962faa0079798219f3af62b8")
    inputs.property("ndkVersion", android.ndkVersion)
    crispLibNames.forEach { name ->
        outputs.file(File(jniLibsDir, "arm64-v8a/$name")).withPropertyName("crispLib$name")
    }

    commandLine(
        "bash",
        rootProject.file("scripts/build_crispasr.sh").absolutePath,
        ndkDir,
        layout.buildDirectory.dir("crispasr").get().asFile.absolutePath,
        File(jniLibsDir, "arm64-v8a").absolutePath,
        ndkPrebuiltDir()
    )
}

val cargoNdkBuild = tasks.register<Exec>("cargoNdkBuild") {
    description = "Build Rust native code via cargo-ndk"
    group = "build"
    dependsOn(cargoNdkBuildLlm)
    dependsOn(buildCrispASR)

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
        environment("CRISPASR_LIB_DIR", File(jniLibsDir, "arm64-v8a").absolutePath)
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
// Regression gate for native task selection
// ---------------------------------------------------------------------------
// `needsNativeBuild` decides whether an invocation compiles Rust. Being wrong in
// either direction is silent: a debug build that skips compilation ships an APK
// with no engine, and a lint-only run burns a full Rust build for nothing.
// This gate drives that REAL predicate over a table of task-name sets.
val verifyNativeBuildDecision = tasks.register("verifyNativeBuildDecision") {
    description = "QA gate: exercise which invocations trigger the native Rust build"
    group = "verification"

    doLast {
        runNativeBuildDecisionGate()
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
    listOf(
        "libandroid_transcribe_app.so", "libaura_llm.so", "libc++_shared.so",
        // CrispASR (M1): the second ASR runtime and its ggml/OpenMP
        // dependencies, compiled by buildCrispASR. The engine library
        // links libcrispasr, so an APK/AAB missing any of these fails
        // at load time exactly like a missing engine would.
        "libcrispasr.so", "libggml.so", "libggml-base.so", "libggml-cpu.so", "libomp.so"
    )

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

// Regression gate for the native-alignment logic above. It drives the REAL
// production functions (missingRequiredProjectLibs + nativeAlignmentVerdict)
// against synthetic inputs, so it needs no native build and no SDK - it is a
// hard gate in the cheap validate jobs of both workflows.
val verifyNativeAlignmentGate = tasks.register("verifyNativeAlignmentGate") {
    description =
        "QA gate: exercise the required project-library set and the native-alignment verdict"
    group = "verification"

    doLast {
        runNativeAlignmentGate(layout.buildDirectory.dir("tmp/native-alignment-gate").get().asFile)
    }
}

tasks.named("check") {
    dependsOn(checkNativeAlignment)
    dependsOn(verifyNativeAlignmentGate)
    dependsOn(verifyNativeBuildDecision)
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
    val cppShared = "libc++_shared.so"
    val unrelated = "libtranslate_jni.so"

    val lib: (String) -> File = { name ->
        File(workDir, name).apply {
            parentFile?.mkdirs()
            writeText("synthetic")
        }
    }

    // Every case derives from the required set itself, so this table
    // stays correct the next time the set grows (M1's five CrispASR
    // libraries are what exposed the previous hand-enumerated table).
    val required = REQUIRED_PROJECT_NATIVE_LIBS
    val allRequired = required.map(lib)

    // 1. Empty project dir: fail deterministically, naming ALL required libs.
    expectNativeAlignmentOutcome(
        "empty project dir", emptyList(), emptyList(), emptySet(), false,
        required,
    )

    // 2. Only libc++_shared.so present: every other required library must
    //    be demanded, even though a project lib exists.
    expectNativeAlignmentOutcome(
        "only libc++_shared.so", listOf(lib(cppShared)), emptyList(), emptySet(), false,
        required - cppShared,
    )

    // 3. Only the ASR Engine present: every other required library is demanded.
    expectNativeAlignmentOutcome(
        "only the Rust engine", listOf(lib(engine)), emptyList(), emptySet(), false,
        required - engine,
    )

    // 4. This is the original defect: dependency .so files from the merged
    //    output exist and verify fine, but the project's own libs were never
    //    built. Unrelated libraries must never satisfy the gate.
    val mergedOnly = listOf(lib(unrelated) to "debug/arm64-v8a/$unrelated")
    expectNativeAlignmentOutcome(
        "unrelated dependency libraries only", emptyList(), mergedOnly, emptySet(), false,
        required,
    )

    // 5. All required project libraries present and aligned: pass, and the dependency
    //    libraries from the merged output keep being verified (mlkit-translate
    //    regression coverage).
    expectNativeAlignmentOutcome(
        "all project libraries present", allRequired,
        mergedOnly, emptySet(), true, emptyList(),
        expectedVerified = required + "debug/arm64-v8a/$unrelated",
    )

    // 6. The verifier rejects one project lib: fail naming it (the other libs are
    //    still verified instead of aborting the whole pass).
    expectNativeAlignmentOutcome(
        "misaligned Rust engine", allRequired,
        emptyList(), setOf(engine), false, emptyList(),
        expectedFailureLabels = listOf(engine),
        expectedVerified = required - engine,
    )

    // 7. The verifier rejects a merged dependency lib: fail naming its variant
    //    label, while all project libs were verified.
    val mergedMisaligned = listOf(lib(unrelated) to "release/arm64-v8a/$unrelated")
    expectNativeAlignmentOutcome(
        "misaligned dependency library", allRequired,
        mergedMisaligned, setOf("release/arm64-v8a/$unrelated"), false, emptyList(),
        expectedFailureLabels = listOf("release/arm64-v8a/$unrelated"),
        expectedVerified = required,
    )

    // 8. Every project library is verified, not just the required set.
    expectNativeAlignmentOutcome(
        "extra project library",
        allRequired + lib("libextra.so"),
        emptyList(), emptySet(), true, emptyList(),
        expectedVerified = required + "libextra.so",
    )

    println(
        "  verifyNativeAlignmentGate: 8 required-lib and verdict cases verified " +
            "(accept and reject)"
    )
}

/**
 * Body of the `verifyNativeBuildDecision` gate: drives the real
 * [needsNativeBuild] over a fixed table of task lists.
 *
 * The table pins both failure modes, which cancel each other out in the happy
 * path: a debug build that skipped native compilation (a broken APK) and a
 * lint-only run that compiled Rust for nothing (a wasted CI job). Everything
 * here is synthetic — no native build, no SDK, no model download.
 */
fun runNativeBuildDecisionGate() {
    val nativeBuildCases = listOf(
        Pair(listOf("testDebugUnitTest"), false),
        Pair(listOf("lintDebug"), false),
        Pair(listOf("testDebugUnitTest", "lintDebug"), false),
        Pair(listOf(":app:testDebugUnitTest"), false),
        Pair(listOf("verifyNativeAlignmentGate"), false),
        Pair(listOf("assembleDebug"), true),
        Pair(listOf(":app:assembleRelease"), true),
        Pair(listOf("bundleRelease"), true),
        Pair(listOf("assembleDebug", "testDebugUnitTest"), true),
        Pair(listOf("lintDebug", "packageRelease"), true),
        Pair(listOf("connectedDebugAndroidTest"), true),
        Pair(listOf("installDebug"), true),
        Pair(listOf("build"), true),
        Pair(listOf("assemble"), true),
        Pair(listOf("packageRelease"), true),
        Pair(listOf(":app:assembleDebugAndroidTest"), true),
        Pair(listOf("customTask"), true),
        Pair(emptyList<String>(), true)
    )
    for ((taskNames, expectedNeedsNative) in nativeBuildCases) {
        val actual = needsNativeBuild(taskNames)
        if (actual != expectedNeedsNative) {
            throw GradleException(
                "verifyNativeBuildDecision: needsNativeBuild($taskNames) was $actual but " +
                    "expected $expectedNeedsNative. Mixed invocations must trigger native " +
                    "compilation if any task produces/runs native artifacts, while pure " +
                    "test/lint runs must skip it."
            )
        }
    }
    println(
        "  verifyNativeBuildDecision: ${nativeBuildCases.size} native task selection " +
            "cases verified"
    )
}

/**
 * True when the only thing an invocation does is verify/lint/test the code.
 * Such a run must never require release signing credentials.
 */
fun isVerificationOnlyRun(taskNames: List<String>): Boolean =
    taskNames.isNotEmpty() && taskNames.map { it.substringAfterLast(':') }.all { name ->
        name.contains("lint", ignoreCase = true) ||
            name.contains("test", ignoreCase = true) ||
            name.contains("verify", ignoreCase = true)
    }

/**
 * True when the invocation builds the release variant.
 *
 * Only the release variant can be signed, so only it needs the release
 * signing credentials. Variant-agnostic umbrella tasks (`build`, `assemble`,
 * `bundle`, `package`, `publish`) include the release variant too.
 */
fun needsReleaseVariant(taskNames: List<String>): Boolean {
    val umbrella = setOf("build", "assemble", "bundle", "package", "publish")
    return taskNames.any { raw ->
        val name = raw.substringAfterLast(':')
        name in umbrella || name.contains("Release")
    }
}

/** True when the invocation produces (and therefore signs) a release artifact. */
fun producesReleaseArtifact(taskNames: List<String>): Boolean =
    needsReleaseVariant(taskNames) && !isVerificationOnlyRun(taskNames)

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
