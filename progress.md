# progress.md — Programa de reducción de código 1.0.8

> **Estado: Fases 0, S, T, 1–6 (Olas A1–A2, B1–B4, C1–C2 y Ola D) CERRADAS y VERDES (`9e7b677` / `48079364383`, `android_release.yml` `validation_only=true` `48089000462`, `ab355e5` / `48135779045`) + smoke en dispositivo físico `arm64-v8a` A059 validado con OK del usuario. Lista para cierre de PR `#26` o nuevas iteraciones con subagentes.**
> Plan: `plan.md` (leer §0, §2, §4, §6, §8, §12 y §13 antes de tocar nada).
> Protocolo de reanudación tras compresión de contexto: `AGENTS.md` §7.
> Este archivo es el **único tracker**: si no está aquí, no está hecho.

---

## 0. Cómo reanudar (leer primero)

1. Lee `AGENTS.md` (completo), `plan.md` (§0, §2, §4, §6, §8, §12, §13) y las secciones **§1 Estado global** y **§8 Siguiente acción exacta** de este archivo.
2. Comprueba el estado real de git y CI antes de editar nada:
   `git status` y `gh run list --limit 10`.
3. Reglas que no admiten interpretación:
   - **Nunca** se edita un test congelado (solo `git mv` al promocionarlo; auditar con `git log --follow --name-status`).
   - **Nunca** `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` o `cargo test` en este host (Termux arm64 sin KVM). Verificación completa en CI.
   - **Nunca** minificar código (colapsar bloques multi-sentencia, apilar sentencias o pasar de 120 chars para bajar `\n`).
   - **Nunca** apilar commits sobre CI en rojo.
   - **Nunca** borrar features ni comentarios obligatorios de contrato (`// SAFETY:`, justificaciones de `@SuppressWarnings`, workarounds/concurrencia).
   - Todo archivo nuevo fuera del baseline se contabiliza en **§3.2**; todo commit actualiza **§1**, **§3** y **§6**.

---

## 1. Estado global

| Campo | Valor |
|---|---|
| Fase actual | **Fases 0–6 cerradas y VERDES (Olas A1–A2, B1–B4, C1–C2 y Ola D; `48079364383`, `48089000462`, `48135779045`) + smoke real en `arm64-v8a` A059 validado con OK del usuario (`D59`). Lista para cierre de PR `#26` o siguiente iteración.** |
| Rama de trabajo | `refactor/1.0.8-slim` (baseline `06c9f35`, último código CI verde `9e7b677` / run `48079364383`, docs `ab355e5` / run `48135779045`, PR `#26` draft) |
| Producción (Java main + Rust) | **24 064** líneas (Java **16 992** = 15 452 del baseline + 1 540 nuevas en 30 arch. · Rust **7 072** = 4 995 `src` + 2 077 `crates`) |
| `code_chars` Java main / Rust | Java **512 051** · Rust **159 879** (111 427 `src` + 48 452 `crates`) |
| Comentarios / Líneas >120 chars (Java) | **67** líneas de comentario (whitelist y notas técnicas; `ReasoningOutput` sin Javadoc no-whitelist; nota `@SuppressLint` presente en `LiveSubtitleService.java:364`) · **10** líneas > 120 chars (solo URLs de Hugging Face y literales regex justificados) |
| Objetivo contractual | **≤ 16 154** (−50,0 %, o suelo limpio documentado tras refactor estructural real sin minificación) |
| Avance neto en líneas | **−25,52 %** (−8 244 líneas vs 32 308: Java −6 790, Rust −1 454) |
| Hito alcanzado | **Fases 0–6 (S, T, 1–4, Olas B1–B4 + C1–C2 + Ola D) cerradas; suelo limpio documentado en 24 064** (A = 22 600 · B = 19 400 · C = 16 154 · suelo = 17 200–20 000) |
| Estado de CI (GitHub Actions) | **VERDE en `HEAD`** (`ab355e5` docs `48135779045`, `9e7b677` código B4 `48079364383`, `b532b28` `android_release.yml` `validation_only=true` `48089000462` — todos los jobs `success`). Historial previo: `48131688004` (`d7888ea`), `48082821521` (`b532b28`), `48077569860` (ROJO en `295c713` por `IOException`, corregido en `9e7b677`), `48052133636` (`cddbb77`), `48049549860` (`0baea35`). |
| Bucket K (`app/src/test`) | **67 archivos (66 tests + `RepoSource`) / 10 521 líneas / 587 `@Test` / 2 031 aserciones** |
| Bucket T (`tests/pending`) | **0 archivos** (`TARGET PASS 0/0`) |
| Tests heredados restantes | **11 de 47** intactos (5 500 líneas; `FloatingOverlayTest` migrado a `OverlayDelivery.Kind` con 20 `@Test` / 39 aserciones intactas) |
| Tests editados tras congelar | **0** (verificado con `git log --follow --name-status`: solo `R100` en tests; `tests/pending/run.sh` editado 1 vez en `16eb25c`) |
| Regresiones confirmadas (S18) | **Todas cerradas en Fase S/T** (`volatile int sessionId` + `SessionIdVisibilityTest`, `FloatingOverlayTest` verde, minificación revertida, `mSnooze.clear()` en `onDestroy`, `@SuppressWarnings`/`@SuppressLint` y `// SAFETY:` restaurados) |
| Gates locales (`2026-12-08`) | **6/6** `check_*.py` PASS (JNI parity = 37) · **10/10** `test_*.py` PASS · `cargo fmt --all -- --check` PASS · reconciliación §3 exacta (`24 064`) · `gt120` = 10 · `multi_stmt` = 0 · layouts **2 408** (`styles.xml` **41**) · 0 tests congelados editados · `verify_artifact_notices`/`verify_signing_identity` solo CI |
| Device smoke | **Validado en dispositivo físico real `arm64-v8a` A059 (API 37) con OK del usuario (`D59`, 2026-12-08, APK `a96a6d82…` = CI `48131688004`):** UI, `ModelsActivity` + SHA-256 Nemotron (`86429e8c…`), `ACTION_VIEW` + `ACTION_SEND` `jfk.wav` + portapapeles sensible + cancelación, posprocesado remoto (OpenAI mock + `v1:` AES-GCM + fallback 500) y local (`libaura_llm.so` SAF + inferencia arm64 `7.0 tok/s` + `NeuroSymbolicHarness` + borrado/descarga), enrutado `builtin`/`auto` + *fail-closed* Bluetooth, `RecognizeActivity`, `VoiceRecognitionService`, IME, subtítulos con voz real y overlay pill/tarjeta `"Listo"`. Rediseño visual del widget flotante estilo Wispr Flow diferido a rama `feat/` post-merge (`D59`). |

---

## 2. Fases (checklist maestro)

### Fase 0 — Inventario y presupuesto
- [x] `plan.md` creado (2026-12-05) y reconstruido tras auditoría (2026-12-07)
- [x] `progress.md` creado con 86 filas baseline y normalizado con las 30 costuras nuevas (2026-12-07)
- [x] Rama `refactor/1.0.8-slim` creada desde `feat/v1.0.8` (`06c9f35`)
- [x] Refinar objetivos por archivo tras estabilizar Fase S (`D50`–`D58`)

### Fase S — Estabilización y rescate (**CERRADA CON CI VERDE**)
- [x] **S.1 Concurrencia y diseño:** `OverlaySessionController.sessionId` es `volatile` con la invariante documentada; `FloatingOverlayService.onDestroy()` delega en `OverlaySnoozeController.clear()`; `SessionIdVisibilityTest` restaurado (2 tests) y verde en CI.
- [x] **S.2 Desatascar CI:** `FloatingOverlayTest` migrado a `OverlayDelivery.Kind` con las 39 aserciones y 20 `@Test` intactos; CI **verde** (`1c25c74` run `47813029744`, `f80ef68` run `47831749542`).
- [x] **S.3 Revertir minificación tóxica:** expandidas todas las líneas con lógica anidada y bloques multi-sentencia; `gt120` Java bajó de **101 a 10** (solo URLs de Hugging Face y literales regex).
- [x] **S.4 Restaurar comentarios whitelist:** `// SAFETY:` en `src/audio.rs`, `src/assets.rs` y `src/engine.rs`; justificación de `@SuppressWarnings("deprecation")`; notas de `model_language` por `run()`, reintento de `att_context_right`, `catch_unwind` + mutex envenenado, orden FGS `mediaProjection`, `TYPE_BLE_SPEAKER`, `Root = null` y migración síncrona en `App.onCreate`.
- [x] **S.5 Harness local:** javac off-device con stubs mínimos de `android.content.Context`/`android.util.Log`/R para el subconjunto Java puro (52 archivos de producción) y **35 archivos de test** de `app/src/test` compilados y ejecutados en verde; el resto de `app/src/main` (AndroidX/Material/OkHttp/ML Kit) sigue siendo solo-CI por falta de `android.jar` en este host.

### Fase T — Cierre real de la flota de tests
- [x] Auditar los **12** archivos heredados intactos: los JVM ricos se conservan; solo `FloatingOverlayTest` se migró a `OverlayDelivery.Kind` sin perder aserciones.
- [x] Auditar las caídas de aserciones en los **6** tests señalados: los casos están consolidados (loops/tablas) y cubren los mismos bordes; documentado en §4.2.
- [x] Escribir cobertura para `OverlayDismissTarget` (geometría pura) y restaurar guardas estructurales de `StartupMigrationOrderingTest` y `RecogServiceCallbackSafetyTest`; `SessionIdVisibilityTest` ya cubre la cuarta. `OverlayScopeController` y `LocalModelSettings` dependen de `Context`/`Handler`/animaciones y no tienen costura pura sin mocks (documentado).
- [x] `tests/pending/` vacío (`TARGET PASS 0/0`); las 4 guardas viven en `app/src/test` (`OverlayDismissTargetTest` se promocionó desde `tests/pending/`) y pasan con Gradle local.

### Fase 1 — Comentarios y blancos
- [x] Barrido de comentarios innecesarios completado (Java 5 682 → 45; Rust 1 245 → 48)
- [x] Reintroducción selectiva de la lista blanca obligatoria (completada en **Fase S.4**: Java 66, Rust 68)

### Fase 2 — Helpers transversales
- [x] `NativeLibraries.ensureAsrLoaded()` (16 → 2 `System.loadLibrary`)
- [x] `UiNotify` (42 toasts → 4 en `UiNotify`), `Notifications`, `SystemBars`
- [x] `bindOverlayViews()` y `MainActivity.postToUi()`
- [x] `SettingsManager` S9: los 12 alias privados de `MarkerStore` eliminados (llamadas directas); una tabla-enum adicional no da ahorro neto (D47)
- [x] `safely()` evaluado: los 70 `catch (Throwable)` son heterogéneos y mayormente guardas FGS/`addView`; sin ahorro neto (D47)
- [x] Evaluar `ThemePrefs.themedInflater()` (`D55` — descartado en B2 sin ahorro neto)

