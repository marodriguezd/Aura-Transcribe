# progress.md — Programa de reducción de código 1.0.8

> **Estado: fase 1 cerrada, fase T en curso, producción 24 991 líneas (−22,6 %).**
> Plan: `plan.md` (leer §0, §2, §6 y §12 antes de tocar nada).
> Protocolo de reanudación tras compresión de contexto: `AGENTS.md` §7.
> Este archivo es el **único tracker**: si no está aquí, no está hecho.

---

## 0. Cómo reanudar (leer primero)

1. Lee `plan.md` §0 (contrato de equivalencia), §2 (presupuesto), §6 (fases),
   §12 (reglas de la flota de tests) y §13 (API objetivo).
2. Lee la sección **Estado global** y **Siguiente acción exacta** de este archivo.
3. Reglas que no admiten interpretación:
   - **Nunca** se edita un test (solo `git mv` al promocionar).
   - **Nunca** `./gradlew`, `cargo build`, `cargo check`, `cargo test` en este host
     (Termux arm64 sin KVM). Verificación completa solo en CI.
   - **Nunca** se borran features para ahorrar líneas.
   - Un commit = un archivo o un helper. Verde antes y después.
4. Al cerrar cada commit: actualiza **Estado global**, la fila del archivo en
   **Presupuesto por archivo**, y **Registro de verificación**.

---

## 1. Estado global

| Campo | Valor |
|---|---|
| Fase actual | **Fase 3 (métodos-dios Java)** — todos los métodos > 60 partidos; **costuras de `plan.md` §13 cerradas** |
| Rama de trabajo | `refactor/1.0.8-slim` (creada, baseline en `06c9f35`) |
| Producción (Java main + Rust) | **24 396** líneas (Java 16 896 + Rust 7 500) |
| Objetivo contractual | **≤ 16 154** (−50,0 %) |
| Avance de reducción | **24,5 %** (−7 912 líneas; Java −6 886, Rust −1 026) |
| Hito alcanzado | — (A = 22 600 · B = 19 400 · C = 16 154 · suelo = 17 200) |
| Bucket K (verde obligatorio) | **576 `@Test`** en 62 archivos (recuento por anotación; ejecución en Gradle/CI) |
| Bucket T (objetivo, rojo) | **0 archivos** |
| Tests viejos restantes | **10 de 47** |
| Tests editados tras congelar | 0 |
| Última verificación | 2026-12-06 (cierre de sesión): typecheck completo del host **0 errores** (90 fuentes con `OverlayDismissTarget`); 6 gates ejecutables PASS (`check_jni_parity` 37, `check_license_docs`, `check_release_notes`, `check_release_workflow`, `check_repo_hygiene`, `check_translations`); `verify_artifact_notices`/`verify_signing_identity` requieren un APK/AAB firmado (solo CI); 10 self-tests de `scripts/` PASS; `cargo fmt --all -- --check` PASS. Sin ejecución en device ni tests JVM de Android: verificación de comportamiento runtime pendiente de CI |
| Device smoke | no hecho |

---

## 2. Fases (checklist maestro)

### Fase 0 — Inventario y presupuesto

- [x] `plan.md` escrito y cerrado (2026-12-05)
- [x] `progress.md` creado con baseline medido y 86 filas de presupuesto
- [x] Baseline de la flota de tests inventariado (47 archivos / 11 176 líneas)
- [x] Crear rama `refactor/1.0.8-slim`
- [x] Commit `docs: record 1.0.8 code-reduction baseline` (`06c9f35`)
- [x] Ejecutar el script de medición de `plan.md` §1.3 y confirmar cifras
- [ ] Refinar objetivos por archivo (fórmula §6 Fase 0) y congelarlos

### Fase T — Flota de tests nueva y congelada

- [x] T0: `docs/test-contract.md` con los 559 casos heredados agrupados por clúster
- [ ] T0: semántica por clúster (valores esperados) a medida que cada uno se reescribe
- [ ] T1: contrato de API objetivo congelado (`plan.md` §13) — sin cambios posteriores
- [ ] T2-K: bucket K completo y **100 % verde con el código sin tocar** (241/559 casos, 32/47 archivos)
- [x] T2-T: runner `tests/pending/run.sh` (compila por archivo, `TARGET PASS x/y`)
- [x] T2-T: primer seam objetivo (`TextFieldSelectionTest`), rojo por tipo inexistente
- [x] T2-T: `y` congelado y registrado (`TARGET PASS 0/0`; el único archivo del bucket pasó a K)
- [ ] T3: mapeo `viejo → nuevo` completo para los 47 archivos
- [ ] T3: borrado progresivo de la flota vieja por clúster
- [x] T4: primer `git mv` de promoción (`TextFieldSelectionTest`, 6/6 verde)
- [x] T4: segundo `git mv` (`OverlayWindowGeometryTest`, 12/12 verde)

### Fase 1 — Comentarios y blancos

- [x] C1 overlay · [x] C2 accessibility · [x] C3 IME · [x] C4 ajustes/credenciales
- [x] C5 post-proceso · [x] C6 activities · [x] C7 subtítulos/audio · [x] C8 cola Java
- [x] C9 Rust (comentarios y blancos)
- [x] Auditoría: ningún comentario de la lista negra de `plan.md` §3 sobrevive
- [ ] Reintroducir los punteros "por qué" (`SAFETY`, FGS, `Root = null`, BLE, AAPT2) que el barrido dejó fuera
- [ ] Ratio total ≤ 24 981 (−30 %, hito A por la vía barata)

### Fase 2 — Helpers transversales (S1, S3, S4, S6, S9–S13)

- [x] `NativeLibraries.ensureAsrLoaded()` (16 `System.loadLibrary` de las 8 superficies ASR unificados; `LocalLlmBridge` conserva su carga perezosa inyectable)
- [ ] `Notifications` + `UiNotify` (42 toasts unificados en `UiNotify`; faltan los 3 builders de FGS)
- [ ] `ThemePrefs.themedInflater()`
- [x] `bindOverlayViews()` (mata el bloque de 23 líneas duplicado)
- [ ] `safely()` + narrowing de `catch (Throwable)` (104 sitios; 45 en overlay)
- [x] `MainActivity.postToUi()` (6 copias del patrón `sActiveInstance` + guards unificadas, −23 líneas)
- [x] `MarkerStore` (tabla de markers) + test de lista literal (13 nombres; `pp_api_key` sigue en `SecureCredentialStore`)
- [ ] Gate: **hito A** (≤ 22 600) y bucket K 100 %

### Fase 3 — Métodos-dios Java (S2, S5, S6, S16)

- [x] `reapplyTheme` 242 → ~60 (re-derivar, no guardar estado) — hoy 51
- [x] `onCreateInputView` 293 → ~80 (4 métodos) — hoy 15
- [x] `startDebugModelDownload` 206 → ~80 — hoy 21
- [x] `PostProcessSettingsActivity` 146 · `SettingsManager` 124 · `TranscribeFileActivity` 195 · `MainActivity` 175
- [ ] Gate: **hito B** (≤ 19 400) y `lintDebug` sin supresiones nuevas

### Fase 4 — Rust (S14, S15)

- [ ] `crates/aura-core` + `crates/aura-llm` primero
- [ ] `src/engine.rs`, `src/subtitle.rs`, `src/voice_session.rs`, `src/recog_service.rs`
- [ ] `// SAFETY:` donde falte en cada `unsafe` tocado
- [ ] Gate: `cargo fmt --check` local + CI `cargo test`/`clippy` + JNI parity = 37

### Fase 5 — God classes y layouts (S7, S8, S17)

- [x] `OverlayWindowGeometry` · `OverlaySnoozeController` · `OverlayDelivery`
- [x] `OverlayTheming` · `OverlayGestures` · `OverlayNotifications` · `OverlaySessionController`
- [x] `Notifications` (canales y builders de los dos FGS)
- [ ] Evaluar S8 (estado derivado); si no hay tabla de verdad idéntica, se documenta y se deja
- [ ] Layouts: estilos repetidos a `styles.xml` (2 662 → ~2 450), sin tocar `strings.xml`
- [ ] Gate: **hito C** o informe de suelo con razones por archivo

### Fase 6 — Cierre

- [ ] Auditoría de smells de `plan.md` §4: cada S cerrado o justificado
- [ ] Auditoría de comentarios de `plan.md` §3
- [ ] Flota nueva = única flota; bucket T 100 %; cero ediciones de tests
- [ ] 8 gates Python + self-tests verdes
- [ ] CI verde (debug + release validation)
- [ ] Device smoke arm64 completo
- [ ] `AGENTS.md` §7 actualizado · `CHANGELOG.md` con una entrada

---

## 3. Presupuesto por archivo

Objetivos **provisionales**, distribuidos proporcionalmente al baseline dentro de
cada clúster de `plan.md` §2.2. La fase 0 los refina con la fórmula de §6 y los
congela; a partir de ahí solo cambian las columnas `Actual` y `Estado`.

Leyenda de estado: `—` sin empezar · `C` comentarios limpios · `R` refactor en
curso · `OK` en objetivo · `SUELO` en su mínimo justificado · `FIJO` intocable.