### Fase 3 — Métodos-dios Java
- [x] Todos los métodos top-level > 60 líneas divididos (`0` restantes en Java main en `faac2e2`)

### Fase 4 — Rust (**CERRADA: `crates/` + Olas A1–A2 cerradas con CI verde**)
- [x] **Clúster 1 (`crates/aura-core` + `crates/aura-llm`):** `corrector.rs` 440, `phonetic.rs` 156, `context.rs` 213, `engine.rs` 384, `sanitize.rs` 201, `lib.rs` 198 (−206 líneas, −2 076 `code_chars`, **CI verde `47835428153`**)
- [x] **Micro-dedup Clústeres 2–4 en `src/`:** `VoiceSessionSlot` (`floating`/`ime`/`recognize`), `send_cmd`/`call_text`/`preload_in_background`, `retry_primary_language`/`correct_or_raw`/`guarded_transcription`/`install_engine`, `overflow`/`queue_job` (`5 237 → 5 120`, −117 lín.; verificado completo en `93780f8` / `47863003018` tras `Build` cancelled en `47857546501`).
- [x] **Ola A1 (estructural, `D52`):** `SendStream`, `open_mic_16k_mono`, `EndpointVad` y `run_streaming_pump` consolidados en `src/audio.rs` (466); `voice_session.rs` (792 → 639) y `recog_service.rs` (619 → 489) sólo mapean `StreamOutcome` a sus callbacks (`6` `call_and_clear`, `0` `env.call_method`). `src/` 5 120 → **5 084**. **CI VERDE `47909705650` en `b543aab` (ambos jobs `success`).**
- [x] **Ola A2 (estructural, `D53`):** `src/jni_util.rs` (214 → 196), `src/engine.rs` (958 → 946), `src/subtitle.rs` (1 201 → 1 171), `src/assets.rs` (392 → 376), `attach_thread` aplicado en `recog_service` (489 → 483), `voice_session` (639 → 633) y `transcribe_file` (214 → 213). `src/` **5 084 → 4 995** (−89). **CI VERDE `47935916475` en `2423977` (ambos jobs `success`).**
- [x] **Gate Ola A:** 1 sub-ola por push + `progress.md` en el **mismo commit** (`D51`) + `cargo fmt --check` + JNI parity 37 + ambos jobs `success` (run `47935916475`).

### Fase 5 — Consolidación estructural Java (`Olas B1–B4`) y Layouts (`Olas C1–C2`)
- [x] Extraídos `OverlayWindowGeometry`, `OverlaySnoozeController`, `OverlayDelivery`, `OverlayTheming`, `OverlayGestures`, `OverlayNotifications`, `OverlaySessionController`, `OverlayBubblePosition`, `OverlayDismissTarget`, `OverlayScopeController`, `LocalModelSettings`, `ReasoningOutput`.
- [x] **Incrementos 1–2 (`93780f8` `47863003018` y `66d5e25` `47881655241`):** `VoiceRecognitionService` (`dispatch` + `hypothesisBundle`, 231 → 223), `ReasoningOutput` (`LocalLlmBridge` 204 → 169, `NeuroSymbolicHarness` 628 → 593, +44 = −26 netas), `abandonPauseAudio` (`RustInputMethodService` 1 001 → 975), `overflowCut` (`LiveSubtitleService` 936 → 929).
- [x] **Ola B1 (`D54`):** eliminado `interface Host` en `OverlayScopeController`, `OverlayDismissTarget` y `LocalModelSettings`; Javadoc no-whitelist de `ReasoningOutput` retirado y `@SuppressLint` de `LiveSubtitleService` justificado. Java 17 179 → **17 075** (−104). **CI VERDE `47943493650` en `bec475d`.**
- [x] **Ola B2 (`D55`):** evaluada y cerrada **sin cambio neto**. Los helpers `S11` y la extracción de adapters/diálogos no dan ahorro neto (solo 1 de los 5 sitios aplica `DynamicColors`; rustfmt expande las firmas de los helpers), y el reemplazo masivo de FQNs por `import` **sube** ~56 líneas netas (cada `import` cuesta una línea y casi nunca desenvuelve otra), así que se descarta por la regla "si añade líneas netas, descártalo".
- [x] **Ola B3:** consolidación interna en `FloatingOverlayService` (`2 298 → 2 256`: `cancelAnimator` y `canMoveWindow()`) + evaluación con tabla de verdad de **S8** (`D56`). **CI VERDE `48023136721` en `dea99cd`.**
- [x] **Ola B4 (CI VERDE `48079364383` en `9e7b677`):** 8 clases consolidadas con helpers internos reales (`RustInputMethodService` 975→962, `MainActivity` 972→961, `LiveSubtitleService` 930→924, `PostProcessor` 881→879, `PostProcessSettingsActivity` 862→843, `SettingsManager` 755→754, `TranscribeFileActivity` 570→567, `AudioDeviceManager` 547→528). `FloatingDictationAccessibilityService` (776) y `ModelsActivity` (584) auditadas sin ahorro neto seguro (`D58`). Java 17 066→**16 992**.
- [x] **Ola C1:** eliminadas las **212** líneas de comentarios XML de los 12 layouts (`res/layout` 2 662 → **2 450**); árbol XML (tags/atributos/hijos) verificado idéntico por canonicación. **CI VERDE `47948254851` en `39f0950`.**
- [x] **Ola C2:** `AuraCard` extraído a `styles.xml` y aplicado a las **14** `MaterialCardView` con bloque idéntico; equivalencia de atributos resueltos verificada elemento a elemento. `res/layout` 2 450 → **2 408**, `styles.xml` 32 → 41 (neto **−33**). Sin tocar `strings.xml` ni IDs. **CI VERDE `48049549860` en `0baea35`.**

### Fase 6 — Cierre
- [x] Auditoría de smells S1–S18, comentarios whitelist, `code_chars` y `gt120` (2026-12-08)
- [x] Flota de tests coherente y 0 ediciones ilegales (`git log --follow --name-status`)
- [x] Gates Python + self-tests + CI (`debug_telegram` `48082821521` + `android_release` `validation_only=true` `48089000462`) verdes
- [x] Device smoke arm64 completo en hardware real (validado en A059 el 2026-12-08 con OK del usuario en flujos clave; bordes opcionales detallados en §7 y mejoras visuales de overlay diferidas en `D59`)

---

## 3. Presupuesto por archivo

Leyenda de estado: `—` sin empezar · `C` solo comentarios/blancos limpios · `R` refactor en curso · `OK` en objetivo · `SUELO` en mínimo justificado · `FIJO` intocable · `MINIF` requiere revertir minificación en Fase S.

### 3.1 Archivos del baseline (86 filas: 60 Java + 26 Rust)

| Clúster | Archivo | Base | Objetivo | Δ | Actual | Estado |
|---|---|---:|---:|---:|---:|---|
| C1 | `FloatingOverlayService.java` | 3729 | 1750 | −1979 | 2256 | R (B1 `Host`; B3 dedup animadores, `S8` evaluado) |
| C2 | `FloatingDictationAccessibilityService.java` | 1158 | 500 | −658 | 776 | R |
| C3 | `RustInputMethodService.java` | 1226 | 600 | −626 | 962 | R (`abandonPauseAudio`, 11 sitios) |
| C4 | `SettingsManager.java` | 1324 | 623 | −701 | 754 | R (alias privados de `MarkerStore` eliminados) |
| C4 | `SecureCredentialStore.java` | 417 | 196 | −221 | 176 | OK |
| C4 | `CredentialMigration.java` | 414 | 195 | −219 | 198 | OK |
| C4 | `MarkerFileHelper.java` | 289 | 136 | −153 | 193 | R |
| C5 | `PostProcessor.java` | 1382 | 654 | −728 | 879 | R |
| C5 | `PostProcessSettingsActivity.java` | 1335 | 630 | −705 | 843 | R (Ola B1: `LocalModelSettings.Host` eliminado) |
| C5 | `LocalLlmModelStore.java` | 399 | 188 | −211 | 216 | OK |
| C5 | `LocalLlmBridge.java` | 291 | 137 | −154 | 169 | R (`stripThinkBlocks` → `ReasoningOutput`) |
| C5 | `PromptProfiles.java` | 203 | 96 | −107 | 95 | OK |
| C5 | `AppProfileRules.java` | 202 | 95 | −107 | 107 | SUELO |
| C6 | `MainActivity.java` | 1187 | 550 | −637 | 961 | R |
| C6 | `ModelsActivity.java` | 761 | 353 | −408 | 584 | R |
| C6 | `TranscribeFileActivity.java` | 752 | 349 | −403 | 567 | R |
| C6 | `RecognizeActivity.java` | 369 | 171 | −198 | 296 | R |
| C6 | `LiveSubtitleActivity.java` | 275 | 127 | −148 | 212 | R |
| C7 | `LiveSubtitleService.java` | 1280 | 604 | −676 | 924 | R (`overflowCut`; B1 justifica `@SuppressLint`) |
| C7 | `AudioDeviceManager.java` | 699 | 329 | −370 | 528 | R |
| C7 | `SubtitleDisplayStabilizer.java` | 346 | 163 | −183 | 161 | OK |
| C7 | `VoiceRecognitionService.java` | 295 | 139 | −156 | 223 | R (`dispatch` + `hypothesisBundle`) |
| C7 | `OnDeviceSubtitleTranslator.java` | 283 | 133 | −150 | 244 | C |
| C7 | `SourceLanguageResolver.java` | 268 | 126 | −142 | 171 | OK |
| C7 | `AudioRecordBridge.java` | 213 | 100 | −113 | 175 | SUELO |
| C7 | `SubtitleContextWindow.java` | 168 | 79 | −89 | 101 | OK |
| C7 | `AudioRoutingPolicy.java` | 164 | 77 | −87 | 88 | OK |
| C8 | `NeuroSymbolicHarness.java` | 857 | 755 | −102 | 593 | OK (`stripThinkBlocks` → `ReasoningOutput`) |
| C8 | `CorrectionLearner.java` | 503 | 243 | −260 | 322 | SUELO |
| C8 | `ModelImportHelper.java` | 187 | 90 | −97 | 114 | OK |
| C8 | `App.java` | 178 | 86 | −92 | 97 | R |
| C8 | `CustomWordsActivity.java` | 157 | 76 | −81 | 115 | R |
| C8 | `DeviceMemoryPolicy.java` | 155 | 75 | −80 | 68 | OK |
| C8 | `CredentialRead.java` | 147 | 71 | −76 | 63 | OK |
| C8 | `BoundedSourceCopy.java` | 127 | 61 | −66 | 56 | OK |
| C8 | `DictationContext.java` | 125 | 60 | −65 | 66 | OK |
| C8 | `CredentialOperations.java` | 123 | 60 | −63 | 59 | OK |
| C8 | `WaveformView.java` | 121 | 60 | −61 | 103 | C |
| C8 | `OverlayPillPolicy.java` | 112 | 60 | −52 | 49 | OK |
| C8 | `AudioFocusPauser.java` | 110 | 60 | −50 | 72 | R |
| C8 | `FileAudioChunks.java` | 103 | 60 | −43 | 50 | OK |
| C8 | `LocalePrefs.java` | 103 | 60 | −43 | 77 | C |
| C8 | `MicLevelView.java` | 103 | 60 | −43 | 98 | C |
| C8 | `OverlayAnchorPolicy.java` | 100 | 60 | −40 | 41 | OK |
| C8 | `AccessibilityDisclosureActivity.java` | 92 | 60 | −32 | 48 | OK |
| C8 | `ApiKeyRead.java` | 88 | 60 | −28 | 51 | OK |
| C8 | `InputFieldHeuristic.java` | 85 | 60 | −25 | 31 | OK |
| C8 | `ModelAvailability.java` | 85 | 60 | −25 | 39 | OK |
| C8 | `SubtitleTranslationTargets.java` | 80 | 60 | −20 | 48 | OK |
| C8 | `AndroidCredentialKeyProvider.java` | 74 | 60 | −14 | 46 | C |
| C8 | `OverlayScopePolicy.java` | 74 | 60 | −14 | 23 | OK |
| C8 | `SubtitlePrefs.java` | 72 | 60 | −12 | 53 | C |
| C8 | `ThemePrefs.java` | 71 | 60 | −11 | 51 | C |
| C8 | `FileSha256.java` | 55 | 60 | +5 | 40 | OK |
| C8 | `AsrEngineBridge.java` | 52 | 60 | +8 | 31 | OK |
| C8 | `DeviceStorage.java` | 50 | 60 | +10 | 27 | OK |
| C8 | `SubtitleTranslator.java` | 50 | 60 | +10 | 17 | OK |
| C8 | `SubtitleAudioLoop.java` | 44 | 60 | +16 | 15 | OK |
| C8 | `DictationSessionLimit.java` | 38 | 60 | +22 | 18 | OK |
| C8 | `NativeSessionPolicy.java` | 32 | 60 | +28 | 12 | OK |
| | **Subtotal Java baseline (60)** | **23782** | **11200** | **−12582** | **15451** | |
| C9 | `src/subtitle.rs` | 1467 | 738 | −729 | 1171 | R (helpers de stream/Job/partial, `attach_thread`) |
| C9 | `src/engine.rs` | 1217 | 707 | −510 | 946 | R (retry/corrector/guard/install compartidos, `run_stream` sin duplicar feed) |
| C9 | `src/voice_session.rs` | 845 | 491 | −354 | 633 | R (Ola A1: captura/VAD/pump en `audio.rs`; A2: `attach_thread`) |
| C9 | `src/recog_service.rs` | 773 | 449 | −324 | 483 | R (Ola A1: `open_mic_16k_mono` + `EndpointVad` + `run_streaming_pump`; A2: `attach_thread`) |
| C9 | `crates/aura-core/src/corrector.rs` | 567 | 329 | −238 | 440 | R |
| C9 | `crates/aura-llm/src/engine.rs` | 427 | 248 | −179 | 384 | R |
| C9 | `src/assets.rs` | 426 | 247 | −179 | 376 | R (`AssetManager`/stream + `list_assets` compartido) |
| C9 | `src/corrector.rs` | 322 | 187 | −135 | 282 | SUELO (mitad del archivo son tests; los `Arc::clone` restantes son necesarios) |
| C9 | `crates/aura-core/src/context.rs` | 270 | 157 | −113 | 213 | R |
| C9 | `crates/aura-core/tests/adversarial_suite.rs` | 265 | 154 | −111 | 255 | C |
| C9 | `crates/aura-core/src/phonetic.rs` | 257 | 149 | −108 | 156 | R |
| C9 | `src/jni_util.rs` | 237 | 138 | −99 | 196 | R (`call_with_string`, `attach_thread`) |
| C9 | `src/transcribe_file.rs` | 233 | 135 | −98 | 213 | R (`cancel_flag`, clones, preload; A2: `attach_thread`) |
| C9 | `src/audio.rs` | 227 | 132 | −95 | 466 | R (Ola A1: `SendStream`, `open_mic_16k_mono`, `EndpointVad`, `run_streaming_pump`) |
| C9 | `crates/aura-llm/src/lib.rs` | 213 | 124 | −89 | 198 | R |
| C9 | `crates/aura-llm/src/sanitize.rs` | 210 | 122 | −88 | 201 | R |
| C9 | `crates/aura-core/tests/negative_suite.rs` | 97 | 56 | −41 | 91 | C |
| C9 | `src/floating.rs` | 86 | 50 | −36 | 58 | OK |
| C9 | `src/ime.rs` | 83 | 48 | −35 | 58 | OK |
| C9 | `crates/aura-core/src/bigram.rs` | 78 | 45 | −33 | 71 | C |
| C9 | `src/recognize.rs` | 76 | 44 | −32 | 49 | OK |
| C9 | `crates/aura-core/src/lib.rs` | 50 | 40 | −10 | 39 | C |
| C9 | `crates/aura-llm/build.rs` | 33 | 40 | +7 | 29 | FIJO |
| C9 | `src/main_activity.rs` | 27 | 40 | +13 | 27 | FIJO |
| C9 | `src/models.rs` | 26 | 40 | +14 | 23 | FIJO |
| C9 | `src/lib.rs` | 14 | 40 | +26 | 14 | FIJO |
| | **Subtotal Rust (26)** | **8526** | **4950** | **−3576** | **7072** | Fase 4 cerrada (`crates/` `47835428153`; `src/` A1 `47909705650` + A2 `47935916475`) |

### 3.2 Costuras y colaboradores nuevos fuera del baseline (30 archivos Java = 1 540 líneas)

| Clúster | Archivo nuevo | Actual | Origen / Nota |
|---|---|---:|---|
| C1 | `OverlayScopeController.java` | 163 | Extraído en `bae26ab`; `Host` eliminado en Ola B1. Sin test unitario. |
| C1 | `OverlayDismissTarget.java` | 144 | Extraído en `f6f3b21`; `Host` eliminado en Ola B1 (`static isOverTarget` conservado para el test). |
| C1 | `OverlaySessionController.java` | 57 | Extraído en `16eb25c`; `volatile int sessionId` restaurado en `304df64`. |
| C1 | `OverlaySnoozeController.java` | 56 | Extraído en `d868058` (+45 netas); `clear()` usado en `onDestroy`. |
| C1 | `OverlayDelivery.java` | 46 | Extraído en `f694c79` (+39 netas). |
| C1 | `OverlayTheming.java` | 35 | Extraído en `8726b60` (+27 netas). |
| C1 | `OverlayBubblePosition.java` | 32 | Extraído en `0e188ec` (+22 netas). |
| C1 | `OverlayWindowGeometry.java` | 30 | Extraído en `f118d07`. |
| C1 | `OverlayGestures.java` | 29 | Extraído en `e000223`. |
| C1 | `OverlayNotifications.java` | 14 | Extraído en `e000223`. |
| C2 | `TextFieldSelection.java` | 43 | Extraído en `be4f3aa`. |
| C4 | `MarkerStore.java` | 42 | Extraído en `236d831` (+44 netas; usado directamente por `SettingsManager` tras `2da59b0`). |
| C5 | `LocalModelSettings.java` | 274 | Extraído en `59c8b7d`; `Host` eliminado en Ola B1. Sin test unitario. |
| C5 | `PromptTemplate.java` | 54 | Extraído en `90ad80f`. |
| C5 | `ReasoningOutput.java` | 43 | Extraído de `LocalLlmBridge` + `NeuroSymbolicHarness`; escapes `\u003c`; Javadoc no-whitelist eliminado en Ola B1. |
| C5 | `HttpErrorText.java` | 35 | Extraído en `f0ac9fd`. |
| C5 | `ProviderEndpoint.java` | 27 | Extraído en `90ad80f`. |
| C5 | `CredentialRedaction.java` | 18 | Extraído en `f0ac9fd`. |
| C6 | `SystemBars.java` | 38 | Extraído en `70b217f` (−70 netas en 8 activities). |
| C6 | `ModelDownloadProgress.java` | 26 | Extraído en `d65658a` (+35 netas). |
| C7 | `Notifications.java` | 55 | Extraído en `16eb25c` (+11 netas). Sin test unitario. |
| C7 | `SubtitleTranslationQueue.java` | 51 | Extraído en `a553879` (+30 netas). |
| C7 | `CaptionSegmentBuffer.java` | 48 | Extraído en `a45ca13` (+42 netas). |
| C7 | `SubtitleTextMetrics.java` | 34 | Extraído en `a889327`. |
| C7 | `CommittedTranscript.java` | 30 | Extraído en `f99d8fb`. |
| C7 | `CaptionWindow.java` | 28 | Extraído en `f99d8fb`. |
| C7 | `SubtitlePartialPolicy.java` | 24 | Extraído en `6a3014e` (+25 netas). |
| C8 | `UiNotify.java` | 25 | Extraído en `4a21004` (−46 netas en toasts). |
| C8 | `NativeLibraries.java` | 24 | Extraído en `e8cff40` (−64 netas en 8 superficies). |
| C8 | `RecognitionSessionPolicy.java` | 15 | Extraído en `49d7bc7` (+13 netas). |
| | **Subtotal nuevas (30)** | **1540** | |

**Reconciliación exacta (Ola B4, sin push):** `15 452` (Java baseline) + `1 540` (Java nuevas, 30 arch.) + `7 072` (Rust: `4 995` `src` + `2 077` `crates`) = **`24 064`** líneas totales (`16 992` Java + `7 072` Rust) — `0` desajustes contra disco.

---

## 4. Flota de tests (estado actual en `HEAD`)

### 4.1 Buckets

| Bucket | Ubicación | Estado real | Gate |
|---|---|---|---|
| **K — contrato vivo** | `app/src/test/java/dev/notune/transcribe/` | 67 archivos (66 tests + `RepoSource`) / 10 521 líneas / 587 `@Test` / 2 031 aserciones. **VERDE en CI (`48049549860` / `48052133636`).** | 100 % verde en Gradle CI |
| **T — objetivo** | `tests/pending/java/dev/notune/transcribe/` | **0 archivos** (`TARGET PASS 0/0`). | `PASS x/y` |
| **G — proceso** | `scripts/` | 6 `check_*.py` + 10 `test_*.py` | 100 % verde |