| Clúster | Archivo | Base | Objetivo | Δ | Actual | Estado |
|---|---|---:|---:|---:|---:|---|
| C1 | `FloatingOverlayService.java` | 3729 | 1750 | −1979 |  2294 | R |
| C2 | `FloatingDictationAccessibilityService.java` | 1158 | 500 | −658 | 772 | R |
| C3 | `RustInputMethodService.java` | 1226 | 600 | −626 |  997 | R |
| C4 | `SettingsManager.java` | 1324 | 623 | −701 |  758 | R |
| C4 | `SecureCredentialStore.java` | 417 | 196 | −221 |  166 | OK |
| C4 | `CredentialMigration.java` | 414 | 195 | −219 |  185 | OK |
| C4 | `MarkerFileHelper.java` | 289 | 136 | −153 | 193 | R |
| C5 | `PostProcessor.java` | 1382 | 654 | −728 |  875 | R |
| C5 | `PostProcessSettingsActivity.java` | 1335 | 630 | −705 |  1086 | R |
| C5 | `LocalLlmModelStore.java` | 399 | 188 | −211 | 188 | OK |
| C5 | `LocalLlmBridge.java` | 291 | 137 | −154 | 204 | R |
| C5 | `PromptProfiles.java` | 203 | 96 | −107 | 95 | OK |
| C5 | `AppProfileRules.java` | 202 | 95 | −107 |  104 | SUELO (déficit 11) |
| C6 | `MainActivity.java` | 1187 | 550 | −637 |  962 | R |
| C6 | `ModelsActivity.java` | 761 | 353 | −408 |  583 | R |
| C6 | `TranscribeFileActivity.java` | 752 | 349 | −403 |  569 | R |
| C6 | `RecognizeActivity.java` | 369 | 171 | −198 |  298 | R |
| C6 | `LiveSubtitleActivity.java` | 275 | 127 | −148 |  212 | R |
| C7 | `LiveSubtitleService.java` | 1280 | 604 | −676 |  924 | R |
| C7 | `AudioDeviceManager.java` | 699 | 329 | −370 |  537 | R |
| C7 | `SubtitleDisplayStabilizer.java` | 346 | 163 | −183 |  156 | OK |
| C7 | `VoiceRecognitionService.java` | 295 | 139 | −156 |  231 | R |
| C7 | `OnDeviceSubtitleTranslator.java` | 283 | 133 | −150 |  244 | — |
| C7 | `SourceLanguageResolver.java` | 268 | 126 | −142 | 119 | OK |
| C7 | `AudioRecordBridge.java` | 213 | 100 | −113 | 164 | SUELO |
| C7 | `SubtitleContextWindow.java` | 168 | 79 | −89 | 79 | OK |
| C7 | `AudioRoutingPolicy.java` | 164 | 77 | −87 |  64 | — |
| C8 | `NeuroSymbolicHarness.java` | 857 | 755 | −102 |  599 | OK |
| C8 | `CorrectionLearner.java` | 503 | 243 | −260 |  322 | SUELO (déficit 81) |
| C8 | `ModelImportHelper.java` | 187 | 90 | −97 | 89 | OK |
| C8 | `App.java` | 178 | 86 | −92 |  94 | R |
| C8 | `CustomWordsActivity.java` | 157 | 76 | −81 |  115 | R |
| C8 | `DeviceMemoryPolicy.java` | 155 | 75 | −80 |  66 | OK |
| C8 | `CredentialRead.java` | 147 | 71 | −76 | | — |
| C8 | `BoundedSourceCopy.java` | 127 | 61 | −66 | 56 | R |
| C8 | `DictationContext.java` | 125 | 60 | −65 | 60 | OK |
| C8 | `CredentialOperations.java` | 123 | 60 | −63 | 57 | R |
| C8 | `WaveformView.java` | 121 | 60 | −61 |  92 | — |
| C8 | `OverlayPillPolicy.java` | 112 | 60 | −52 |  49 | — |
| C8 | `AudioFocusPauser.java` | 110 | 60 | −50 |  70 | R |
| C8 | `FileAudioChunks.java` | 103 | 60 | −43 |  50 | — |
| C8 | `LocalePrefs.java` | 103 | 60 | −43 |  77 | — |
| C8 | `MicLevelView.java` | 103 | 60 | −43 |  87 | — |
| C8 | `OverlayAnchorPolicy.java` | 100 | 60 | −40 |  41 | — |
| C8 | `AccessibilityDisclosureActivity.java` | 92 | 60 | −32 |  48 | R |
| C8 | `ApiKeyRead.java` | 88 | 60 | −28 | | — |
| C8 | `InputFieldHeuristic.java` | 85 | 60 | −25 | | — |
| C8 | `ModelAvailability.java` | 85 | 60 | −25 | | — |
| C8 | `SubtitleTranslationTargets.java` | 80 | 60 | −20 | | — |
| C8 | `AndroidCredentialKeyProvider.java` | 74 | 60 | −14 |  46 | — |
| C8 | `OverlayScopePolicy.java` | 74 | 60 | −14 | | — |
| C8 | `SubtitlePrefs.java` | 72 | 60 | −12 | | — |
| C8 | `ThemePrefs.java` | 71 | 60 | −11 | | — |
| C8 | `FileSha256.java` | 55 | 60 | −-5 |  40 | — |
| C8 | `AsrEngineBridge.java` | 52 | 60 | −-8 |  31 | — |
| C8 | `DeviceStorage.java` | 50 | 60 | −-10 | | — |
| C8 | `SubtitleTranslator.java` | 50 | 60 | −-10 | | — |
| C8 | `SubtitleAudioLoop.java` | 44 | 60 | −-16 |  15 | — |
| C8 | `DictationSessionLimit.java` | 38 | 60 | −-22 | | — |
| C8 | `NativeSessionPolicy.java` | 32 | 60 | −-28 |  12 | — |
| **C9** | **Rust (26 archivos)** | **8526** | **4950** | **−3576** | | — |
| C9 | `src/subtitle.rs` | 1467 | 738 | −729 | | — |
| C9 | `src/engine.rs` | 1217 | 707 | −510 | | — |
| C9 | `src/voice_session.rs` | 845 | 491 | −354 | | — |
| C9 | `src/recog_service.rs` | 773 | 449 | −324 | | — |
| C9 | `crates/aura-core/src/corrector.rs` | 567 | 329 | −238 | | — |
| C9 | `crates/aura-llm/src/engine.rs` | 427 | 248 | −179 | | — |
| C9 | `src/assets.rs` | 426 | 247 | −179 | | — |
| C9 | `src/corrector.rs` | 322 | 187 | −135 | | — |
| C9 | `crates/aura-core/src/context.rs` | 270 | 157 | −113 | | — |
| C9 | `crates/aura-core/tests/adversarial_suite.rs` | 265 | 154 | −111 | | — |
| C9 | `crates/aura-core/src/phonetic.rs` | 257 | 149 | −108 | | — |
| C9 | `src/jni_util.rs` | 237 | 138 | −99 | | — |
| C9 | `src/transcribe_file.rs` | 233 | 135 | −98 | | — |
| C9 | `src/audio.rs` | 227 | 132 | −95 | | — |
| C9 | `crates/aura-llm/src/lib.rs` | 213 | 124 | −89 | | — |
| C9 | `crates/aura-llm/src/sanitize.rs` | 210 | 122 | −88 | | — |
| C9 | `crates/aura-core/tests/negative_suite.rs` | 97 | 56 | −41 | | — |
| C9 | `src/floating.rs` | 86 | 50 | −36 | | — |
| C9 | `src/ime.rs` | 83 | 48 | −35 | | — |
| C9 | `crates/aura-core/src/bigram.rs` | 78 | 45 | −33 | | — |
| C9 | `src/recognize.rs` | 76 | 44 | −32 | | — |
| C9 | `crates/aura-core/src/lib.rs` | 50 | 40 | −10 | | — |
| C9 | `crates/aura-llm/build.rs` | 33 | 40 | −-7 | | — |
| C9 | `src/main_activity.rs` | 27 | 40 | −-13 | | — |
| C9 | `src/models.rs` | 26 | 40 | −-14 | | — |
| C9 | `src/lib.rs` | 14 | 40 | −-26 | | — |
| | **TOTAL** | **32308** | **16150** | **−16158** | | |

**Suma de objetivos:** 16 150 líneas (umbral 16 154).

**Costuras nuevas (fuera del baseline de 86 filas):** `TextFieldSelection` (45 líneas), `OverlayWindowGeometry` (36), `NativeLibraries` (24), `MarkerStore` (44), `UiNotify` (25), `SubtitleTextMetrics` (34), `SubtitleTranslationQueue` (48), `CaptionSegmentBuffer` (42), `OverlaySnoozeController` (51), `OverlayDelivery` (46), `SubtitlePartialPolicy` (24), `HttpErrorText` (35), `CredentialRedaction` (18), `ProviderEndpoint` (29), `PromptTemplate` (58), `CommittedTranscript` (30), `CaptionWindow` (28), `OverlayGestures` (29), `OverlayNotifications` (14), `OverlayTheming` (35), `OverlaySessionController` (54) y `Notifications` (55) nacen en la fase T/2 como seams exigidos por `plan.md` §13. Los cuerpos antiguos ya desaparecieron de los servicios (los dos primeros), de las 8 superficies ASR (el tercero), de la tabla de constantes de `SettingsManager` (el cuarto) y de los 42 `Toast.makeText` (el quinto), que ahora delegan en ellos; la fase 5 los reutiliza en lugar de duplicar la lógica.

---

## 4. Flota de tests

La flota de este programa **es la flota final**: los tests describen el estado
refactorizado y correcto, no el actual. Los 47 archivos heredados son material de
partida y se sustituyen clúster a clúster (T3) hasta `0/47`.

### 4.1 Buckets

| Bucket | Ubicación | Qué es | Gate |
|---|---|---|---|
| K — contrato vivo | `app/src/test/java/dev/notune/transcribe/` | La flota final ya verde (políticas puras, prompts, corrector, credenciales, chunking…) | 100 % verde, siempre |
| T — objetivo | `tests/pending/java/dev/notune/transcribe/` | La flota final todavía en rojo (seams que la fase 2/5 aún no ha creado) | `PASS x/y`, `y` fijo |
| G — proceso | `scripts/` | Gates legales/CI, no son tests de la app | 8 gates + self-tests |

### 4.2 Mapa `viejo → nuevo` (T3)

`Líneas` es el tamaño **actual** del archivo (heredado, o ya sustituido por la
flota final). Un archivo heredado **no se borra** hasta que su fila tenga destino
y ese destino esté escrito y verde.

| # | Archivo viejo | Líneas | Destino | Estado |
|---|---|---:|---|---|
| # | Archivo viejo | Líneas | Destino | Estado |
|---|---|---:|---|---|
| 1 | `PostProcessorTest.java` | 1841 | por asignar (T0) | pendiente |
| 2 | `CredentialOperationsTest.java` | 898 | por asignar (T0) | pendiente |
| 3 | `CredentialMigrationTest.java` | 888 | por asignar (T0) | pendiente |
| 4 | `SecureCredentialStoreTest.java` | 697 | por asignar (T0) | pendiente |
| 5 | `SessionIdVisibilityTest.java` | 394 | — | eliminado 2026-12-05: guard estructural por reflexión (D17) |
| 6 | `AudioRoutingPolicyTest.java` | 201 | **K** | sustituido 2026-12-05 (201 líneas) |
| 7 | `PostProcessConfigurationGuardTest.java` | 283 | por asignar (T0) | pendiente |
| 8 | `BoundedSourceCopyTest.java` | 173 | **K** | sustituido 2026-12-05 (173 líneas) |
| 9 | `FileAudioChunksTest.java` | 152 | **K** | sustituido 2026-12-05 (152 líneas) |
| 10 | `SourceLanguageResolverTest.java` | 117 | **K** | sustituido 2026-12-05 (117 líneas) |
| 11 | `AudioRecordBridgeTest.java` | 243 | por asignar (T0) | pendiente |
| 12 | `SubtitleDisplayStabilizerTest.java` | 156 | **K** | sustituido 2026-12-05 (156 líneas) |
| 13 | `NeuroSymbolicHarnessTest.java` | 184 | **K** | sustituido 2026-12-05 (184 líneas) |
| 14 | `FloatingOverlayTest.java` | 224 | por asignar (T0) | pendiente |
| 15 | `CorrectionLearnerTest.java` | 180 | **K** | sustituido 2026-12-05 (180 líneas) |
| 16 | `PromptProfilesTest.java` | 184 | **K** | sustituido 2026-12-05 (184 líneas) |
| 17 | `SubtitleAudioLoopTest.java` | 62 | **K** | sustituido 2026-12-05 (62 líneas; sin guards de código fuente, D14) |
| 18 | `ModelImportHelperTest.java` | 161 | **K** | sustituido 2026-12-05 (161 líneas) |
| 19 | `CallRegistryTest.java` | 122 | **K** | sustituido 2026-12-05 (122 líneas, fake `Call`) |
| 20 | `AppProfileRulesTest.java` | 161 | **K** | sustituido 2026-12-05 (161 líneas) |
| 21 | `LocalLlmModelStoreTest.java` | 156 | **K** | sustituido 2026-12-05 (156 líneas, sin `@Rule`) |
| 22 | `CredentialReadTest.java` | 149 | **K** | sustituido 2026-12-05 (149 líneas, 10 casos verdes) |
| 23 | `AccessibilityInsertionTest.java` | 147 | por asignar (T0) | pendiente |
| 24 | `ModelAvailabilityTest.java` | 89 | **K** | sustituido 2026-12-05 (89 líneas) |
| 25 | `SubtitleTranslationPipelineTest.java` | 144 | **K** | sustituido 2026-12-05 (144 líneas, 15 casos verdes) |
| 26 | `NativeSessionPolicyTest.java` | 46 | **K** | sustituido 2026-12-05 (46 líneas) |
| 27 | `StartupMigrationOrderingTest.java` | 138 | — | eliminado 2026-12-05: guard estructural de código fuente (D14/D17) |
| 28 | `MarkerFileHelperPersistenceTest.java` | 134 | #35 | fusionado en `MarkerFileHelperTest` 2026-12-05 |
| 29 | `AudioDeviceManagerTest.java` | 130 | por asignar (T0) | pendiente |
| 30 | `DictationContextTest.java` | 94 | **K** | sustituido 2026-12-05 (94 líneas) |
| 31 | `InputFieldHeuristicTest.java` | 81 | **K** | sustituido 2026-12-05 (81 líneas) |
| 32 | `OverlayScopePolicyTest.java` | 56 | **K** | sustituido 2026-12-05 (56 líneas) |
| 33 | `DeviceMemoryPolicyTest.java` | 118 | **K** | sustituido 2026-12-05 (118 líneas) |
| 34 | `OverlayPillPolicyTest.java` | 78 | **K** | sustituido 2026-12-05 (78 líneas) |
| 35 | `MarkerFileHelperTest.java` | 172 | **K** | sustituido 2026-12-05; absorbe #28 y #36 (172 líneas) |
| 36 | `MarkerAtomicityTest.java` | 104 | #35 | fusionado en `MarkerFileHelperTest` 2026-12-05 |
| 37 | `LocalLlmBridgeTest.java` | 90 | **K** | sustituido 2026-12-05 (90 líneas) |
| 38 | `OverlayAnchorPolicyTest.java` | 71 | **K** | sustituido 2026-12-05 (71 líneas) |
| 39 | `RecogServiceCallbackSafetyTest.java` | 93 | — | eliminado 2026-12-05: guard estructural de Rust (D14/D17) |
| 40 | `TranscribeFileCancellationTest.java` | 89 | — | eliminado 2026-12-05: guard de texto fuente (D14); el predicado vive en `PostProcessorTest` |
| 41 | `AuraTranscribeBrandingTest.java` | 79 | por asignar (T0) | pendiente |
| 42 | `SubtitlePrefsTest.java` | 55 | **K** | sustituido 2026-12-05 (55 líneas) |
| 43 | `DictationSessionLimitTest.java` | 42 | **K** | sustituido 2026-12-05 (42 líneas) |
| 44 | `SubtitleTranslationTargetsTest.java` | 58 | **K** | sustituido 2026-12-05 (58 líneas) |
| 45 | `FileSha256Test.java` | 41 | **K** | sustituido 2026-12-05 (41 líneas) |
| 46 | `ThemePrefsTest.java` | 50 | #35 | eliminado 2026-12-05: sólo repetía el round-trip de markers |
| 47 | `AsrEngineBridgeTest.java` | 21 | **K** | sustituido 2026-12-05 (21 líneas) |
| | **47 archivos** | **11176** | | |