### 4.2 Mapa de los 47 archivos heredados del baseline

| # | Archivo baseline | Líneas (`06c9f35` → actual) | `@Test` | Aserciones | Estado real |
|---|---|---:|---:|---:|---|
| 1 | `PostProcessorTest.java` | 1841 → 1841 | 45 | 176 | **INTACTO (heredado)** — suite JVM rica; conservar tal cual salvo cambio de API |
| 2 | `CredentialOperationsTest.java` | 898 → 898 | 20 | 53 | **INTACTO (heredado)** — suite JVM rica; conservar |
| 3 | `CredentialMigrationTest.java` | 888 → 888 | 32 | 96 | **INTACTO (heredado)** — suite JVM rica; conservar |
| 4 | `SecureCredentialStoreTest.java` | 697 → 697 | 30 | 90 | **INTACTO (heredado)** — suite JVM rica; conservar |
| 5 | `SessionIdVisibilityTest.java` | 394 → 43 | 17 → 2 | 55 → 5 | **RESTAURADO (`304df64`)** — verifica `volatile` en `OverlaySessionController.sessionId` y sincronización en `RecognitionSessionPolicy` |
| 6 | `AudioRoutingPolicyTest.java` | 322 → 201 | 25 → 15 | 64 → 53 | **Auditado (Fase T):** los 15 casos consolidan los 25 del baseline y cubren BLE speaker, comunicación sink-only, orden de preferencia, listas degeneradas y umbrales; sin pérdida de comportamiento |
| 7 | `PostProcessConfigurationGuardTest.java` | 283 → 283 | 11 | 42 | **INTACTO (heredado)** |
| 8 | `BoundedSourceCopyTest.java` | 279 → 173 | 12 → 7 | 31 → 25 | sustituido (`25b175c`); auditar −6 aserciones |
| 9 | `FileAudioChunksTest.java` | 278 → 152 | 23 → 13 | 45 → 44 | sustituido (`d733a56`) |
| 10 | `SourceLanguageResolverTest.java` | 256 → 117 | 41 → 10 | 58 → 58 | sustituido (`d733a56`) |
| 11 | `AudioRecordBridgeTest.java` | 243 → 243 | 13 | 34 | **INTACTO (heredado)** |
| 12 | `SubtitleDisplayStabilizerTest.java` | 242 → 156 | 27 → 16 | 46 → 40 | sustituido (`d733a56`) |
| 13 | `NeuroSymbolicHarnessTest.java` | 234 → 184 | 10 → 10 | 43 → 41 | sustituido (`fdeaab8`) |
| 14 | `FloatingOverlayTest.java` | 224 → 224 | 20 | 39 | **MIGRADO en Fase S.2:** solo las 3 referencias a `FloatingDictationAccessibilityService.Delivery` pasaron a `OverlayDelivery.Kind`; 20 `@Test` / 39 aserciones intactas |
| 15 | `CorrectionLearnerTest.java` | 219 → 180 | 9 → 9 | 59 → 46 | **Auditado (Fase T):** 9 casos (mismos nombres que el baseline) cubren cap de 200, promoción fonética, casing, timeout/debounce y rechazos; la bajada de aserciones es consolidación |
| 16 | `PromptProfilesTest.java` | 214 → 184 | 15 → 15 | 71 → 68 | sustituido (`3b31127`) |
| 17 | `SubtitleAudioLoopTest.java` | 192 → 62 | 8 → 2 | 24 → 14 | sustituido (`25b175c`); eliminados 3 guards estructurales |
| 18 | `ModelImportHelperTest.java` | 190 → 161 | 9 → 6 | 40 → 38 | sustituido (`a7d3250`) |
| 19 | `CallRegistryTest.java` | 177 → 122 | 4 → 4 | 12 → 8 | sustituido (`fdeaab8`) |
| 20 | `AppProfileRulesTest.java` | 171 → 161 | 6 → 6 | 56 → 61 | sustituido (`3b31127`) |
| 21 | `LocalLlmModelStoreTest.java` | 170 → 156 | 4 → 6 | 51 → 42 | **Auditado (Fase T):** 6 casos actuales cubren selección/borrado/aislamiento, import atómico con limpieza de temporales y validación de magic GGUF |
| 22 | `CredentialReadTest.java` | 149 → 149 | 10 | 28 | **INTACTO (heredado)** — *nota: el tracker anterior lo marcó falsamente como sustituido* |
| 23 | `AccessibilityInsertionTest.java` | 147 → 147 | 15 | 25 | **INTACTO (heredado)** — duplicado por `TextFieldSelectionTest` si se migra o conserva |
| 24 | `ModelAvailabilityTest.java` | 146 → 89 | 12 → 3 | 20 → 17 | sustituido (`11e47be`) |
| 25 | `SubtitleTranslationPipelineTest.java` | 145 → 145 | 15 | 28 | **INTACTO (heredado)** — *nota: el tracker anterior lo marcó falsamente como sustituido* |
| 26 | `NativeSessionPolicyTest.java` | 139 → 46 | 8 → 4 | 18 → 10 | **Auditado (Fase T):** los 4 casos con bucles cubren owner activo/pending, idle, statuses no-error y error repetido (idempotencia) |
| 27 | `StartupMigrationOrderingTest.java` | 138 → 44 | 2 → 2 | 11 → 5 | **RESTAURADO (`aa724a0`)** — verifica orden síncrono de `SettingsManager.migrateIfNeeded` en `App.onCreate` |
| 28 | `MarkerFileHelperPersistenceTest.java` | 134 → 0 | 12 → 0 | 26 → 0 | fusionado en #35 (`09b0b9a`) |
| 29 | `AudioDeviceManagerTest.java` | 130 → 130 | 8 | 21 | **INTACTO (heredado)** |
| 30 | `DictationContextTest.java` | 129 → 94 | 7 → 7 | 35 → 31 | sustituido (`5dd6381`) |
| 31 | `InputFieldHeuristicTest.java` | 122 → 81 | 9 → 9 | 20 → 21 | sustituido (`8809148`) |
| 32 | `OverlayScopePolicyTest.java` | 118 → 56 | 10 → 7 | 19 → 19 | sustituido (`8809148`) |
| 33 | `DeviceMemoryPolicyTest.java` | 117 → 118 | 5 → 8 | 38 → 44 | sustituido (`5dd6381`) |
| 34 | `OverlayPillPolicyTest.java` | 116 → 78 | 10 → 10 | 19 → 19 | sustituido (`8809148`) |
| 35 | `MarkerFileHelperTest.java` | 106 → 168 | 7 → 6 | 12 → 22 | **Auditado (Fase T):** 8 casos actuales (round-trip string/int, borrado por valor vacío, writeIfAbsent y su carrera con 8 hilos, escritores concurrentes sin parciales, promoción fallida) cubren #28/#35/#36 |
| 36 | `MarkerAtomicityTest.java` | 104 → 0 | 1 → 0 | 2 → 0 | fusionado en #35 (`09b0b9a`) |
| 37 | `LocalLlmBridgeTest.java` | 102 → 90 | 5 → 5 | 35 → 31 | sustituido (`11e47be`) |
| 38 | `OverlayAnchorPolicyTest.java` | 99 → 71 | 8 → 7 | 13 → 13 | sustituido (`8809148`) |
| 39 | `RecogServiceCallbackSafetyTest.java` | 93 → 52 | 3 → 2 | 8 → 8 | **RESTAURADO (`aa724a0`)** — verifica uso de `jni_util::call_and_clear` en callbacks de `src/recog_service.rs` |
| 40 | `TranscribeFileCancellationTest.java` | 89 → 0 | 1 → 0 | 4 → 0 | **ELIMINADO (`8c6dc4e`, D14)** — verificar si `PostProcessorTest` cubre el `opId` real de `TranscribeFileActivity` |
| 41 | `AuraTranscribeBrandingTest.java` | 79 → 79 | 4 | 15 | **INTACTO (heredado)** |
| 42 | `SubtitlePrefsTest.java` | 75 → 59 | 6 → 2 | 6 → 8 | sustituido (`09b0b9a`) |
| 43 | `DictationSessionLimitTest.java` | 67 → 42 | 6 → 5 | 15 → 12 | sustituido (`8809148`) |
| 44 | `SubtitleTranslationTargetsTest.java` | 64 → 58 | 7 → 4 | 23 → 16 | **Auditado (Fase T):** los 4 casos cubren auto, tags ofrecidos/válidos, códigos ML Kit y `primaryTag` (incluye mayúsculas, auto y blank) |
| 45 | `FileSha256Test.java` | 61 → 41 | 4 → 3 | 4 → 4 | sustituido (`25b175c`) |
| 46 | `ThemePrefsTest.java` | 50 → 0 | 1 → 0 | 3 → 0 | eliminado (`09b0b9a`) |
| 47 | `AsrEngineBridgeTest.java` | 45 → 28 | 2 → 1 | 6 → 5 | sustituido (`09b0b9a`) |
| | **Totales baseline (47)** | **11176** | **559** | **1813** | **11 intactos (5 500 lín.) · 29 reescritos/migrados · 4 eliminados + 3 restaurados** |

### 4.3 Tests y helpers nuevos promocionados a Bucket K (27 archivos = 1 669 líneas)

| Archivo nuevo | Líneas | `@Test` | Aserciones | Seam / Estado |
|---|---:|---:|---:|---|
| `CaptionSegmentBufferTest.java` | 86 | 7 | 15 | `CaptionSegmentBuffer` (promocionado `a45ca13`/`fb1936c`) |
| `CaptionWindowTest.java` | 49 | 5 | 21 | `CaptionWindow` (promocionado `6c5797f`) |
| `CommittedTranscriptTest.java` | 75 | 6 | 21 | `CommittedTranscript` (promocionado `6c5797f`) |
| `CredentialRedactionTest.java` | 49 | 6 | 10 | `CredentialRedaction` (promocionado `f0ac9fd`) |
| `HttpErrorTextTest.java` | 61 | 9 | 11 | `HttpErrorText` (promocionado `f0ac9fd`) |
| `MarkerStoreTest.java` | 39 | 2 | 4 | `MarkerStore` (promocionado `236d831`) |
| `ModelDownloadProgressTest.java` | 59 | 8 | 17 | `ModelDownloadProgress` (promocionado `0fc5866`) |
| `OverlayBubblePositionTest.java` | 57 | 7 | 16 | `OverlayBubblePosition` (promocionado `da7b588`) |
| `OverlayDeliveryTest.java` | 66 | 8 | 15 | `OverlayDelivery` (promocionado `f694c79`) |
| `OverlayGesturesTest.java` | 64 | 7 | 17 | `OverlayGestures` (promocionado `f7a5e15`) |
| `OverlayNotificationsTest.java` | 28 | 3 | 4 | `OverlayNotifications` (promocionado `f7a5e15`) |
| `OverlaySessionControllerTest.java` | 105 | 9 | 35 | `OverlaySessionController` (promocionado `8644166`; `volatile` cubierto por `SessionIdVisibilityTest`) |
| `OverlaySnoozeControllerTest.java` | 103 | 8 | 29 | `OverlaySnoozeController` (promocionado `d868058`) |
| `OverlayThemingTest.java` | 52 | 6 | 12 | `OverlayTheming` (promocionado `38b505c`) |
| `OverlayWindowGeometryTest.java` | 99 | 12 | 27 | `OverlayWindowGeometry` (promocionado `f118d07`) |
| `PromptTemplateTest.java` | 95 | 14 | 16 | `PromptTemplate` (promocionado `2c895ce`) |
| `ProviderEndpointTest.java` | 69 | 10 | 13 | `ProviderEndpoint` (promocionado `2c895ce`) |
| `RecognitionSessionPolicyTest.java` | 54 | 5 | 17 | `RecognitionSessionPolicy` (promocionado `e86c385`) |
| `SubtitlePartialPolicyTest.java` | 34 | 4 | 6 | `SubtitlePartialPolicy` (promocionado `6a3014e`) |
| `SubtitleTextMetricsTest.java` | 75 | 8 | 33 | `SubtitleTextMetrics` (promocionado `1619d1c`) |
| `SubtitleTranslationQueueTest.java` | 73 | 5 | 22 | `SubtitleTranslationQueue` (promocionado `5dbb055`) |
| `TextFieldSelectionTest.java` | 55 | 6 | 14 | `TextFieldSelection` (promocionado `be4f3aa`) |
| `SessionIdVisibilityTest.java` | 43 | 2 | 5 | Restaurado en `304df64` (guarda `volatile` de `OverlaySessionController.sessionId` y `RecognitionSessionPolicy`) |
| `OverlayDismissTargetTest.java` | 45 | 5 | 7 | Fase T (`aa724a0`): geometría pura de `OverlayDismissTarget.isOverTarget` |
| `StartupMigrationOrderingTest.java` | 44 | 2 | 5 | Fase T (`aa724a0`): guarda del orden síncrono de `SettingsManager.migrateIfNeeded` en `App.onCreate` |
| `RecogServiceCallbackSafetyTest.java` | 52 | 2 | 8 | Fase T (`aa724a0`): guarda de `jni_util::call_and_clear` en `src/recog_service.rs` |
| `RepoSource.java` | 38 | 0 | 0 | Helper de lectura de fuentes en repo para las guardas estructurales (`aa724a0`) |
| **Subtotal 27 archivos nuevos** | **1669** | **166** | **400** | **0 ediciones tras congelar (`R100` puro)** |
| **TOTAL FLOTA ACTUAL (67)** | **10521** | **587** | **2031** | **+28 `@Test`, +218 aserciones vs `06c9f35`** |

### 4.4 Plantilla de medición por checkpoint

```
Producción:       ____ (Java ____ + Rust ____) · code_chars=____ · gt120=____
CI (gh run):      ____ (último verde ____)
K:                62 archivos / ____ verde en CI
T:                PASS __/__ (y constante)
Tests editados:   ____ (debe ser 0 con git log --follow --name-status)
Legacy intactos:  __/47
```

---

## 5. Registro de decisiones (D1–D59)

| # | Decisión | Estado / Razón |
|---|---|---|
| D1–D10 | Reglas fundacionales: Bucket T fuera de Gradle (`tests/pending/`), Rust −42 % vs Java −53 %, minúsculas `plan.md`/`progress.md`, no borrar features, conservar FGS `catch (Throwable)`/`expect()`/whitelist, rama `refactor/1.0.8-slim`, `scripts/`/`.github/`/`strings.xml` intocables. | **Vigentes** |
| D11–D13 | Sustitución progresiva de tests por clúster; Bucket K verde; carpeta `tests/pending/`. | **Vigente** (ampliada con D46) |
| D14, D17 | Eliminación de guards estructurales por regex/reflexión (`SessionIdVisibilityTest`, `StartupMigrationOrderingTest`, `RecogServiceCallbackSafetyTest`, `TranscribeFileCancellationTest`). | **REVOCADA PARCIALMENTE por D42**: borrar `SessionIdVisibilityTest` causó el bug real de perder `volatile` en `OverlaySessionController.sessionId`. |
| D15–D16 | Extracción de `TextFieldSelection` y agrupación de tablas de verdad en tests. | **Vigente** |
| D18–D20 | Reglas de `TextFieldSelection.extract`, `NativeLibraries` sin mock JNI, `MarkerStore` de 13 nombres. | **Vigente** (con D20 ampliada: S9 requiere tabla ejecutable en `SettingsManager`, no solo constantes). |
| D21, D37 | `Notifications` se descartó inicialmente (+8) y luego se creó en `16eb25c` (+11 netas); `themedInflater` aplazado. | **Ejecutado** (`Notifications` creado; `themedInflater` pendiente si ahorra neto). |
| D22–D23 | `CorrectionLearner` (322) y `AppProfileRules` (104) marcados como `SUELO`. | **Vigentes** (tras revertir minificación si tienen >120 chars). |
| D24–D38 | Creación de costuras puras con test en `tests/pending/` y promoción por `git mv` (`RecognitionSessionPolicy`, `Subtitle*`, `Overlay*`, `ProviderEndpoint`, `PromptTemplate`, `HttpErrorText`, `CredentialRedaction`, `ModelDownloadProgress`, `OverlayBubblePosition`). | **Ejecutadas** (pero las últimas extracciones de Fase 5 `OverlayDismissTarget`, `OverlayScopeController`, `LocalModelSettings` nacieron sin test). |
| D39 | Harness local de `javac` en `$TMPDIR` sin commitear. | **Vigente, ampliada por D45**: debe compilar también `app/src/test`. |
| D40 | Agrupar barridos mecánicos de bloques de una sentencia a una línea. | **REVOCADA por D43**: generó 101 líneas >120 chars, bucles anidados en una línea y ahorro artificial (`code_chars` +161). |
| **D41** | **Auditoría 2026-12-07 — Fase S bloqueante antes de seguir.** | No se escribe ningún refactor de Fase 2/4/5 hasta cerrar S.1–S.5 y ver CI 100 % verde sobre todos los commits locales. |
| **D42** | **Auditoría 2026-12-07 — Visibilidad `volatile` obligatoria en todos los IDs de sesión.** | `OverlaySessionController.sessionId` DEBE ser `volatile` porque JNI/`cpal` leen desde hilos de fondo; restaurar una guarda automática (sin nombres frágiles si procede) para los 4 servicios + `App.onCreate` + `recog_service.rs`. |
| **D43** | **Auditoría 2026-12-07 — Prohibición total de minificación.** | Prohibido colapsar múltiples sentencias, `try/catch` o bucles anidados en una línea, o superar 120 chars para reducir líneas. La calidad y legibilidad prevalecen sobre forzar 16 154 líneas. |
| **D44** | **Auditoría 2026-12-07 — Contabilidad neta obligatoria y límite a interfaces `Host`.** | Los 29 archivos nuevos suman 1 532 líneas a sus clústeres (§3.2). No crear nuevos colaboradores con interfaz `Host` que añadan líneas netas sin eliminar duplicación real. |
| **D45** | **Auditoría 2026-12-07 — CI-first y compilación local de tests.** | Prohibido acumular commits tras un CI rojo (11 fallos desde `f694c79`). El harness local debe compilar `app/src/test` además de `app/src/main`. |
| **D46** | **Auditoría 2026-12-07 — Política honesta sobre los 12 tests heredados.** | `CredentialReadTest` y `SubtitleTranslationPipelineTest` siguen intactos (12/47, no 10/47). Las suites JVM ricas ya existentes (`PostProcessorTest`, `Credential*Test`, etc.) se conservan intactas mientras compilen y pasen; solo se sustituyen las que rompan por cambio de API, con 0 pérdida de aserciones. |
| **D47** | **Fase 2 evaluada — S9 y S3 no tienen ahorro neto limpio.** | `SettingsManager` ya centraliza la E/S de markers en `readMarker`/`writeMarker`/`readFlagMarker` + `MarkerStore`; una tabla-enum adicional costaría ~15 líneas de indirección para ahorrar ~12 accesores de una línea, así que solo se eliminaron los 12 alias privados duplicados (`−12` líneas, llamadas directas a `MarkerStore.*`). Un helper `safely()` convertiría bloques `catch (Throwable)` heterogéneos (retornos, `failStart`, logs con mensajes distintos) en lambdas: ahorro ≈ 0 neto y peor lectura, y la mayoría son los guardas FGS/`addView` que §7 prohíbe tocar. Ambas quedan **cerradas sin cambio forzado**, según la regla "calidad > número". |
| **D48** | **Suelo limpio de Java en Fase 5, medido.** *(7 dic)* | **REVOCADA por D50.** El barrido buscó únicamente bloques literales de 4–6 líneas con ≥3 repeticiones e ignoró boilerplate `Host` (+229), S8, S11, spinners/diálogos repetidos y FQNs. |
| **D49** | **Etiquetas con escapes Unicode.** | Los literales que contienen `<`/`>` se escriben como `\u003c`/`\u003e` en `ReasoningOutput` para que el texto sobreviva intacto a cualquier transporte; el test congelado de `LocalLlmBridge` es la red que detectó la pérdida. |
| **D50** | **Auditoría 2026-12-07 — Reapertura estructural (Olas A, B, C y D).** | No se declara suelo limpio ni se cierra Fase 4 (`src/`) / Fase 5 (Java + XML) sin refactorización estructural real: **Ola A** (`open_mic_16k_mono`, `EndpointVad`, `run_streaming_pump`, `jni_util`, `Engine::load`, `subtitle.rs`, `assets.rs`), **Ola B** (quitar `Host` +229, S11, UI/FQN, `FloatingOverlayService` + S8, grandes clases Java), **Ola C** (212 comentarios XML + `styles.xml`) y **Ola D** (cierre §14). |
| **D51** | **Auditoría 2026-12-07 — Anti-cancelación CI y verificación real agnóstica al arnés.** | Actualizar `progress.md` en el **mismo commit** que cada ola de código (prohibido pushear un `docs:` separado sobre un run activo). Verificar con `gh run view <id> --json conclusion,jobs` — o con la API pública REST de GitHub (`GET /repos/marodriguezd/Aura-Transcribe/actions/runs?branch=...` y `/jobs`) si `gh` no hereda credenciales en el arnés activo — que **ambos** jobs acaben en `"success"` (`cancelled` NO cuenta como verde). En fallos de infra Maven `429` / cache egress, reintentar una vez. |
| **D52** | **Ola A1 — el ahorro estructural de `src/` se concentra en A2.** | Extraer `open_mic_16k_mono`, `EndpointVad` y `run_streaming_pump` elimina dos copias reales de captura/VAD/bucle de streaming, pero el wrapper por superficie (status vs códigos de error, cancelación, handoff al batch) sigue siendo específico: A1 mide **−36 lín.** (`code_chars` −1 402) y no se fuerza minificación ni se borran rutas defensivas. La reducción de `src/` hasta el objetivo de la Ola A se completa en A2 (`jni_util`, `engine`, `subtitle`, `assets`), que se medirá con el mismo criterio. |
| **D53** | **Ola A2 — dedup real medido, abstracciones net-negativas descartadas.** | `src/` **5 084 → 4 995** (−89): `attach_thread` compartido en `jni_util` y aplicado a 7 sitios de adjunción JNI (`subtitle` ×2, `recog_service` ×2, `voice_session` ×2, `transcribe_file`), `call_with_string`/`notify_str_session`, `run_stream` con un único bloque de feed, `should_finalize_segment`/`merge_fits`/`ends_with_sentence_punct` simplificados y `list_assets` compartido en `assets`. La dedup de las dos `Engine::load` y el helper `call_obj` se **descartaron**: rustfmt los expande y añaden líneas netas (regla "calidad > número"). `code_chars` Rust `160 539 → 159 879`; `gt120` Rust `2 → 1`. |
| **D54** | **Ola B1 — eliminado el boilerplate `interface Host`.** | `OverlayScopeController` y `OverlayDismissTarget` reciben `FloatingOverlayService` package-private y `LocalModelSettings` recibe `PostProcessSettingsActivity`; los adaptadores anónimos y sus interfaces desaparecen. `OverlayDismissTarget.isOverTarget` se conserva `static` para el test congelado. La visibilidad de miembros internos del overlay pasa a package-private (misma clase contenedora), sin tocar `volatile int sessionId`, guardas `catch (Throwable)` ni FGS. Java main **17 179 → 17 075** (−104); se retiran además el Javadoc no-whitelist de `ReasoningOutput` y se justifica el `@SuppressLint` de `LiveSubtitleService`. |
| **D55** | **Ola B2 cerrada sin cambio neto.** | `S11`: de las 5 copias de `wrapForNight`, solo `RustInputMethodService.buildInputView` aplica además `DynamicColors`, así que un único `themedContext`/`themedInflater` cambiaría el tema de los otros 4 sitios; y `nightContext` es un wrapper de una línea que suma 3 líneas netas. Multi-caller UI: solo 5 de los `ArrayAdapter` comparten el patrón `simple_spinner_item` + dropdown, con ahorro neto ≈ 4 líneas tras el helper (no compensa el riesgo en 5 Activities). FQNs: reemplazar 100+ nombres cualificados por `import` añade ~56 líneas netas (cada import es una línea y rara vez desenvuelve otra), prohibido por la regla de ahorro neto. `code_chars` bajaría pero `total` subiría: se descarta. |
| **D56** | **Ola B3 parcial + S8 evaluado.** | Dedup real de animadores: `cancelAnimator(ValueAnimator)` compartido en `stopPulseAnimation`, `cancelAnimators` (`snap`/`dock`) y `cancelMoveAnimator`, más reutilización de `canMoveWindow()` en `animateMoveTo`; `FloatingOverlayService` **2 265 → 2 256** (−9). **S8 (tabla de verdad):** no hay colapso exacto de flags — `mIsResting` (modo reposo, 15 lecturas), `mIsRestingLeft` (restaura el lado en `reapplyTheme`/origen de arrastre, 4), `mIsRestingInPlace` (reposo ancorado al caret, 5), `mHoldArmed` (ventana push-to-talk, 6) y `mPillConfirmShowing` (ventana de glifo de entrega, 6) son independientes y se leen en rutas distintas; fusionarlos cambiaría comportamiento. El resto del objetivo de B3 (≤1 850) exigiría reestructurar `FloatingOverlayService` con riesgo conductual no verificable sin dispositivo: se documenta como suelo limpio local y el déficit se redistribuye. |
| **D57** | **Ola C2: `AuraCard`.** | Extraído el bloque 100 % idéntico de 14 `MaterialCardView` (`layout_width=match_parent`, `layout_height=wrap_content`, `layout_marginBottom=16dp`, `app:contentPadding=16dp`) a `styles.xml`; cada tarjeta queda con `style="@style/AuraCard"`. Verificado por script que los atributos resueltos (estilo + elemento) son idénticos a los originales en los 14 casos y que ningún otro elemento cambió. No se tocan `@+id`, `?attr/color*`, touch targets ni `strings.xml`. |
| D58 | **Ola B4: consolidación neta en 8 clases grandes.** | Helpers internos reales: `beginRecordingSession` (`RustInputMethodService`), `showDownloadDialog` (`MainActivity`), reutilización de `releaseProjection()` (`LiveSubtitleService`), `successfulBody` (`PostProcessor`), `runPromptMutation` (`PostProcessSettingsActivity`), `submitResolved` (`SettingsManager`), `invalidateCurrentOperation` (`TranscribeFileActivity`) y en `AudioDeviceManager` `toCandidates(AudioDeviceInfo[])` delegando en la sobrecarga de `List`, `clearBluetoothRouting`, `enterCommunicationMode` y `selectCommunicationTarget` (más un `@RequiresApi` superfluo eliminado). Java `17 066 → 16 992` (−74), `code_chars` `513 967 → 512 051`. Descartados por no dar ahorro neto seguro: helper de diálogos en `ModelsActivity` (+2 líneas, revertido), `FloatingDictationAccessibilityService` (mejor caso ≈ −1), el helper de `deleteLegacy*` en `SettingsManager` (≈ −2) y los resets de estado parcial en `LiveSubtitleService` (≈ −1). |
| **D59** | **Smoke real en A059 validado (OK del usuario) y backlog post-1.0.8 del widget flotante.** | Validados en hardware físico `arm64-v8a` A059 (API 37, APK `a96a6d82…` = CI `48131688004`) los flujos de `ACTION_SEND`, `ModelsActivity` + SHA-256 Nemotron, posprocesado remoto (OpenAI mock + `v1:` AES-GCM + fallback 500) y local (`libaura_llm.so` SAF + inferencia `7.0 tok/s` + `NeuroSymbolicHarness` + borrado/descarga), enrutado de audio + *fail-closed* Bluetooth, `RecognizeActivity`, `VoiceRecognitionService` y overlay pill/tarjeta `"Listo"`. El usuario da el OK a esta rama; el rediseño estético/UX de la burbuja flotante estilo Wispr Flow (píldora compacta de onda y cápsula horizontal mínima `[X] · onda · [✓]`) queda diferido a una **rama `feat/` nueva tras cerrar PR `#26`**. También se registran `StrictMode` en hilo principal (`AudioDeviceManager.shouldShowHeadsetIcon`, `FloatingOverlayService.saveBubblePosition`) como candidatos si se hace una pasada de eficiencia. |