### 4.3 Medición (copiar en cada checkpoint)

```
Producción:      ____  (objetivo ≤ 16 154)
K:               ____ % verde
T:               PASS __/__   (y constante)
Tests editados:  ____  (debe ser 0)
Viejos restantes:__/47
```

---

## 5. Registro de decisiones

| # | Decisión | Razón |
|---|---|---|
| D32 | `ProviderEndpoint` y `PromptTemplate` salen de `PostProcessor` con coste **+20 líneas netas** (clases 29 + 58, `PostProcessor` 1057 → 990) | `buildCompletionUrl` y el bloque de `/models` repetían la misma normalización (trim, colapsar `/` finales, añadir sufijo); `resolveEffectivePrompt` y `renderPromptTemplate` eran texto puro sobre `DictationContext`. `ProviderEndpoint` posee `resolve`/`chatCompletions`/`models` y `PromptTemplate` posee `select`/`render` con el mismo orden de ramas, el mismo `Matcher.quoteReplacement` y la misma regla de dejar intacto un placeholder desconocido. `NeuroSymbolicHarness.buildLocalPrompt` pasó a llamar `PromptTemplate.render` directamente porque `PostProcessor.renderPromptTemplate` desapareció. Tests primero (**10/10** y **14/14**, rojo por símbolo inexistente); `PostProcessorTest` y `NeuroSymbolicHarnessTest` siguen sin editarse |
| D33 | `CommittedTranscript` y `CaptionWindow` salen de `LiveSubtitleService` con coste **+43 líneas netas** (clases 30 + 28, servicio 970 → 955) | El servicio mezclaba el buffer de transcripción final con su recorte a 600 caracteres y el desplazamiento absoluto (`mCommittedText`/`mCommittedBase`/`MAX_COMMITTED_CHARS`), y repetía en los dos caminos de render el mismo cálculo de ventana (clamp, salto de espacios, índice del parcial, avance tras el recorte de líneas). `CommittedTranscript` posee `append`/`clear`/`text`/`length`/`base` con el mismo recorte y el mismo desplazamiento de `base`; `CaptionWindow` posee `clamp`/`skipSpaces`/`visibleStart`/`tailIndex`/`advance` con la misma semántica (el `tailIndex` sigue devolviendo −1 cuando el parcial queda fuera). Tests primero (**6/6** y **5/5**, rojo por símbolo inexistente). El host pasó a typechequear **todas** las clases Android en local (ver §7), así que el servicio ya no se toca a ciegas |
| D34 | `OverlayGestures` y `OverlayNotifications` salen de `FloatingOverlayService` con coste **+33 líneas netas** (clases 29 + 14, servicio 2734 → 2724) | El `ACTION_UP` del pill encadenaba cinco condiciones anidadas que deciden entre ocultar (snooze), hacer snap, abrir desde reposo o tratar el toque como tap de tarjeta, incluida la regla 1.0.7 de que una sesión que terminó durante el gesto no debe abrir otra; y el slop de arrastre era un `10` literal repetido. `OverlayGestures` posee `startsDrag` (`DRAG_SLOP`), `onRelease` (enum `Release`, mismo orden de prioridad) y `dragOriginX` (origen al arrastrar desde reposo). `OverlayNotifications` posee el texto del cuerpo (oculto vs activo) y la acción «Mostrar» solo en snooze, que es lo que exige la notificación honesta. Tests primero (**7/7** y **3/3**, rojo por símbolo inexistente); `FloatingOverlayServiceTest`/`FloatingOverlayTest` sin editar |
| D35 | `OverlayTheming` sale de `FloatingOverlayService` con coste **+27 líneas netas** (clase 35, servicio 2724 → 2716) | Cinco ternarios repartidos por `applyWindowBlur` y `applyOverlayIconTints` elegían el token de tema según el estado (con blur, grabando, Bluetooth) y las dos constantes de alfa vivían junto a las de layout. `OverlayTheming` posee `cardSurfaceAlpha` (con las constantes 184/224), `bubbleIconRes`, `waveColorAttr`, `recordCircleAttr` y `micIconAttr`; el servicio solo aplica el token. Test primero (**6/6**, rojo por símbolo inexistente); las aserciones usan los `R.attr` de appcompat/Material, así que el test necesita el `R.jar` de librerías en el classpath (Gradle lo pone; el harness local también) |
| D36 | `OverlaySessionController` sale de `FloatingOverlayService` con coste **+43 líneas netas** (clase 54, servicio 2716 → 2705) | Los cuatro campos `mIsRecording`/`mResultPending`/`mHoldRecording`/`mCurrentSessionId` formaban tres estados de verdad exclusivos (grabando, resultado en vuelo, reposo) más el contador de generación, y las transiciones estaban repartidas por 40 usos. La clase posee las tres transiciones (`start`/`stop`/`reset`), la guarda de "no empezar sobre un resultado pendiente", el id por sesión (`start` lo incrementa, `invalidate` lo avanza sin cambiar estado) y el hold que solo se consume una vez (`finishHold`). Test primero (**9/9**, rojo por símbolo inexistente), con el caso explícito de que un hold ya cerrado no puede parar una sesión ajena |
| D38 | `ModelDownloadProgress` (21) y `OverlayBubblePosition` (32) se crean con **coste neto** aunque la fase 3 busca reducir | La regla del usuario es que lo que no tenga test se escriba primero para poder verificarlo después. La descarga de modelo y el recorte de `floating_bubble_pos` eran lógica pura sin cobertura: ambas nacen con test congelado en `tests/pending/` (**8/8** y **7/7**) y se promocionan con `git mv`. El coste medido es actividad 995 → 1004 (+9) y overlay 2641 → 2631 (−10) más 53 líneas de clases, que se restarán del avance y se compensarán en la fase 5 |
| D37 | `Notifications` se crea pese a medir **+11 líneas netas** (clase 55, overlay 2705 → 2666, subtítulos 955 → 949), revirtiendo D21 | D21 lo descartó con +8 porque solo unificaba los canales; la directriz actual del usuario es cerrar **todas** las costuras nombradas en `plan.md` §13 antes de seguir con la fase 3, porque el typecheck local ya permite tocar Android sin CI. La clase posee el canal común (overlay con descripción, subtítulos sin ella), el `PendingIntent` de servicio, el builder *ongoing* y el aviso de error; los dos servicios solo aportan textos, iconos y acciones. Sin test JVM (necesita `Context`, mismo criterio que D19): lo cubren el typecheck completo y la compilación de CI |
| D39 | El harness local de typecheck vive en `$TMPDIR/opencode/tc/` y no se commitea | `/tmp` no es escribible en Termux y se borra entre sesiones; el coste de rehacerlo (jars del caché de Gradle + `R.java` generada de los símbolos usados + stubs de `R.attr` de librería + `BuildConfig`) está documentado en `plan.md` §8. Con él se typechequean las 92 fuentes Android en minutos y se puede tocar la fase 5 sin device. |
| D40 | Los barridos mecánicos (bloques de una sentencia a una línea, imports muertos) se agrupan en un commit | `plan.md` §10 permite agrupar la fase 1 por clúster y estos barridos son la misma clase de cambio sin semántica: mismo orden, mismas condiciones, sin declaraciones intermedias. Cada pasada se verifica con el typecheck completo antes de commitear. |
| D1 | El bucket T vive fuera de Gradle (`tests/pending/` + `run.sh`) | Un rojo deliberado en `app/src/test` rompería `testDebugUnitTest` y con él la verificación del build debug en CI; el termómetro se ejecuta aparte y se promociona archivo por archivo |
| D2 | Rust baja −42 % y Java −53 % | El código `unsafe`/JNI tiene invariantes de memoria; forzar −53 % ahí sería irresponsable |
| D3 | `plan.md`/`progress.md` en minúsculas conviven con `PLAN.md`/`PROGRESS.md` | El usuario pidió esos nombres; los de mayúsculas son el registro histórico de la 1.0.7 y no se renombran (rompería referencias del equipo) |
| D4 | No se borra ninguna feature | `NeuroSymbolicHarness` (857 líneas) y `CorrectionLearner` (503) están cableadas y testeadas; borrar código para llegar a la métrica sería falsear el resultado |
| D5 | Se conservan los `catch (Throwable)` de arranque (FGS, `addView`) y los 4 `expect()` de Rust | Evitan crash-loop y están en `build.rs`/tests; son contrato, no smell |
| D6 | Se retienen ~900 líneas de comentario | Licencias, `// SAFETY:`, justificación de supresiones y workarounds de plataforma (`plan.md` §3) |
| D7 | Rama propia `refactor/1.0.8-slim` | Aísla el programa del trabajo de features en `feat/v1.0.8` y permite revertir por fase |
| D8 | Un solo PR al final, sin release ni tag | El programa no publica; el dispositivo se prueba con el APK de CI |
| D9 | `scripts/**` y `.github/**` no se tocan | Son gates legales/CI; modificarlos invalidaría la verificación |
| D10 | `res/values*/strings.xml` no se toca | 8 locales completos son feature verificada por gate |
| D11 | La flota vieja no se borra en bloque al principio: se borra por clúster, en cuanto su comportamiento vive en K o T (T3, cerrado como gate de Fase 2) | Borrar las 11 176 líneas el día 1 dejaría el refactor sin red de seguridad y sin forma de distinguir "roto por mí" de "rojo esperado". El estado final es el pedido: una sola flota nueva y cero archivos viejos |
| D12 | El bucket K debe estar verde con el código **sin tocar** antes de empezar la Fase 1 | Si K falla hoy, la aserción se extrajo mal; corregirla entonces sí es legítimo (aún no está congelada, no se ha promocionado nada) |
| D13 | El bucket T vive en `tests/pending/`, no en `tests/target/` | `**/target/` está en `.gitignore` (salida de Cargo); `pending` describe además su estado real |
| D14 | Se elimina el test de "wiring" que lee el código fuente con expresiones regulares | No prueba comportamiento y ata la flota a nombres de variables (`mIsRecording`), que la fase 5 va a cambiar; la tabla de decisión que lo motivaba sí está cubierta |
| D15 | La selección de texto del servicio de accesibilidad pasa al bucket T como `TextFieldSelection` | Hoy vive en un `static` de un servicio Android; la flota no puede instanciar Android y el refactor debe extraerlo a una costura pura, así que el test se escribe contra la costura final |
| D16 | Los tests nuevos agrupan casos de una misma tabla de verdad en un solo método | Un método por fila multiplica el ruido sin añadir diagnóstico (el `assertEquals` ya muestra esperado/real). El contrato exige cubrir el caso, no un método por caso |
| D17 | D14 se extiende a la reflexión estructural: caen los guards que leen `LiveSubtitleService.java` y el que comprueba `volatile` por reflexión | `plan.md` §13 prohíbe reflexión y nombres de miembros privados; la volatilidad es del compilador, no un comportamiento observable en JVM |
| D18 | `TextFieldSelection.extract` fija dos reglas que el test congelado exige: `fullText == null` ⇒ `DictationContext.EMPTY`, y los límites fuera de rango se recortan a `[0, len]` en vez de caer al texto completo | El test es el contrato; la producción nunca pasa `null` (convierte antes a `""`) y las selecciones reales de `AccessibilityNodeInfo` están en rango o son `-1`, así que el recorte solo mejora un caso degenerado sin cambiar el camino normal |
| D19 | `NativeLibraries` no recibe test JVM: su contrato es el orden `c++_shared → android_transcribe_app → markNativeLoaded()` y el `try/catch (Throwable)` | `plan.md` §13 prohíbe mockear JNI y el comportamiento solo se observa cargando las `.so` reales; lo cubre el build nativo de `debug_telegram` (que enlaza y ejecuta el APK) más la compilación de CI. Un test con loader inyectable sería metaprogramación para ocultar la ausencia de prueba real |
| D20 | `MarkerStore` posee los **13** markers de `SettingsManager`; `pp_api_key` sigue en `SecureCredentialStore` | Los nombres son contrato con Rust y se copiaron literalmente, congelados por test. `pp_api_key` pertenece al store de credenciales: incluirlo crearía una dependencia inversa `SecureCredentialStore → MarkerStore` sin ganancia |
| D21 | El helper de canales `Notifications` se midió en **+8 líneas** y se descartó; `themedInflater` se aplaza (el IME añade `DynamicColors`, el overlay no, y sale ~+2) | El programa reduce líneas: un helper de 3 usos que engorda el total no entra. `postToUi` sí fue rentable (−23) porque colapsa 6 bloques de 8 líneas. Los siguientes recortes reales están en compactar clases puras o en la fase 5, no en envoltorios de 1:1 |
| D22 | `CorrectionLearner` baja 420 → 324 (−96) y se marca `SUELO`; el déficit de 81 líneas frente al objetivo 243 se redistribuye | El resto es algoritmo puro y contrato de la flota K (9 casos): `extractSingleWordCorrection`, validación, folding/Levenshtein y `ObservationWindow` con sus tiempos. Comprimirlo más exigiría fusionar ramas o borrar el `toString` probado, y la §6 fase 6 manda revertir lo ilegible |
| D23 | `AppProfileRules` baja 146 → 106 (−40) y se marca `SUELO`; el déficit de 11 líneas frente al objetivo 95 se redistribuye | Quedan guardas de validación, IO atómica y el contrato de la flota K (6 casos). Comprimir más obligaría a borrar `isValidProfileId` (API pública aunque sin usos externos) o a eliminar la separación entre métodos, y la §6 fase 6 manda revertir lo ilegible |
| D24 | Se amplía la flota con tests nuevos en `tests/pending/` y promoción por `git mv` (directriz del usuario); primer caso: `RecognitionSessionPolicy`, extraída de `VoiceRecognitionService` | La flota heredada sigue congelada: no se edita ningún test existente. `VoiceRecognitionService` es Android + JNI y no se puede instanciar en JVM, así que se extrae su política pura (sesión, partials, texto preferido) y se prueba (`RecognitionSessionPolicyTest`, 5 casos) antes de promoverla. Cuesta +13 líneas de producción netas (política 15, servicio −2), asumido a cambio de cobertura |
| D25 | `SubtitleTranslationQueue` se extrae de `LiveSubtitleService`, aunque cuesta **+30 líneas netas** (seam 48, servicio 1025 → 1007) | Es lógica central no cubierta (cap 8, single-flight, generación de invalidación, FIFO) y el usuario pidió aumentar la cobertura de lo que se debe tocar. Se escribió el test primero (`SubtitleTranslationQueueTest`, 5 casos, rojo por `cannot find symbol`) y se conserva la equivalencia exacta: `reset` = generación++, vaciar, `busy=false`; `finish` = `busy=false`, eliminar, devolver `isCurrent`. El coste se asume y se resta del avance |
| D26 | `CaptionSegmentBuffer` se extrae de `LiveSubtitleService` y el coste es **+4 líneas netas** (seam 42, servicio 1007 → 969) | Es el buffer acotado de segmentos con la ventana de visualización: cap 24, recorte que desplaza `windowStart` y `clear`. Vivía mezclado con el render (un `ArrayDeque` + `mTranslatedWindowStart` + un `trim` privado) sin cobertura JVM. Se escribió el test primero (**7/7**, rojo por `cannot find symbol`) y el servicio delega sin cambiar la composición exacta del texto (cada segmento seguido de un espacio) ni el orden de limpieza |
| D31 | `CredentialRedaction` sale de `PostProcessor.extractProviderErrorMessage` con coste **+2 líneas netas** (clase 18) | Mantiene literal el orden de la cadena: colapsar espacios + `trim`, `bearer <token>` → `Bearer [redacted]`, `sk-…` → `[redacted]`, y truncado a 180 con `…`. La normalización vivía tras el parseo JSON (`org.json`, no disponible en JVM puro), así que el parseo se queda en `PostProcessor` y solo el texto viaja a la clase pura. Test primero (**6/6**, rojo por símbolo inexistente); el caso `providerErrorMessageRedactsCredentialLikeValues` de `PostProcessorTest` sigue en verde sin editarse |
| D30 | `HttpErrorText` sale de `PostProcessor.describeHttpError` con coste **+21 líneas netas** (clase 35, `PostProcessor` 1087 → 1057) | El `switch` de códigos (400/401/403/404/408/429/resto), el prefijo `API Error <code>: ` y el `": " + detail` condicional eran texto puro sin cobertura directa. Se escribió el test primero (**9/9**, rojo por símbolo inexistente) y el resultado es idéntico byte a byte, incluido que un `detail` vacío no añade separador |
| D29 | `SubtitlePartialPolicy` sustituye el ternario de debounce de `LiveSubtitleService` con coste **+25 líneas netas** (política 24, servicio 969 → 970) | El servicio tenía tres ramas encadenadas (ocupado, dentro del debounce, traducir) y el cálculo `380 - (now - last)` inline. La política expone `decide(busy, sinceLast)` y `deferDelayMs` con `DEBOUNCE_MS = 380`; se escribió el test primero (**4/4**, rojo por tipo inexistente) y el orden de las ramas y el delay se conservan exactos (sin recortar a 0 cuando el reloj retrocede) |
| D28 | `OverlayDelivery` centraliza la semántica INSERTED/COPIED/FAILED con coste **+39 líneas netas** (seam 46, overlay 2733 → 2734, accesibilidad 815 → 807) | El enum `Delivery` vivía en `FloatingDictationAccessibilityService` y el overlay repetía ternarios `COPIED ? copied : ready` y comprobaciones `== INSERTED`. Ahora `OverlayDelivery` posee `Kind`/`Status`/`Action`, `statusFor`, `landed`, `offersInsert` y `afterAttempt` (confirmar, quedarse en la tarjeta o caer a la pill), y el overlay traduce a recursos en un solo helper. Test primero (**8/8**, rojo por tipo inexistente); comportamiento idéntico, incluido que un texto entregado ya no ofrece Insert |
| D27 | `OverlaySnoozeController` se extrae de `FloatingOverlayService` con coste **+45 líneas netas** (controlador 51, servicio 2739 → 2733) | `plan.md` §13 lo nombra como colaborador del overlay y el snooze no tenía cobertura JVM. El controlador posee el estado, el marker `floating_snoozed` y la programación de la vuelta (storage y scheduler inyectados); el servicio conserva los efectos de UI (cancelar sesión, colapsar, notificar). Se escribió el test primero (**8/8**, rojo por tipo inexistente) y el orden se mantiene idéntico: marcar → escribir → programar; al salir, desmarcar → cancelar → borrar |