---

## 6. Registro de verificación

| Fecha | Commit / Run | Comprobación | Resultado |
|---|---|---|---|
| 2026-12-05 | `06c9f35` | Baseline medido (`plan.md` §1.3) | Java 23 782 + Rust 8 526 = **32 308**; 47 tests (11 176 lín., 559 `@Test`, 1 813 asserts); 6 gates PASS |
| 2026-12-05 | `8809148`–`11e47be` | Reescritura parcial flota de tests (28 archivos) + eliminación 7 archivos (4 guards) | `javac` local verde; Bucket K bajó algunas aserciones (marcado para auditoría) |
| 2026-12-05 | `05b0f6d`, `bd29203` | Fase 1: barrido de comentarios Java y Rust | −6 680 líneas; borró también comentarios whitelist (`@SuppressWarnings`, `// SAFETY:`, `engine.rs`) |
| 2026-12-05 | `be4f3aa`..`d868058` | Helpers S1/S6/S10/S12 + costuras iniciales + compactación clases puras | **CI verde** en runs `47546281601`..`47640961161` (`Debug APK → Telegram`) y `47546325102` (`android_release` `validation_only`) |
| 2026-12-06 | `f694c79` (`47643416133`) | Extracción de `OverlayDelivery` (movió `Delivery` → `OverlayDelivery.Kind`) | **CI ROJO**: `:app:compileDebugUnitTestJavaWithJavac` falla en `FloatingOverlayTest.java:13,15,17` |
| 2026-12-06 | `6a3014e`..`1838631` | 10 pushes adicionales sobre `refactor/1.0.8-slim` (splits Fase 3 + costuras Fase 5) | **10 fallos consecutivos de CI** (`47645338843`..`47703273291`, mismo error de compilación en `FloatingOverlayTest.java`) + 3 cancelados |
| 2026-12-06 | `1838631`..`faac2e2` | **51 commits locales sin pushear**: splits finales Fase 3, 23 commits de colapsado de bloques, `OverlayDismissTarget`, `OverlayScopeController`, `SystemBars`, `LocalModelSettings`, fix `AudioRecordBridge` (`7164e06`) | Solo typecheck local de `app/src/main` (sin compilar tests); **sin validar en CI ni en device** |
| **2026-12-07** | `faac2e2` | **Auditoría integral del programa** (script §1.3 + `code_chars` + `gt120` + 6 gates Python + 10 self-tests + `cargo fmt` + auditoría `--follow` de 62 tests + `gh run list`) | Producción **24 396** (Java 16 896 + Rust 7 500), `code_chars` +161, `gt120` = 101; **6/6** `check_*.py` PASS (JNI 37); **10/10** `test_*.py` PASS; `cargo fmt` PASS; **CI sigue ROJO**, bug `volatile` detectado en `OverlaySessionController.java:14` |
| **2026-12-07** | `47800871461` (304df64) | CI remoto de Fase S | Verification & Gauntlet **success** (`Run unit tests (hard gate)` incluido) · Build **failure** en `Lint (hard gate)` |
| **2026-12-07** | `lintDebug` local + `138f274` | Reproducción local del gate de lint y corrección | **8 errores → 0**: `MissingPermission` en `AudioDeviceManager.buildRecord` y `LiveSubtitleService.buildCaptureRecord`, y `NewApi` de `AudioPlaybackCaptureConfiguration`/`setAudioPlaybackCaptureConfig` con `@RequiresApi(Q)`. `BUILD SUCCESSFUL`, 18 warnings |
| **2026-12-07** | `1c25c74` (run `47813029744`) | CI completo de Fase S | **VERDE**: ambos jobs success (`testDebugUnitTest`, `lintDebug`, `assembleDebugAndroidTest`, alineación nativa, build nativo arm64) |
| **2026-12-07** | `aa724a0` (run `47821759925`) | CI de Fase T | **VERDE** en ambos jobs, incluidas las guardas `SessionIdVisibility`, `StartupMigrationOrdering`, `RecogServiceCallbackSafety` y `OverlayDismissTarget` |
| **2026-12-07** | `2da59b0` (run `47828944688`) | CI de Fase 2 | **VERDE** en ambos jobs (`testDebugUnitTest`, `lintDebug`, build nativo arm64) con `SettingsManager` sin alias duplicados |
| **2026-12-07** | `f80ef68` (run `47831749542`) | CI de cierre Fase 2 | **VERDE** en ambos jobs (`Verification & Gauntlet` + `Build & Deploy APK`) |
| **2026-12-07** | Step 1 (`6a82cb1`) | Limpieza de indentación rota en 10 archivos Java + reconciliación total de `progress.md` | Producción **24 766** (Java 17 246 + Rust 7 520), `gt120` = 10; 0 desajustes entre §3 y disco; 6 gates Python + `cargo fmt --check` PASS |
| **2026-12-07** | `c945c14` (run `47835428153`) | Fase 4 Clúster 1 (`crates/aura-core` + `crates/aura-llm`) | **CI VERDE** (`Verification & Gauntlet` + `Build & Deploy APK`: `cargo test`, `cargo-ndk` arm64, `lintDebug`, `testDebugUnitTest`, 16 KB); Producción **24 560** (`crates` 2 283 → 2 077, −206 lín., −2 076 `code_chars`); `cargo fmt --check` + **6/6** `check_*.py` (JNI 37) + **10/10** `test_*.py` PASS |
| **2026-12-07** | `bd81dad` (run `47845095118`) | Fase 4 Clúster 2 (`src/` pequeños/medianos), primer push | **CI ROJO** en `Verification & Gauntlet`: `cargo test --workspace` → `E0597` en `src/assets.rs` (`jni_get_string` devolvía el `match` como expresión de cola y el temporal `JavaStr` moría después de `jstr`). Corregido restaurando `let out = …; out` con comentario. |
| **2026-12-07** | `10787fe` (run `47847000553`) | Fase 4 Clúster 2 + fix E0597 | **CI VERDE** (ambos jobs `success`: `cargo test --workspace`, `cargo-ndk` arm64, `testDebugUnitTest`, `lintDebug`, 16 KB). `src/` 5 237 → **5 202** (−35 lín., −1 122 `code_chars`), producción **24 525** (−24,09 %); `cargo fmt --check` + **6/6** `check_*.py` (JNI 37) + **10/10** `test_*.py` PASS |
| **2026-12-07** | `74de0e6` (run `47851006787`) | Fase 4 Clúster 3 | **CI VERDE** (ambos jobs `success`). `src/` 5 202 → **5 150** (−52 lín., −627 `code_chars`), producción **24 473** (−24,25 %); `cargo fmt --check` + **6/6** `check_*.py` (JNI 37) + **10/10** `test_*.py` PASS; `jni_util::call_and_clear(` ×6 en `recog_service.rs` (guarda ≥5) y 0 `env.call_method` crudo |
| **2026-12-07** | Clúster 4 (local) | Fase 4 Clúster 4 (`engine.rs` + `subtitle.rs`) | `src/` 5 150 → **5 120** (−30 lín., −394 `code_chars`), producción **24 443** (−24,34 %); `cargo fmt --all -- --check` + **6/6** `check_*.py` (JNI 37) + **10/10** `test_*.py` PASS |
| **2026-12-07** | `110acba` (run `47854795512`) | Fase 4 Clúster 4, primer push | **CI ROJO**: 3 × `E0308` en `engine.rs` — `install_engine` devolvía `String` y `ready_status` es `&'static str`. Corregido el tipo de retorno (2 sitios + firma). |
| **2026-12-07** | `04b2c4d` (run `47857546501`) | Fase 4 Clúster 4 + fix E0308 | `Verification & Gauntlet` **success**, `Build & Deploy APK` **cancelled** por push de `c2fa9c3` (no esperar `docs:` completo). |
| **2026-12-07** | `c0cf34d` (run `47861779191`) | Fase 5, incremento 1 (`VoiceRecognitionService`) | `Verification & Gauntlet` **success**, `Build & Deploy APK` **cancelled** por push de `93780f8`. |
| **2026-12-07** | `93780f8` (run `47863003018`) | Confirmación completa CI tras Clúster 4 + inc. 1 | **CI VERDE** (ambos jobs `success`: `Verification & Gauntlet` + `Build & Deploy APK`). `src/` **5 120**, Java `17 238`, prod `24 435`. |
| **2026-12-07** | `b6349a4` (run `47878824434`) | Fase 5, incremento 2, primer push | **CI ROJO** en `Verification & Gauntlet`: `LocalLlmBridgeTest.sanitizeOutputStripsThinkBlocksAndEmptyFences` → `expected:<Hello []world!> but was:<Hello [<think]b…>`. Causa: los literales `<think>`/`</think>` del archivo nuevo se grabaron **sin los `<`**, así que el helper nunca reconocía un bloque. Reproducido en local con `javac` + `java` antes de tocar nada. |
| **2026-12-07** | `66d5e25` (run `47881655241`) | Fix: etiquetas con escapes `\u003c`/`\u003e` + `ReasoningOutput` (`44` lín.) + `abandonPauseAudio` + `overflowCut` | **CI VERDE** (ambos jobs `success`). Producción **24 376** (−24,55 %: Java 17 179 + Rust 7 197); 6 gates Python + `cargo fmt --check` PASS. |
| **2026-12-07** | `5aa6fc3` (run `47884811019`) | Solo `progress.md` (cierre prematuro `D48`) | **CI ROJO por infra** en `Generate resolved Gradle dependency license report`: `RestError: Egress is over the account limit` + Maven `429 Too Many Requests` (Rust y gates Python PASS; último código `66d5e25` verde en `47881655241`). |
| **2026-12-07** | Auditoría y reconciliación | Reconciliación exacta §1/§3 + auditoría técnica de DeepSeek (`73b5371..5aa6fc3`) | **0 desajustes** en 116 filas (`15 575 + 1 604 + 7 197 = 24 376`, `code_chars` Java `517 149` / Rust `161 957`, `gt120` = 10 Java / 2 Rust); 0 tests congelados editados; `6/6 check_*.py` (JNI 37), `10/10 test_*.py`, `cargo fmt --check` PASS. Reapertura estructural `D50` (Olas A/B/C/D). |
| **2026-12-07** | `7b057f3` (run `47897896658`) | Reconciliación docs + plan estructural `Olas A–D` | **CI VERDE** (ambos jobs `success`: `Verification & Gauntlet` + `Build & Deploy APK`). `0` desajustes en 116 filas (`24 376`). |
| **2026-12-07** | `8e772ba` (run `47907539469`) | Ola A1, primer push (`src/audio.rs` + `voice_session.rs` + `recog_service.rs`) | **CI ROJO** en `Verification`: `cargo test --workspace` → `E0609` en `recog_service.rs:421` (`shared.speech_started` tras mover el VAD a `EndpointVad`). Corregido a `shared.vad.started_talking()`. |
| **2026-12-07** | `b543aab` (run `47909705650`) | Ola A1 + fix `recog_service.rs` (`D52`) | **CI VERDE** (ambos jobs `success`: `cargo test --workspace`, `cargo-ndk`, `testDebugUnitTest`, `lintDebug`, 16 KB). `src/` 5 120 → **5 084** (−36 lín., `code_chars` 113 505 → **112 087**, −1 418), producción **24 340** (−24,66 %); `6/6` `check_*.py` (JNI 37), `cargo fmt --check`, `0` tests congelados editados. |
| **2026-12-07** | `2423977` (run `47935916475`) | Ola A2 (`D53`): `jni_util`/`engine`/`subtitle`/`assets` + `attach_thread` compartido | **CI VERDE** (ambos jobs `success`: `cargo test --workspace`, `cargo-ndk`, `testDebugUnitTest`, `lintDebug`, 16 KB). `src/` 5 084 → **4 995** (−89, `code_chars` 112 087 → **111 427**), producción **24 251** (−24,91 %); `6/6` `check_*.py` (JNI 37), `10/10` `test_*.py`, `cargo fmt --check`, `0` tests congelados editados. |
| **2026-12-07** | `bec475d` (run `47943493650`) | Ola B1 (`D54`): `Host` eliminados + whitelist | **CI VERDE** (ambos jobs `success`). Java 17 179 → **17 075** (−104), producción **24 147** (−25,26 %); `6/6` `check_*.py`, `10/10` `test_*.py`, `cargo fmt --check`, reconciliación `24 147`, `0` tests congelados editados. (Primer push `f147a19` rojo: `context` eliminado en `OverlayDismissTarget.setup`, corregido en `bec475d`.) |
| **2026-12-07** | `39f0950` (run `47948254851`) | Ola C1: 212 comentarios XML eliminados (Ola B2 cerrada sin cambio neto, `D55`) | **CI VERDE** (ambos jobs `success`). `res/layout` 2 662 → **2 450**, árbol XML idéntico; producción **24 147** sin cambios; `6/6` `check_*.py`, `10/10` `test_*.py`, `cargo fmt --check`. |
| **2026-12-08** | `dea99cd` (run `48023136721`) | Ola B3 parcial: `cancelAnimator` compartido + `canMoveWindow()` reutilizado; S8 evaluado (`D56`) | **CI VERDE** (ambos jobs `success`). `FloatingOverlayService` `2 265 → 2 256`; producción **24 138** (Java **17 066** + Rust **7 072**); `6/6` `check_*.py`, `10/10` `test_*.py`, `cargo fmt --check`. |
| **2026-12-08** | `0baea35` (run `48049549860`) | Ola C2 (`D57`): estilo `AuraCard` en `styles.xml` aplicado a 14 `MaterialCardView` | **CI VERDE** (ambos jobs `success`). `res/layout` `2 450 → 2 408`, `styles.xml` `32 → 41` (neto `−33`), árbol resuelto idéntico en las 14 tarjetas; producción **24 138**; `6/6` `check_*.py`, `10/10` `test_*.py`, `cargo fmt --check`. |
| **2026-12-08** | `cddbb77` (run `48052133636`) | Checkpoint docs: actualización inicial de métricas hacia Ola B4 | **CI VERDE** (ambos jobs `success`). `0` cambios en código; reconciliación en disco `15 526 + 1 540 + 7 072 = 24 138`. |
| **2026-12-08** | `295c713` (run `48077569860`) | Ola B4, primer push | **CI ROJO** en `Verification & Gauntlet Tests`: `PostProcessor.java:828: error: unreported exception IOException` — `describeHttpError` declara `IOException` y el nuevo `successfulBody` no la declaraba. Corregido en `9e7b677`.
| **2026-12-08** | `9e7b677` (run `48079364383`) | Ola B4 (`D58`): 8 clases grandes consolidadas | **CI VERDE** (ambos jobs `success`: `cargo test`, `cargo-ndk` arm64, `testDebugUnitTest`, `lintDebug`, 16 KB). Java `17 066 → 16 992` (`code_chars` `513 967 → 512 051`), producción **24 064** (−25,52 %); `gt120` = 10, `multi_stmt` = 0; reconciliación §3 exacta (`24 064`); 0 tests congelados editados. |
| **2026-12-08** | `48089000462` (en `b532b28`) | Ola D: `android_release.yml` con `workflow_dispatch` `validation_only=true` | **CI VERDE** (ambos jobs `success`: `🛡️ Release Quality & Verification` + `🚀 Build Signed Release Artifacts`). Sin tag/release/asset creado (guard de `refs/tags/v*`). Cierra la validación de §14 salvo el smoke en dispositivo. |
| **2026-12-08** | `ab355e5` (run `48135779045`) | `Debug APK → Telegram` sobre registro de smoke A059 | **CI VERDE** (ambos jobs `success`: `Verification & Gauntlet` + `Build & Deploy APK`). |
| **2026-12-08** | Hardware `arm64-v8a` A059 (API 37, APK `a96a6d82…` = CI `48131688004`) | Smoke integral vía `adb` + `logcat` + capturas visuales (sin alterar volumen) | **OK (validado con visto bueno del usuario, `D59`):** `ACTION_SEND` `jfk.wav` + portapapeles sensible; `ModelsActivity` + SHA-256 Nemotron (`86429e8c…`); posprocesado remoto (OpenAI mock `GET /v1/models`, `POSTPROCESS_DIAGNOSTIC_OK`, `pp_api_key_enc` `v1:` AES-GCM, refinado E2E y fallback HTTP 500); posprocesado local (`libaura_llm.so` 16 KB, SAF `SmolLM2-135M`, `loadMs=218` / `genMs=2874` / `7.0 tok/s` / `FALLBACK_NEGATION`, borrado + descarga + error sin modelo); enrutado `builtin`/`auto` + *fail-closed* Bluetooth + `mMode=0`; `RecognizeActivity` + `btn_voice_try`; `VoiceRecognitionService` (`BIND_RECOGNITION_SERVICE`); overlay pill + tarjeta `"Listo"`; limpieza completa del dispositivo. |

---

## 7. Bloqueos y "no verificado"

- **Host Termux arm64 sin KVM:** prohibido ejecutar `cargo build`, `cargo check`, `cargo ndk` y `cargo test` en local (`AGENTS.md` §3). La compilación nativa arm64 y la suite Rust corren en GitHub Actions.
- **Lint y tests JVM:** validados 100 % en GitHub Actions: código `9e7b677` (`48079364383`, Ola B4), docs `b532b28` (`48082821521`) y `ab355e5` (`48135779045`) en `Debug APK → Telegram`; release firmado `b532b28` (`48089000462`, `android_release.yml` con `validation_only=true`, ambos jobs `success`). Agrupar cada sub-ola en un único commit (`D51`) evita quemar cuota de egress / Maven `429`.
- **Verificación de CI según arnés:** según el arnés o subshell, `gh` puede estar autenticado o no; el repo es público, por lo que si `gh` no responde autenticado basta consultar `https://api.github.com/repos/marodriguezd/Aura-Transcribe/actions/runs`. Un run sólo cuenta como verde si `Verification & Gauntlet Tests` y `Build & Deploy APK` terminan ambos en `success`.
- **Estado estructural (`D50` → cierre):** **Fase 4** (`crates/` + Olas A1–A2, `7 072` lín.), **Olas B1–B4 (`D54`–`D58`)**, **C1–C2 (`D57`)** y **Ola D** cerradas con CI verde (`android_release.yml` `validation_only=true` `48089000462`) y smoke real A059 validado con OK del usuario (`D59`).
- **Smoke ejecutado en dispositivo físico real `arm64-v8a` (A059, API 37) por `adb` (2026-12-08, APK debug `a96a6d82…` de CI `48131688004`):**
  - [x] `MainActivity` arranca y renderiza la UI (locale ES) sin crash; paridad SHA-256 de APK verificada y `nemotron-3.5-asr-streaming-0.6b-Q5_K_M.gguf` con SHA-256 exacto (`86429e8c…`) + `ModelsActivity` y sus diálogos/spinners.
  - [x] Permiso de superposición + servicio de accesibilidad + interruptor flotante: `FloatingOverlayService` en primer plano, ventana `SYSTEM_ALERT_WINDOW` adjunta y notificación del canal `floating_dictation_channel`.
  - [x] Dictado por overlay: toque en la burbuja abre el micrófono, 52,7 s en streaming, inferencia nativa (rtf 1,01, `att_context_right=13`) y vuelta a `Ready`; píldora y tarjeta `"Listo"` verificadas visualmente.
  - [x] IME: vista de entrada inflada (ventana 1080×742), toque en el botón de grabación, 27,4 s en streaming e inferencia nativa sin crash.
  - [x] Popup de voz (`RecognizeActivity`) + `btn_voice_try`: inicio/escucha (`Escuchando…`), parada por toque y cancelación por cierre con `mMode=0`.
  - [x] Servicio `SpeechRecognizer` (`VoiceRecognitionService`): declarado y protegido por `BIND_RECOGNITION_SERVICE` (enlace vivo sin probar como reconocedor del sistema por defecto).
  - [x] Subtítulos en vivo: consentimiento `MediaProjection`, `AudioRecord` de captura de reproducción, pipeline streaming y texto real confirmado (TTS de Google y WAV en Brave a volumen 16/16).
  - [x] Transcripción de archivo con voz real: URI `content://` vía `ACTION_VIEW` (Harvard WAV) e independiente vía `ACTION_SEND` (`jfk.wav`), copia sensible al portapapeles (`EXTRA_IS_SENSITIVE`) y cancelación a mitad de decodificación larga.
  - [x] Posprocesado remoto (OpenAI mock en `127.0.0.1:18765`): carga de modelos, `POSTPROCESS_DIAGNOSTIC_OK`, clave cifrada `v1:` en `pp_api_key_enc` (AES-256-GCM sin texto plano), refinado E2E y fallback al texto crudo ante HTTP 500.
  - [x] Posprocesado local (`libaura_llm.so`, 16 KB): importación SAF real por `DocumentsUI` (`SmolLM2-135M-Instruct-Q4_K_M.gguf`), carga nativa e inferencia (`loadMs=218`, `genMs=2874`, `7.0 tok/s`, `NeuroSymbolicHarness` `FALLBACK_NEGATION`), borrado/descarga segura y aviso sin modelo.
  - [x] Enrutado de audio: micrófono interno / automático y bloqueo *fail-closed* en modo `Solo Bluetooth` sin dispositivo BT conectado (sin crash, `mMode=0`).