---

## 6. Registro de verificación

| Fecha | Commit | Comprobación | Resultado |
|---|---|---|---|
| 2026-12-05 | — | Medición de baseline (`plan.md` §1.3) | Java 23 782 + Rust 8 526 = 32 308 |
| 2026-12-05 | — | Inventario de smells (`plan.md` §4) | 17 smells con evidencia; 0 miembros muertos |
| 2026-12-05 | — | Flota de tests actual inventariada | 47 archivos / 11 176 líneas |
| 2026-12-05 | `06c9f35` | gates ligeros sobre los documentos nuevos | `check_repo_hygiene`, `check_translations`, `check_jni_parity` (37), `check_license_docs`, `check_release_notes`, `check_release_workflow`: los 6 PASS |
| 2026-12-05 | `8809148` | Flota final, primera tanda (C1 políticas + límite de sesión) | `javac` + shim JUnit: **38/38 verdes**; 527 → 328 líneas de test (−38 %) |
| 2026-12-05 | `d733a56` | Flota final, tanda C7 (resolución de idioma, estabilizador, chunks, routing) | `javac` + shim JUnit: **54/54 verdes**; 1103 → 500 líneas |
| 2026-12-05 | `5dd6381` | Flota final, tanda C5/C8 (memoria, sesión nativa, contexto de dictado) | `javac` + shim JUnit: **19/19 verdes** |
| 2026-12-05 | en curso | Flota final, tanda C5 (prompt profiles + reglas por app) | `javac` + shim JUnit: **21/21 verdes**; 387 → 345 líneas |
| 2026-12-05 | `HEAD` | Fase 2: extracción de `bindOverlayViews()` | 47 → 24 `findViewById` en `FloatingOverlayService` (−21 líneas); sin compilar en este host |
| 2026-12-05 | `HEAD` | Fase 1 Rust: comentarios y blancos fuera de 24 archivos | Rust 8 526 → 7 471; `cargo fmt --all -- --check` PASS (parse OK) |
| 2026-12-05 | `HEAD` | Fase 1 Java: comentarios y blancos fuera de los 60 archivos | Java 23 782 → 18 128 (−5 654); `javac` K **198/198**; 6 gates PASS; JNI 37 |
| 2026-12-05 | en curso | Flota final C5/C6 (LLM bridge, model probe) | `javac` + shim: **8/8** verdes; 248 → 179 líneas |
| 2026-12-05 | en curso | Flota final C4/C8 (markers, prefs, bridge) | `javac` + shim: **9/9** verdes; 5 archivos viejos retirados (2 fusionados, 3 guards) |
| 2026-12-05 | en curso | Flota final C8/C5 (learner, import, LLM store) | `javac` + shim: **19/19** verdes; 649 → 497 líneas |
| 2026-12-05 | en curso | Flota final C8/C7 (sha256, targets, copy, audio loop) | `javac` + shim: **7/7** y **9/9** verdes; 596 → 334 líneas |
| 2026-12-05 | en curso | Flota final C8 (harness + registry) | `javac` + shim: **10/10** y **4/4** verdes; 411 → 306 líneas |
| 2026-12-05 | en curso | Bucket T abierto (`TextFieldSelectionTest`) | `run.sh`: `TARGET SKIPPED 0/1`; el test falla al compilar contra el tipo inexistente, que es el rojo buscado |
| 2026-12-05 | `8c6dc4e` | Flota final C8/C7 (lectura de credenciales, pipeline de traducción) | `javac` + shim: **10/10** y **15/15** verdes; 2 guards estructurales retirados (D14/D17) |
| 2026-12-05 | `8c6dc4e` | Limpieza de miembros privados muertos (`isCjk`, 3 `TAG` sin uso) | Producción Java −6 líneas; sin cambio de comportamiento |
| 2026-12-05 | en curso | Seam `TextFieldSelection` + promoción de `TextFieldSelectionTest` (T4) | `javac` + JUnit 4.13.2 real: **6/6** del seam y **75/75** del lote puro; `tests/pending/run.sh` → `TARGET PASS 0/0`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37 |
| 2026-12-05 | en curso | Seam `OverlayWindowGeometry` + promoción de `OverlayWindowGeometryTest` (T4) | `javac` + JUnit 4.13.2 real: **12/12** del seam y **87/87** del lote puro; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37 |
| 2026-12-05 | `be4f3aa`+`f118d07` | **CI real** `debug_telegram` run `47546281601` (PR #26) | **success**: `testDebugUnitTest`, lint, build nativo arm64, APK debug; valida ambos seams en hardware de CI |
| 2026-12-05 | `f118d07` | **CI real** `android_release` validation run `47546325102` (`validation_only=true`) | **success**: mismas comprobaciones de release sin publicar |
| 2026-12-05 | en curso | Fase 2 S10: `NativeLibraries.ensureAsrLoaded()` en las 8 superficies ASR | 16 `System.loadLibrary` → 2 en un helper; −64 líneas netas (8 archivos, 8→1 líneas por bloque); `javac` del helper PASS; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; **CI run `47547803925` success** |
| 2026-12-05 | en curso | Fase 2 S6: `MainActivity.postToUi()` sobre las 6 copias del patrón `sActiveInstance` | 6 bloques de 8 líneas → 6 llamadas (1-3 líneas); guards `isFinishing`/`isDestroyed` y `null` preservadas; −23 líneas; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; **CI run `47552768371` success** |
| 2026-12-05 | en curso | Fase 2 S12/S13 (parcial): `UiNotify` sobre los 42 `Toast.makeText` | 42 llamadas unificadas (`shortToast`/`longToast`, `int`/`CharSequence`); 9 imports de `Toast` retirados; −46 líneas netas con helper de 25; `javac` de `UiNotify` PASS; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; **CI run `47552768371` success** |
| 2026-12-05 | `1fc5f20` | Fase 2 S9: `MarkerStore` (tabla de 13 markers) + test congelado | Rojo verificado (`javac` sin el tipo) → verde: **2/2** con JUnit 4.13.2 real; test promocionado con `git mv`; `javac` de `MarkerStore` PASS; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; `SettingsManager` (842 líneas) referencia la tabla; **CI run `47547803925` success** |

Formato de cada fila nueva: `check_jni_parity` (37), `check_translations`,
`check_repo_hygiene`, `check_release_notes`, `check_license_docs`,
`check_release_workflow`, `test_check_*` (8), `javac` off-device,
`tests/pending/run.sh`, `gh run view <id>`.

---

## 7. Bloqueos y "no verificado"

- **Host:** Termux arm64 sin KVM. Prohibido `./gradlew`, `cargo build/check/test`
  (`AGENTS.md` §3). Solo gates ligeros + `javac` off-device + `cargo fmt --check`.
- **Gradle, lint, tests JVM y build nativo:** únicamente en GitHub Actions.
- **`javac` contra `android.jar`:** el host typechequea **todas** las clases Android. El
  harness `/tmp/tc.sh` (fuera del repo) compila las 77 fuentes contra
  `android-sdk/platforms/android-37.0/android.jar`, el `R.jar` completo de librerías
  (non-transitive R, `app/build/intermediates/compile_and_runtime_r_class_jar/`), los 113
  `classes.jar` de AAR y las dependencias planas del caché de Gradle (OkHttp 4.12,
  `org.json`, Kotlin, androidx), más un `R.java` generado desde `res/` por
  `/tmp/genR.py` porque los `R.jar` de `app/build` son de noviembre y no conocen los
  recursos 1.0.7. `aapt2` del host sí es nativo (paquete Debian, no x86_64) pero su
  versión no lee el `resources.arsc` de API 37, de ahí la `R` sintética. Límite: los
  valores de `R` son dummy, así que el typecheck caza tipos y nombres de recursos, no
  sus ids; eso lo valida CI. Sin ejecución en device ni tests JVM de Android.
- **Device:** nada visual ni de audio está verificado; hace falta un arm64 real
  para overlay (pill, spinner, paste, snooze, caret), IME, popup, subtítulos y
  transcripción de fichero.
- **Bucket T:** su rojo es esperado y no debe interpretarse como regresión.

---

## 8. Siguiente acción exacta

1. **Fase 3 cerrada** (todos los métodos > 60 partidos) y fase 5 en curso. Cola priorizada por hueco medido contra el objetivo de cada archivo (`progress.md` §4):
   - `FloatingOverlayService` 2283 → 1750 (−533): seguir extrayendo colaboradores cohesivos (apariencia de la píldora, anclaje al caret, animación); cada uno con su `Host` y typecheck del host.
   - `PostProcessSettingsActivity` 1073 → 630; `MainActivity` 964 → 550 (el subsistema de descarga de modelo debug es el bloque más aislable); `RustInputMethodService` 999 → 600.
   - `LiveSubtitleService` 925 → 604; `FloatingDictationAccessibilityService` 772 → 500; `PostProcessor` 877 → 654; `ModelsActivity` 598 → 353; `TranscribeFileActivity` 588 → 349; `AudioDeviceManager` 541 → 329.
   - Rust (fase 4, −2 550): solo se puede verificar `cargo fmt` en local; agrupar los cambios y validar en CI.
   Regla vigente: cada lógica pura sin cobertura nace con su test en `tests/pending/` (D38). Quedan **10 archivos heredados** de la flota vieja.
   (`PostProcessorTest`, los 3 de credenciales, `FloatingOverlayTest`,
   `AccessibilityInsertionTest`, `AudioRecordBridgeTest`, `AudioDeviceManagerTest`,
   `AuraTranscribeBrandingTest`) exigen Gradle/CI para sustitutos que instancian
   Android; `PostProcessConfigurationGuardTest` necesita el stub de `org.json`.
   Los seams puros se escriben primero en `tests/pending/` y se promocionan al quedar verdes.
2. Bucket T está **vacío** (`0/0`): el siguiente seam nuevo debe nacer con su test
   congelado en `tests/pending/` antes de tocar producción. Ya existen
   `TextFieldSelection` (extract/insert/caret), `OverlayWindowGeometry`,
   `NativeLibraries` (sin test JVM por D19; lo cubre el build nativo de CI),
   `MarkerStore` (tabla + test), `SubtitleTextMetrics`, `SubtitleTranslationQueue`,
   `CaptionSegmentBuffer`,    `OverlaySnoozeController`, `OverlayDelivery`,
   `SubtitlePartialPolicy`, `HttpErrorText`, `CredentialRedaction`, `ProviderEndpoint` y
   `PromptTemplate`, `CommittedTranscript`, `CaptionWindow`, `OverlayGestures`,
   `OverlayNotifications`, `OverlayTheming`, `OverlaySessionController` y
   `Notifications`. **Todas las costuras que nombra `plan.md` §13 están creadas y
   promocionadas**: la fase 3 sigue por `MainActivity.startDebugModelDownload`
   (S6) y los métodos > 60 de `LiveSubtitleService` (942, objetivo 604), con el
   host typechequeando las 77 fuentes Android (`/tmp/tc.sh`).
3. Los helpers de fase 2 ya rentables están hechos (`NativeLibraries`, `MarkerStore`, `UiNotify`, `postToUi`, `Notifications` por D37). `themedInflater` sigue aplazado por D21. Las clases puras compactadas son `CorrectionLearner` (324, `SUELO` por D22), `PromptProfiles` (95), `AppProfileRules` (106, `SUELO` por D23), `DeviceMemoryPolicy` (68) y `SourceLanguageResolver` (119, ≤ 126). Hechos `SubtitleDisplayStabilizer` (158), `SubtitleContextWindow` (79), `AudioRoutingPolicy` (72), `DictationContext` (60), `ModelImportHelper` (89), `LocalLlmModelStore` (188), `SecureCredentialStore` (174) y `CredentialMigration` (195). Las clases verificables en local contra su test K quedan cerradas. En fase 5 (CI-only) se compactó `AudioRecordBridge` (164, `SUELO`: concurrencia crítica y el test solo cubre RMS/idempotencia). Quedan `AudioDeviceManager` (564), `LiveSubtitleService` (969, objetivo 604), `VoiceRecognitionService` (235) y las clases-dios, más el Rust de fase 4. Las tres `Overlay*Policy` ya están por debajo de su objetivo y se marcarán `SUELO`.
4. Los refactors grandes ya se pueden typechequear en este host: `/tmp/tc.sh` compila
   las 77 fuentes Android (android.jar API 37, `R.jar` de librerías del caché de Gradle,
   `R.java` generada desde `res/`). Sigue sin haber ejecución en device ni tests JVM de
   Android, así que la verificación de comportamiento runtime sigue siendo de CI. Rust
   continúa fuera de este host (prohibido `cargo build/check/test`).
5. Reintroducir los comentarios "por qué" obligatorios antes del cierre.
| 2026-12-05 | en curso | Fase 2/3 S16: compactación de `CorrectionLearner` | 420 → 324 líneas (−96); `javac` + JUnit 4.13.2 real: **9/9** de `CorrectionLearnerTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S16: compactación de `PromptProfiles` | 119 → 95 líneas (−24); `javac` + JUnit 4.13.2 real: **15/15** de `PromptProfilesTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S16: compactación de `AppProfileRules` | 146 → 106 líneas (−40); `javac` + JUnit 4.13.2 real: **6/6** de `AppProfileRulesTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S16: compactación de `DeviceMemoryPolicy` | 104 → 68 líneas (−36); `javac` + JUnit 4.13.2 real: **8/8** de `DeviceMemoryPolicyTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S16: compactación de `SourceLanguageResolver` | 209 → 119 líneas (−90, bajo el objetivo 126); `javac` + JUnit 4.13.2 real: **10/10** de `SourceLanguageResolverTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S17: compactación de `SubtitleDisplayStabilizer` | 246 → 158 líneas (−88, ≤ 163); API pública completa conservada; `javac` + JUnit 4.13.2 real: **16/16** de `SubtitleDisplayStabilizerTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S18: compactación de `SubtitleContextWindow` | 116 → 79 líneas (objetivo 79); `javac` + JUnit 4.13.2 real: **15/15** de `SubtitleTranslationPipelineTest` (cubre contexto, expiración, extracción y LRU); 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S19: compactación de `AudioRoutingPolicy` | 90 → 72 líneas (−18, ≤ 77); unificado `select(...)` con `requireSource` (input vs communication), misma preferencia BT→USB/cable; `javac` + JUnit 4.13.2 real: **15/15** de `AudioRoutingPolicyTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S20: `DictationContext` y `ModelImportHelper` | 105 → 60 y 148 → 90 líneas (ambos en objetivo); `javac` + JUnit 4.13.2 real: **7/7** `DictationContextTest` y **6/6** `ModelImportHelperTest`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S21: `LocalLlmModelStore` + `ModelImportHelper.copyToTemp` | 346 → 188 y 90 → 89 líneas; el import GGUF reutiliza `copyToTemp` vía `SequenceInputStream` (cabecera 4 B + resto) y conserva validación de magic, mínimo 24 B, temp+promote atómico; `javac` + JUnit 4.13.2 real: **10/10** (`ModelImportHelperTest` 6 + `LocalLlmModelStoreTest` 4); 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 2/3 S22: `SecureCredentialStore` y `CredentialMigration` | 220 → 174 y 251 → 195 líneas (ambos ≤ objetivo); mensajes que los tests fijan conservados ("authentication", "version", nombre de la excepción del proveedor, sin secreto); `javac` + JUnit 4.13.2 real: **62/62** (`SecureCredentialStoreTest` + `CredentialMigrationTest`, con `MarkerFileHelper`/`ApiKeyRead`/`CredentialRead` + `android.jar`); 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 5 S23: `AudioRecordBridge` | 195 → 164 líneas (−31; objetivo 100 no alcanzado sin rediseño de concurrencia): bucle de captura extraído a método, escalado RMS unificado, ramas de fallo compactadas conservando orden log→callback→stop→release; tipos verificados con `javac` + `android.jar` + stub de `AudioDeviceManager`; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Fase 3 S24: `NeuroSymbolicHarness` | 784 → 705 líneas (objetivo 755); enum y accesores en una línea, cadena booleana de tokens técnicos, `indexOf` para conjuntos de puntuación, bucles compactados; `javac` + JUnit 4.13.2 real: **10/10** de `NeuroSymbolicHarnessTest` (con stub de `PostProcessor.renderPromptTemplate`, ruta no ejercitada por el test); 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Cobertura S25: `RecognitionSessionPolicy` + `VoiceRecognitionService` | política pura de 15 líneas (begin/cancel/accepts con guarda `>0`, `isUsablePartial`, `preferredText`); servicio 235 → 233 usando la política; test nuevo de 5 casos en `tests/pending/` verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Promoción S25: `RecognitionSessionPolicyTest` | `git mv` de `tests/pending/` a `app/src/test/`; **5/5** verde en local en su ubicación final; bucket K 243 → 248 casos (34 archivos), bucket T 0 |
| 2026-12-05 | en curso | Cobertura S26: `SubtitleTextMetrics` + `LiveSubtitleService` | test escrito primero (`SubtitleTextMetricsTest`, 8 casos) y en rojo por `cannot find symbol`; seam puro de 34 líneas (`hasMeaningfulGrowth`, `countCjk`, `endsWithPunctuation`, `isPunctuationOnly`) y servicio 1067 → 1025; **8/8** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Promoción S26: `SubtitleTextMetricsTest` | `git mv` a `app/src/test/`; **8/8** verde en su ubicación final; bucket K 248 → 256 casos (35 archivos), bucket T 0 |
| 2026-12-05 | en curso | Cobertura S27: `SubtitleTranslationQueue` + `LiveSubtitleService` | test primero y en rojo (`cannot find symbol`); seam puro de 48 líneas (cola, cap 8, single-flight, generación) y servicio 1025 → 1007 (−18) que delega en él, eliminando `TranslationJob`, `mTranslationBusy`, `mTranslationGeneration` y `MAX_TRANSLATION_QUEUE`; **5/5** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-05 | en curso | Promoción S27: `SubtitleTranslationQueueTest` | `git mv` a `app/src/test/`; **5/5** verde en su ubicación final; bucket K 256 → 261 casos (36 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S28: `CaptionSegmentBuffer` + `LiveSubtitleService` | test primero (`CaptionSegmentBufferTest`, 7 casos) en rojo (`cannot find symbol`); seam puro de 42 líneas (cap 24, desplazamiento de `windowStart` al recortar, `clear`) y servicio 1007 → 969 (−38) que delega en él, eliminando `CaptionSegment`, `mCaptionSegments`, `mTranslatedWindowStart`, `MAX_CAPTION_SEGMENTS` y `trimCaptionSegments`; **7/7** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S28: `CaptionSegmentBufferTest` | `git mv` a `app/src/test/` en el mismo commit (una sola intervención sobre el archivo); **7/7** verde en su ubicación final; bucket K 261 → 268 casos (37 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S29: `OverlaySnoozeController` + `FloatingOverlayService` | test primero (8 casos) en rojo (`package OverlaySnoozeController does not exist`); controlador puro de 51 líneas con `Storage` + `LongConsumer`/`Runnable` inyectados (estado, marker, vuelta) y servicio 2739 → 2733 que delega en él, eliminando `mSnoozed` y `restoreSnooze()`; **8/8** verde con `javac` + JUnit 4.13.2 (con `OverlayPillPolicy`); 16 gates Python PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S29: `OverlaySnoozeControllerTest` | `git mv` a `app/src/test/` en el mismo commit; **8/8** verde en su ubicación final; bucket K 268 → 276 casos (38 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S30: `OverlayDelivery` + overlay/accesibilidad | test primero (8 casos) en rojo (`package OverlayDelivery does not exist`); seam de 46 líneas (`Kind`/`Status`/`Action`, `statusFor`, `landed`, `offersInsert`, `afterAttempt`) que absorbe el enum `Delivery`, el ternario duplicado de estado y la decisión tarjeta/pill; overlay 2733 → 2734 y accesibilidad 815 → 807; **8/8** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S30: `OverlayDeliveryTest` | `git mv` a `app/src/test/` en el mismo commit; **8/8** verde en su ubicación final; bucket K 276 → 284 casos (39 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S31: `SubtitlePartialPolicy` + `LiveSubtitleService` | test primero (4 casos) en rojo (`package SubtitlePartialPolicy does not exist`); política pura de 24 líneas (debounce 380 ms, espera por traductor ocupado, retardo restante) y servicio 969 → 970 que delega en ella y pierde `PARTIAL_TRANSLATE_DEBOUNCE_MS`; **4/4** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S31: `SubtitlePartialPolicyTest` | `git mv` a `app/src/test/` en el mismo commit; **4/4** verde en su ubicación final; bucket K 284 → 288 casos (40 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S32: `HttpErrorText` + `PostProcessor` | test primero (9 casos) en rojo (`cannot find symbol`); clase pura de 35 líneas (`statusMessage`, `withDetail`, `format`) y `PostProcessor` 1087 → 1057 que delega el `switch`, el prefijo y el detalle; **9/9** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Cobertura S33: `CredentialRedaction` + `PostProcessor` | test primero (6 casos) en rojo (`cannot find symbol`); clase pura de 18 líneas con el orden exacto de redacción y truncado, mientras el parseo JSON se queda en `PostProcessor`; **6/6** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S32/S33: `HttpErrorTextTest` y `CredentialRedactionTest` | `git mv` a `app/src/test/` en el mismo commit; **9/9** y **6/6** verdes en su ubicación final; bucket K 288 → 303 casos (42 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S34: `ProviderEndpoint` + `PostProcessor` | test primero (10 casos) en rojo (`cannot find symbol`); clase pura de 29 líneas (`resolve`, `chatCompletions`, `models`) y `PostProcessor` delega el endpoint de chat y el de `/models`, perdiendo `buildCompletionUrl` y el bloque duplicado de trim/sufijo; **10/10** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Promoción S34/S35: `ProviderEndpointTest` y `PromptTemplateTest` | `git mv` a `app/src/test/` en el mismo commit; **10/10** y **14/14** verdes en su ubicación final; `tests/pending/run.sh` → `TARGET PASS 0/0`; bucket K 303 → 327 casos (44 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S36: `CommittedTranscript` + `LiveSubtitleService` | test primero (6 casos) en rojo (`cannot find symbol`); clase pura de 30 líneas (`append`/`clear`/`text`/`length`/`base`, cap 600 y desplazamiento de `base`) y servicio que pierde `mCommittedText`, `mCommittedBase` y `MAX_COMMITTED_CHARS`, delegando el recorte; **6/6** verde con `javac` + JUnit 4.13.2; typecheck completo del host 0 errores; pendiente gates y CI |
| 2026-12-06 | en curso | Cobertura S37: `CaptionWindow` + `LiveSubtitleService` | test primero (5 casos) en rojo (`cannot find symbol`); clase pura de 28 líneas (`clamp`, `skipSpaces`, `visibleStart`, `tailIndex`, `advance`) que absorbe el cálculo repetido de ventana en `renderTranslatedCaption` y `updateDisplay`, conservando el −1 del parcial fuera de vista; **5/5** verde con `javac` + JUnit 4.13.2; typecheck completo del host 0 errores; pendiente gates y CI |
| 2026-12-06 | en curso | Promoción S38/S39: `OverlayGesturesTest` y `OverlayNotificationsTest` | `git mv` a `app/src/test/` en el mismo commit; **7/7** y **3/3** verdes en su ubicación final; `tests/pending/run.sh` → `TARGET PASS 0/0`; bucket K 338 → 348 casos (48 archivos), bucket T 0 |
| 2026-12-06 | en curso | Promoción S40: `OverlayThemingTest` | `git mv` a `app/src/test/` en el mismo commit; **6/6** verde en su ubicación final; `tests/pending/run.sh` → `TARGET PASS 0/0`; bucket K 348 → 354 casos (49 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S40: `OverlayTheming` + `FloatingOverlayService` | test primero (6 casos) en rojo (`cannot find symbol`); clase pura de 35 líneas (`cardSurfaceAlpha` con 184/224, `bubbleIconRes`, `waveColorAttr`, `recordCircleAttr`, `micIconAttr`) y servicio 2724 → 2716 que pierde los cinco ternarios y las dos constantes de alfa; **6/6** verde con `javac` + JUnit 4.13.2 (con el `R.jar` de librerías); typecheck completo del host 0 errores; pendiente gates y CI |
| 2026-12-06 | en curso | Cobertura S38: `OverlayGestures` + `FloatingOverlayService` | test primero (7 casos) en rojo (`cannot find symbol`); clase pura de 29 líneas (`startsDrag` con `DRAG_SLOP` 10, `onRelease` con el enum `Release` en el mismo orden de prioridad, `dragOriginX`) y servicio 2734 → 2724 que sustituye el `10` literal y la cadena de cinco ramas del `ACTION_UP`; **7/7** verde con `javac` + JUnit 4.13.2; typecheck completo del host 0 errores; pendiente gates y CI |
| 2026-12-06 | en curso | Cobertura S39: `OverlayNotifications` + `FloatingOverlayService` | test primero (3 casos) en rojo (`cannot find symbol`); clase pura de 14 líneas con el cuerpo de la notificación (oculto vs activo) y la acción «Mostrar» solo en snooze; `buildNotification` delega sin cambiar el texto ni el orden de acciones; **3/3** verde con `javac` + JUnit 4.13.2; pendiente gates y CI |
| 2026-12-06 | en curso | Promoción S36/S37: `CommittedTranscriptTest` y `CaptionWindowTest` | `git mv` a `app/src/test/` en el mismo commit; **6/6** y **5/5** verdes en su ubicación final; `tests/pending/run.sh` → `TARGET PASS 0/0`; bucket K 327 → 338 casos (46 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S41: `OverlaySessionController` + `FloatingOverlayService` | test primero (9 casos) en rojo (`cannot find symbol`); máquina de estados pura de 54 líneas (`start`/`stop`/`reset`/`invalidate`/`beginHold`/`endHold`/`finishHold`, id por sesión) y servicio 2716 → 2705 que pierde los cuatro campos y sus transiciones repartidas; **9/9** verde con `javac` + JUnit 4.13.2; typecheck completo del host 0 errores |
| 2026-12-06 | en curso | Promoción S41: `OverlaySessionControllerTest` | `git mv` a `app/src/test/`; **9/9** verde en su ubicación final; `tests/pending/run.sh` → `TARGET PASS 0/0`; bucket K 354 → 363 casos (50 archivos), bucket T 0 |
| 2026-12-06 | en curso | Cobertura S42: `Notifications` + overlay/subtítulos | canal común, `serviceIntent`, builder *ongoing* y `post` de error; overlay 2705 → 2666 y subtítulos 955 → 949 (−44 en total) a cambio de la clase de 55 líneas (neto +11, D37); sin test JVM por `Context` (D19); typecheck completo del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S6: `MainActivity.startDebugModelDownload` + `ModelDownloadProgress` | test primero en `tests/pending/` (8 casos, rojo por `cannot find symbol`) y promoción con `git mv`; el método de 128 líneas se parte en `runDebugModelDownload`/`prepareModelDirectory`/`downloadToTemp`/`installDownloadedModel` con la indentación corregida; la política pura (porcentaje, aviso cada par, reserva de 700 MiB) vive en `ModelDownloadProgress`; actividad 995 → 1004 y clase de 21 líneas; `TARGET PASS 1/1`, **8/8** verde en su ubicación final; typecheck 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `LiveSubtitleService.stopSubtitleSession` y `setupOverlay` | la parada de captura se extrae a `stopAudioCapture` (registro, hilo, MediaProjection) y el reset común de traducción se comparte en `resetTranslationState` entre parada y arranque; `stopQuietly`/`releaseRecord` dejan de duplicar el `stop` protegido; servicio 942 → 937 (−5); typecheck 0 errores |
| 2026-12-06 | en curso | Cobertura S43: `OverlayBubblePosition` + `FloatingOverlayService` | test primero en `tests/pending/` (7 casos, rojo por `cannot find symbol`) y promoción con `git mv`; el parseo y recorte de `floating_bubble_pos` (bordes de píldora, clamp de x e y, marcador inválido) sale a una clase pura de 32 líneas y `savedSpot` solo lee pantalla/densidad; servicio 2641 → 2631 (−10), clase +32 (neto +22, D38); `TARGET PASS 1/1`, **7/7** verde en su ubicación final; typecheck 0 errores |
| 2026-12-06 | en curso | Fase 3 S5: `RustInputMethodService.onCreateInputView` | método de 249 líneas partido en `buildInputView` (tema, insets y bindings) + `wireInputListeners`/`wirePostProcessToggle`/`wireKeyboardListeners`; los dos listeners de repetición (26 líneas cada uno) se pliegan en `installRepeatKey` y los `KEYCODE_*` down/up en `sendKey`, con `onSwitchKeyboardTapped`, `onRecordTapped` y `sendEnterOrEditorAction` como métodos con nombre; servicio 1019 → 1023 (+4, coste de la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `MainActivity.onCreate` | método de 163 líneas partido en `applyEdgeToEdgeInsets`, `bindHeaderActions` (con `openOnClick`), `bindMarkerSwitches`, `setupSubtitleLines`, `setupLanguageSpinner` y `setupThemeGroup`; `onCreate` queda en ~20 líneas que solo orquestan; actividad 988 → 995 (+7); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `LiveSubtitleService.onFinalTranslated` | las dos ramas idénticas de “compromete sin traducir” se unen en `commitUntranslated` (y la condición pasa a un solo cortocircuito con el mismo orden) y los tres ternarios de `stabilize` se pliegan en `stabilized`; servicio 949 → 942 (−7); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S2/S16: `reapplyTheme`, `onCreate`, `setupOverlayView`, `setupGestureAndListeners` | `reapplyTheme` 109 → 55 líneas: `copyChrome` recorre una tabla de ids y traslada visibilidad/texto/checked/rotación a la vista reinflada, y `isPanelVisible()` sustituye diez guardas repetidas; `onCreate` delega los cinco abandonos en `failStart(...)` (+`startMicrophoneForeground`); `setupOverlayView` se parte en `inflateThemedOverlay`/`createWindowParams`/`installAccessibilityListeners`; `setupGestureAndListeners` (182) se parte en `installPillTouchListener` (con `onDown`/`onDrag`/`onUp`/`onCancelGesture`) e `installOverlayActions` + `installPostProcessToggle`; `updateWindowLayout()` absorbe diez `updateViewLayout` con su try/catch y `resetIdleChrome` los tres reseteos de tarjeta duplicados; servicio 2666 → 2641 (−25) con typecheck del host 0 errores |
| 2026-12-06 | en curso | Cobertura S35: `PromptTemplate` + `PostProcessor`/`NeuroSymbolicHarness` | test primero (14 casos) en rojo (`cannot find symbol`); clase pura de 58 líneas (`select`, `render`) que absorbe `resolveEffectivePrompt`, `renderPromptTemplate` y `PLACEHOLDER_PATTERN`; `PostProcessor` 1057 → 990 y `NeuroSymbolicHarness.buildLocalPrompt` llama la clase nueva; **14/14** verde con `javac` + JUnit 4.13.2; 16 gates Python PASS; `cargo fmt --check` PASS; JNI 37; pendiente CI |
| 2026-12-06 | en curso | Fase 3 S16: `PostProcessSettingsActivity.onCreate` y `persistSettings` | `onCreate` (105) partido en `applyInsets`/`bindViews`/`setupProviderDropdown`/`setupPromptDropdown`/`setupEnableSwitch`/`setupActions`; `persistSettings` (121) deja de duplicar el volcado de borradores y el broadcast de cancelación (`applySavedDrafts`, `cancelRunningPostProcess`, `finishLocalLlmSave`, `finishCloudSave`, `saveDrafts`); actividad 1101 → 1113 (+12 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3/5 S16: `PostProcessor` | 990 → 899 (−91): una única `daemonThreads(name)` sustituye los cuatro bloques de executor, `IdleUnloadCoordinator` comparte `unloadQuietly`, el JSON de la petición se construye en una expresión, `runPrep`/`dispatchToUi` dejan una sola forma de encolar y el runner nativo de cinco líneas; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S16: `SettingsManager` | 842 → 805 (−37): `readFlagMarker` unifica voice-edit/auto-learn/field-scope, `resolvePromptId` comparte la resolución app→perfil, la migración y la limpieza de `SharedPreferences` recorren arrays y las tablas de prompts responden con ternarios; comportamiento idéntico (las lecturas locales no se mueven de `readPostProcessEnabled`/`Configured`); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S16: `ModelsActivity` | 642 → 616 (−26): `spinnerAdapter` + `OnChoiceSelected` + `reloadAfterConfigChange` sirven a los tres spinners, `linkAdapter`/`openUrl` comparten los dos diálogos de enlaces y el rechazo de importación queda en `showImportBadDialog`; la validación de nombre conserva el orden extensión→sanear→tamaño; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `TranscribeFileActivity.decodeAndTranscribeStreaming` | método de 173 líneas partido en `pointExtractorAt` (las tres vías de fuente, con el temporal en campo para que el `finally` lo borre en todas las rutas), `selectAudioTrack` y `pumpDecoder` + `feedInput`; actividad 599 → 603 (+4 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `LiveSubtitleService` traducción parcial y en cola | `extractedTranslation` unifica extracción + caché, `drainPendingPartial` el pendiente, `markTranslationUnavailable` el aviso (una sola vez) y `abandonCapture` las cuatro salidas de `startAudioCapture`; servicio 937 → 938 (neto +1 por los helpers), métodos > 60 reducidos de 67 a ~45; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `FloatingDictationAccessibilityService.performInsert` | método de 87 líneas partido en `insertWithSetText` (set-text + caret) y `observeInsertion`, con `packageOf`/`ownPackageName` eliminando los bloques repetidos; servicio 807 → 819 (+12 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Checkpoint de medición | producción **24 950** (Java 17 450 + Rust 7 500), 22,8 % de reducción; `cargo fmt --all -- --check` PASS; JNI parity 37; `check_license_docs`, `check_release_notes` (250 palabras), `check_release_workflow`, `check_repo_hygiene`, `check_translations` (7 locales) PASS; propiedades del programa sin tocar |
| 2026-12-06 | en curso | Fase 3/5 S16: `FloatingOverlayService` animación y haptics | `snapToNearestEdge` y `leaveRestingState` comparten `animateBubbleX` con callback de cierre (el cancelado y el final de posición viven una vez), `canMoveWindow`/`currentBubbleWidth` sustituyen las guardas y el fallback repetidos, y `tickBubble(int)` unifica las cuatro haptics de la píldora; servicio 2631 → 2591 (−40); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3/5 S16: `MainActivity.setupFloatingModeControls` | método de 80 líneas partido en `bindPermissionButtons`, `openOverlayPermissionSettings` (intención compartida por los dos caminos) y `setupFieldScopeSwitch`; el arranque de la descarga fija el estado una sola vez; actividad 1004 → 998 (−6); typecheck del host 0 errores |
| 2026-12-06 | en curso | Checkpoint de medición (2) | producción **24 904** (Java 17 404 + Rust 7 500), 22,9 % de reducción; `check_jni_parity` 37 y `check_repo_hygiene` PASS tras los últimos commits; `cargo fmt` no cambia (sin ediciones Rust) |
| 2026-12-06 | en curso | Fase 3 S16: `FloatingOverlayService.onCreate` | método de 63 líneas partido en `initSnooze`, `hasStartPermissions` (las dos guardas devuelven `false` tras `failStart`), `startNativeForeground` (nativo + FGS, conservando los `catch (Throwable)` de contrato) y `attachOverlayView`; servicio 2591 → 2602 (+11 por la descomposición); typecheck del host 0 errores; JNI parity 37 |
| 2026-12-06 | en curso | Fase 3 S16: `FloatingOverlayService.installPillTouchListener` | método de 110 líneas reducido a `mBubbleRoot.setOnTouchListener(new PillTouchListener())`; la clase interna `PillTouchListener` conserva el estado del gesto (initialX/Y, touch, isClick, drag, resting, sessionId) y el mismo despacho DOWN/MOVE/UP/CANCEL, con el arranque del arrastre aislado en `beginDrag` (mismo orden: cancelar hold, `mPreImeY`, salir del reposo, origen X, objetivo de descarte, háptica); servicio 2602 → 2604 (+2 por la declaración de la clase); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `FloatingDictationAccessibilityService.onAccessibilityEvent` | método de 67 líneas reducido a un despacho de una línea por tipo de evento; `handleOwnPackageEvent` conserva la guarda de paquete propio (notificar solo en cambio de ventana de la actividad propia) y `handleViewFocusedEvent` agrupa el nodo enfocado con sus dos salidas (sin fuente → verificación −1; paquete propio → release; campo usable → fijarlo; si no → release + notificar + verificación con el window id); servicio 819 → 820 (+1 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `FloatingDictationAccessibilityService.performInsert` | método de 62 líneas partido en `findInsertTarget` (ventana activa → FOCUS_INPUT/FOCUS_ACCESSIBILITY, o copia del último nodo) y `tryInsertText` (pegar o set-text en cursor, con la observación de corrección solo si la inserción ocurrió), y `performInsert` libera el nodo en `finally` cuando existe (invariante ya vigente: todo nodo resuelto es propio); servicio 820 → 818 (−2); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `PostProcessSettingsActivity.deleteOrResetSelectedPrompt` y `showAddAppRuleDialog` | el primero (64) queda en un despacho built-in/borrado y se parte en `resetBuiltInPrompt`/`deletePromptProfile` (mismos diálogos, mismo orden: deshabilitar botón → ejecutor → UI con guarda de finalización); el segundo (66) se parte en `newPackageInput`, `newProfileSpinner`, `matchParentWrap` y `saveAppRule` (validación del paquete antes de resolver el perfil); actividad 1113 → 1135 (+22 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `CustomWordsActivity.onCreate` | método de 74 líneas partido en `applyInsets`, `loadWordsAsync` (carga en segundo plano + UI con guarda de finalización) y `saveWordsAsync` (guardado, poda de candidatos y toast/finish); actividad 126 → 134 (+8 por la descomposición); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `SettingsManager.runFullMigration` | método de 72 líneas partido en `migrateLegacySettings` (migración + limpieza + creación del centinela, devuelve si el centinela se creó), `migrateEnabledMarker` y `clearLegacyPrefs`; el bloqueo de archivo, las guardas y el `finally` (liberar y borrar el lock solo si esta llamada migró) quedan en `runFullMigration`; clase 805 → 807 (+2); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `LiveSubtitleService.startAudioCapture` | método de 64 líneas partido en `buildCaptureRecord` (configuración de reproducción + formato + buffer), `ensureRecordingStarted` (estado inicializado y grabación activa, con `abandonCapture` en ambas fallas) y `startAudioThread`; el `try/catch (Exception)` sigue cubriendo la construcción, la asignación bajo lock y el arranque, como antes; servicio 938 → 943 (+5); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `TranscribeFileActivity.onCreate` | método de 63 líneas partido en `applyInsets` (conserva el padding base), `bindViews`, `copyResult` (clip marcado como sensible en API 33+) y `showMissingAudio`; actividad 603 → 612 (+9); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `AudioDeviceManager.createAudioRecord` | método de 62 líneas partido en `canRecordAudio` (misma guarda de permiso y warning), `captureBufferSize`, `buildRecord` (solo construye) y `sourceName`; la asignación del record, `setPreferredDevice` y el log siguen dentro del mismo `try`, y el fallback conserva el record liberado previo si la construcción falla; clase 564 → 577 (+13); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: `RustInputMethodService.onTextTranscribed` | método de 62 líneas partido en `handleEmptyTranscript` (reset de estado, UI, pausa de audio y vuelta de teclado) y `refineText` (indicador de refinado + `PostProcessor` con las mismas guardas de sesión en `onSuccess`/`onError` y fallback al texto crudo); servicio 1023 → 1029 (+6); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 3 S16: guarda de sesión en los callbacks del overlay | `postForSession(sessionId, body)` unifica las cuatro copias del patrón «descartar si la sesión cambió → publicar en el hilo principal → volver a comprobar sesión y destrucción» (`onAutoStop`, `onStatusUpdate`, `onPartialText`, `onTextTranscribed`); sin cambio de líneas neto (10+/10−), una sola fuente de verdad para la guarda; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: `FloatingOverlayService.setScopeVisible` | el método (44) se parte en `showScope`/`hideScope` con la misma secuencia exacta (fade solo si se anima, `finishScopeHide` como fin de la animación de ocultado, temporizador de inactividad al mostrar y cancelación de animadores al ocultar); servicio 2604 → 2599 (−5); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: compactación de bloques de una sola sentencia en `FloatingOverlayService` | 54 bloques `if/else if/for/while { una sentencia }` pasan a una línea (mismo orden y misma condición, sin declaraciones entre ellos), como ya hace el resto del archivo; servicio 2599 → 2491 (−108); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: tap de la píldora en `FloatingOverlayService` | `handlePendingResult` unifica la guarda de destrucción y las dos salidas (resultado en vuelo → abrir tarjeta; transcripción pendiente → reintentar pegado) de `onPillTap` y `onRestingPillTap`; servicio 2491 → 2488 (−3); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `NeuroSymbolicHarness` | 47 bloques de una sola sentencia pasan a una línea (mismo orden y condiciones); clase 705 → 611 (−94), por debajo de su objetivo 755; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `FloatingDictationAccessibilityService` | 23 bloques de una sola sentencia pasan a una línea; clase 818 → 772 (−46); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `SettingsManager` | 23 bloques de una sola sentencia pasan a una línea (misma tabla de markers y misma resolución de prompts); clase 807 → 761 (−46); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `LocalLlmBridge` | 40 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 204; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `PostProcessSettingsActivity` | 38 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 1097; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `AudioDeviceManager` | 36 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 541; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `RustInputMethodService` | 30 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 999; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `TranscribeFileActivity` | 24 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 588; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `MainActivity` | 22 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 976; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `PostProcessor` | 22 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 877; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `ModelsActivity` | 18 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 598; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `LiveSubtitleService` | 16 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 927; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `MarkerFileHelper` | 12 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 193; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `CredentialMigration` | 10 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 185; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `RecognizeActivity` | 8 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 313; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `SecureCredentialStore` | 8 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 166; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `AccessibilityDisclosureActivity` | 6 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 58; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `BoundedSourceCopy` | 6 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 56; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `CredentialOperations` | 6 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 57; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: compactación de `OverlayWindowGeometry` | 6 líneas menos al pasar los bloques de una sola sentencia a una línea; actual 30; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S17: barrido mecánico residual | segunda/tercera pasada de colapsado en 31 archivos (96 líneas netas): bloques anidados que solo fueron colapsables tras la primera pasada; mismo orden y condiciones; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: `OverlayDismissTarget` sale de `FloatingOverlayService` | El objetivo de descarte poseía cinco campos y cinco métodos (view, círculo, params, adjunto, hover) mezclados con el resto del servicio. La clase nueva (157) posee el ciclo completo con un `Host` que le da acceso al `WindowManager`, la posición de la burbuja, la pantalla, el inset de navegación, la exploración táctil y la háptica: `show` (inflado perezoso con tema nocturno, adjuntar y animar), `updateHover` (misma geometría: centros a 32 dp, umbral 100 dp), `hide` (fundido y retirada) y `destroy` (retirada en onDestroy con su propio mensaje). Servicio 2488 → 2385 (−103); typecheck del host 0 errores (90 fuentes) |
| 2026-12-06 | cierre | Checkpoint final de la sesión | producción **24 329** (Java 16 829 + Rust 7 500), 24,7 % de reducción; todos los métodos > 60 partidos; 6 gates ejecutables + 10 self-tests + `cargo fmt` PASS; typecheck del host 0 errores; CI pendiente |
| 2026-12-06 | en curso | Fase 5 S7: `OverlayScopeController` sale de `FloatingOverlayService` | La visibilidad de la píldora según el campo enfocado mezclaba nueve campos y runnables con el resto del servicio. El controlador posee el estado (`hidden`, `fieldFocused`, `stateKnown`, `seedRetried`, `holdUntil`) y sus transiciones (`apply` con la política `OverlayScopePolicy` intacta, `scheduleHide`/`cancelHide`, retención táctil de 2,5 s con rechequeo, `show` forzado para `ACTION_SHOW`, fundido de 160 ms y `finishHide`). Un `Host` le da la vista, el handler, el estado de sesión/snooze/ajustes/accesibilidad, la altura del IME y los tres efectos (temporizador de inactividad, cancelación de animadores). Servicio 2385 → 2298 (−87); typecheck del host 0 errores (91 fuentes) |
| 2026-12-06 | en curso | Fase 2 S12: `SystemBars` unifica el padding de barras del sistema | Ocho actividades repetían el mismo listener de insets (`systemBars | displayCutout`) y los mismos imports. La clase nueva (33) expone `pad` (reemplaza padding) y `padKeepingBasePadding` (captura el padding base una vez, como las dos variantes aditivas), y cada actividad queda en una llamada; además se retiran los imports que quedaron sin uso. 8 archivos 116 → 8 líneas (−108), clase +33, neto −70; typecheck del host 0 errores (92 fuentes) |
| 2026-12-06 | en curso | Limpieza: imports sin uso | 24 imports muertos en 12 archivos (algunos quedaron tras las extracciones de esta sesión, p. ej. `SystemClock`/`AccelerateInterpolator` en el overlay); eliminados sin tocar código, −24 líneas; typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: dedup de la apariencia de la píldora | `setBubbleIconSize`, `setBubbleRootSize` y `syncBubbleWindowWrap` unifican los bloques idénticos de `applyRestingAppearance`/`applyPillAppearance` (tamaño de icono, layout params de la raíz con alfa 1, y el `WRAP_CONTENT` + `updatePillGlyph` final); servicio 2294 → 2283 (−11); typecheck del host 0 errores |
| 2026-12-06 | en curso | Fase 5 S7: `LocalModelSettings` sale de `PostProcessSettingsActivity` | Nueve métodos y el catálogo de modelos recomendados (232 líneas) vivían en la actividad. La clase nueva (293) posee el resumen del modelo activo con ajuste a la RAM, el diálogo de modelos con acciones de usar/borrar, la importación SAF con validación de nombre y tamaño declarado, y los enlaces recomendados; un `Host` aporta contexto, ejecutor, handler, guarda de finalización y los tres efectos (resumen, botón gestionar, lanzador del selector). Actividad 1073 → 874 (−199); typecheck del host 0 errores (93 fuentes) |
| 2026-12-06 | en curso | Fase 5 S4: se acotan los `catch (Throwable)` de `AudioRecordBridge` | El contrato (§4.4) prohíbe el catch genérico en las rutas de routing. Los cinco se acotan: `Exception` en el arranque del hilo de captura y en el hilo de lectura (los `Error` dejan de tragarse), y `RuntimeException` en los tres de limpieza (`release`/`stop`). Sin cambio de líneas; typecheck del host 0 errores |