- **Pendiente opcional / fuera de este hardware (no bloqueante para 1.0.8 tras OK de usuario):**
  - [ ] Overlay detalles con Accesibilidad activa + voz: push-to-talk completo, snooze 10 min + restaurar por notificación, anclaje al caret y confirmación en píldora con tarjeta cerrada.
  - [ ] Subtítulos en vivo: traducción *on-device* ML Kit (`libtranslate_jni.so`) y degradación a *batch*.
  - [ ] Hardware específico no presente: auriculares cable/USB o Bluetooth emparejado real, exclusión de `TYPE_BLE_SPEAKER`, *foldables* y enlace vivo de `VoiceRecognitionService` desde ajustes del sistema.
- **Hallazgos para próximas iteraciones (no regresiones de 1.0.8):**
  - **`StrictMode` en hilo principal (detectado en logcat A059):** lectura/escritura síncrona de markers en `AudioDeviceManager.shouldShowHeadsetIcon` y `FloatingOverlayService.saveBubblePosition` (buen candidato en una pasada futura de eficiencia).
  - **Backlog UX post-1.0.8 (nueva rama `feat/`, NO en `refactor/1.0.8-slim`):** rediseño del widget flotante estilo Wispr Flow (`FloatingOverlayService` + `overlay_floating_dictation.xml`).

---

## 8. Siguiente acción exacta

Programa 1.0.8 **completado y validado** en CI (`48079364383`, `48089000462`, `48135779045`) y hardware `arm64-v8a` A059 (OK de usuario, `D59`), con actualización de docs siempre sincronizada en disco (`plan.md`, `progress.md`) y confirmación de **ambos jobs `success`** tras cada push:

1. **Olas A1–A2 (Rust) — CERRADAS Y VERDES (`b543aab` / `47909705650` y `2423977` / `47935916475`):** `src/` `5 120 → 4 995` (`7 072` total Rust con `crates/`).
2. **Olas B1–B3 (`D54`–`D56`) — CERRADAS Y VERDES (`bec475d` / `47943493650`, B2 `D55` sin cambio neto, `dea99cd` / `48023136721`):** `Host` eliminados, S11/UI/FQNs evaluados sin cambio forzado, `FloatingOverlayService` consolidado (`2 298 → 2 256`) y S8 cerrado.
3. **Olas C1–C2 (`D57`) — CERRADAS Y VERDES (`39f0950` / `47948254851` y `0baea35` / `48049549860`):** 212 comentarios XML eliminados y `AuraCard` en `styles.xml` (`41` lín.); `res/layout` `2 662 → 2 408`.
4. **Ola B4 (`D58`) — CERRADA Y VERDE (`48079364383` en `9e7b677`):** Java `17 066 → 16 992` (`code_chars` `513 967 → 512 051`), producción **24 064** (`gt120` = 10, `multi_stmt` = 0).
5. **Ola D (Fase 6 cierre §14) + Smoke A059 (`D59`) — CERRADA CON OK DE USUARIO:** auditoría, `debug_telegram.yml`, `android_release.yml` (`validation_only=true` `48089000462`) y smoke real en A059 cerrados.
   - **Siguiente paso según orden del usuario (`prompt.txt`):**
     - **A. Continuar optimización / eficiencia en `refactor/1.0.8-slim` (si se pide otra pasada con subagentes):** buscar solo ahorros estructurales netos reales (reduciendo líneas y `code_chars` sin minificar y con 0 cambios a tests congelados) o eliminar los `StrictMode` en hilo principal (`shouldShowHeadsetIcon`, `saveBubblePosition`) respetando §0/§7.
     - **B. Cerrar PR `#26`:** añadir entrada resumen en `CHANGELOG.md` cuando se solicite y marcar PR `#26` listo para revisión/merge.
     - **C. Post-merge en nueva rama `feat/`:** abordar el rediseño visual de la burbuja flotante estilo Wispr Flow (`FloatingOverlayService` + `overlay_floating_dictation.xml`).
