# progress.md — Pulido UI/UX y Burbuja Flotante estilo Wispr Flow (1.0.9)

> **Estado: Fase 4 CERRADA en `feat/v1.0.9` (StrictMode fuera del hilo UI, tests puros, bump a `1.0.9` / `versionCode 60`, `CHANGELOG.md`/`RELEASE_NOTES.md`, smoke en `A059` y release firmado en seco). CI `48267880060` verde y `android_release.yml` `validation_only=true` `48272735271` verde. Pendiente abrir PR a `main`.
> Plan activo: `plan.md`. Reglas permanentes del repositorio: `AGENTS.md` (§4 y §7).
> Este archivo es el **único tracker** de `1.0.9`: todo cambio actualiza §1, §2/§3 y §6 en el mismo commit. `PLAN.md`/`PROGRESS.md` (1.0.7) no se tocan.

---

## 0. Cómo reanudar (leer primero)

1. Lee `AGENTS.md`, `plan.md`, este `progress.md` (§1 y `## 8. Siguiente acción exacta`) y la skill `/data/data/com.termux/files/home/.agents/skills/frontend-design/SKILL.md`.
2. Comprueba estado real antes de tocar nada: `git status -sb`, `git branch -a`, `gh run list -b feat/v1.0.9 -L 5`.
3. Reglas no negociables:
   - **IME completamente fuera de alcance:** no modifiques `RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml` ni `bg_dictation_card.xml`.
   - **Stack nativo:** solo Java 17 + XML + M3 (`?attr/color*`) + vistas `Canvas` (sin Kotlin ni Compose, compatible con `minSdk = 26`, 8 locales completas).
   - **Prohibido compilar en local:** nunca `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` o `cargo test` en Termux ARM64 (`AGENTS.md` §3).
   - **CI-first y `prompt.txt` gitignored:** actualiza `progress.md` en el mismo commit que el código; nunca hagas `git add prompt.txt`.

---

## 1. Estado global

| Campo | Valor |
|---|---|
| Fase actual | **Fase 4 cerrada: `1.0.9` (`versionCode 60`) validado en CI y release en seco; pendiente PR a `main`.** |
| Rama activa | `feat/v1.0.9` (creada desde `main` `5d9e963` / `v1.0.8` `versionCode 59`; único resto de ramas eliminado tras PR `#28`) |
| Versión en `app/build.gradle.kts` | `1.0.9` (`versionCode 60`) — subida al cerrar Fase 4 junto a `RELEASE_NOTES.md` |
| Baseline en disco (`5d9e963`) | Producción **24 125** lín. (`17 053` Java en 90 arch. + `7 072` Rust en 26 arch.) · Layouts **2 429** lín. (14 arch.) · `styles.xml` **41** lín. · `app/src/test` **67** arch. (`589 @Test`) |
| Alcance congelado (intocable) | **IME completo** (`RustInputMethodService.java`, `ime_layout.xml`, `bg_dictation_card.xml`), Rust (`src/`, `crates/`), 37 JNI, `PostProcessor`/`LocalLlmBridge`, `LiveSubtitleService` |
| Estado de CI (GitHub Actions) | **`feat/v1.0.9` VERDE:** `48267880060` (Fase 4), `48255509999` (Fase 3), `48249077355` (Fase 2) y `48205153003` (Fase 1), ambos jobs `success` en cada run. **Release en seco `1.0.9`: `48272735271`** (`android_release.yml` `validation_only=true`, ambos jobs `success`). Base `main` verde: `48200398874` y `48198048104`. |
| Gates locales (`2026-12-09`) | **6/6** `check_*.py` PASS · **10/10** `test_*.py` PASS · `cargo fmt --all -- --check` PASS · `WaveformEnvelopeTest` **8/8** `@Test` PASS (javac/JUnit local sobre lógica pura) |
| Dispositivo físico (`A059`) | Smoke `1.0.9` hecho en `127.0.0.1:5555` (Android 17) con el APK debug de CI `1c563760…db1340b` (SHA-256 del artefacto = base.apk instalada): MainActivity en ES/tema oscuro, Models, PostProcess, CustomWords, píldora flotante (arranque, arrastre y apagado) sin crashes; overlay y servicio detenidos al terminar. |

---

## 2. Fases (checklist maestro 1.0.9)

### Fase 0 — Baseline, rama y contrato UI/UX (**CERRADA**)
- [x] `main` limpio con PRs `#26`, `#27` y `#28` integrados y CI verde (`48198048104`, `48200398874`)
- [x] Ramas históricas eliminadas en local y remoto (`main` único punto de partida)
- [x] Rama `feat/v1.0.9` creada desde `main` (`5d9e963`) y docs (`plan.md`, `progress.md`, `AGENTS.md`, `prompt.txt`) inicializados con IME congelado
- [ ] *(Opcional)* Auditoría visual inicial en `A059` (claro/oscuro sobre apps reales, volumen sin tocar)

### Fase 1 — Burbuja flotante y forma de onda orgánica estilo Wispr Flow
- [x] `WaveformView.java`: onda orgánica de 9 barras con envolvente por barra (`WaveformEnvelope`), ataque rápido + decaimiento suave, oscilación temporal, cero asignaciones en `onDraw()`, parada al asentarse y degradación estática con animaciones reducidas o `TouchExploration`
- [x] `bg_dictation_pill.xml` + `overlay_floating_dictation.xml` + `FloatingOverlayService.java`: hairline stroke semántico (`overlay_pill_hairline`), `[X]` neutro con anillo vs `[✓]` primario relleno (48 dp, `bg_pill_action_cancel/confirm`), estado `BUSY` equilibrado y aparición animada de chips/onda con respeto a movimiento reducido
- [x] `overlay_dismiss_target.xml` / `OverlayDismissTarget.java`: círculo 64 dp con elevación, entrada con overshoot y feedback de escala/alfa en hover (sin animación bajo `TouchExploration`)
- [x] CI verde (`Debug APK → Telegram`, `48205153003`, ambos jobs `success`) tras la ola de Fase 1

### Fase 2 — Tarjeta expandida del overlay (desacoplada del IME)
- [x] Crear `@drawable/bg_floating_card.xml` exclusivo del overlay (24 dp, `colorSurfaceContainerHighest`, hairline) y asignarlo en `overlay_floating_dictation.xml`, dejando `@drawable/bg_dictation_card.xml` intacto para `ime_layout.xml`
- [x] Mejorar contraste sin blur (`OverlayTheming` `192`/`240`), cabecera compacta, `floating_hint` hasta 2 líneas, `floating_action_strip`/record row/insert pulidos con targets de 48 dp, y transición animada píldora ↔ tarjeta (preservando `updateStopButtonVisibility` y cuerpo no clicable)
- [x] CI verde (`Debug APK → Telegram`, `48249077355`, ambos jobs `success`) tras la ola de Fase 2

### Fase 3 — Pulido UI/UX coherente en app principal y pantallas secundarias
- [x] `activity_main.xml` + `styles.xml` + `dimens.xml`: `AuraCard` con hairline y sin sombra, `AuraToolbar` compartida, jerarquía de títulos unificada, acciones rellenas vs tonales/outlined, permisos apilados y radios Material (`w600dp`/`w840dp` intactos)
- [x] Alinear `recognize_activity.xml`, `activity_models.xml`, `activity_post_process_settings.xml`, `activity_custom_words.xml`, `activity_live_subtitle.xml`, `activity_accessibility_disclosure.xml` y `transcribe_file_activity.xml` sin romper IDs ni 8 locales
- [x] CI verde (`Debug APK → Telegram`, `48255509999`, ambos jobs `success`) tras la ola de Fase 3

### Fase 4 — Fluidez (`StrictMode`), tests, smoke visual en A059 y cierre 1.0.9
- [x] Eliminar E/S síncrona de disco `StrictMode` en hilo principal: cache asíncrona de `mic_mode` (`primeMicMode` / `shouldShowHeadsetIconAsync`) y escritura diferida de `saveBubblePosition` (`LatestValue` + executor)
- [x] Cobertura de tests unitarios para toda lógica pura nueva (`LatestValueTest`, `AudioRoutingPolicyTest.showsHeadsetIcon`, `WaveformEnvelopeTest`) y no regresión del fleet existente
- [x] Smoke visual e interactivo en `A059` (`adb -s 127.0.0.1:5555`, sin subir volumen) confirmando pantallas, animaciones y compatibilidad IME congelada (ver §1)
- [x] Bump a `1.0.9` (`versionCode 60`) + `CHANGELOG.md` + `RELEASE_NOTES.md` (186 palabras) + `android_release.yml` (`validation_only=true`, `48272735271` verde)
- [ ] PR a `main` (siguiente acción)

---

## 3. Mapa de superficies y archivos (alcance 1.0.9)

### 3.1 Archivos objetivo en alcance UI/UX (`feat/v1.0.9`)

| Área | Archivo(s) | Estado `1.0.9` | Notas / Contrato clave |
|---|---|---|---|
| Onda / Burbuja / Overlay | `FloatingOverlayService.java`, `OverlayPillPolicy.java`, `OverlayTheming.java`, `OverlayDismissTarget.java`, `WaveformView.java`, `WaveformEnvelope.java` | Fase 1 hecha; pendiente Fase 2 y `StrictMode` (Fase 4) | Conservar `volatile int sessionId`, `clampPillToScreen()`, `updateStopButtonVisibility()`, push-to-talk, caret anchor y `StrictMode` limpio |
| Recursos overlay | `overlay_floating_dictation.xml`, `overlay_dismiss_target.xml`, `bg_dictation_pill.xml`, `bg_pill_action_cancel.xml`, `bg_pill_action_confirm.xml`, `bg_floating_card.xml` | Fases 1–2 hechas | **Nunca** editar `bg_dictation_card.xml` (lo usa `ime_layout.xml`); targets ≥ 48 dp |
| App principal y theme | `activity_main.xml`, `styles.xml`, `dimens.xml`, `values*/colors.xml`, `MainActivity.java` | Fase 3 hecha | Mantener `?attr/color*`, `DynamicColors`, `AuraCard`, `w600dp`/`w840dp` y 8 locales |
| Pantallas secundarias | `recognize_activity.xml`, `activity_models.xml`, `activity_post_process_settings.xml`, `activity_custom_words.xml`, `activity_live_subtitle.xml`, `activity_accessibility_disclosure.xml`, `transcribe_file_activity.xml`, `item_model.xml` | Fase 3 hecha | Conservar IDs, flujo `MediaProjection` y `minTouchTarget` ≥ 48 dp |
| Fluidez audio/overlay | `AudioDeviceManager.java` (`shouldShowHeadsetIcon`, lín. `478`), `FloatingOverlayService.java` (`saveBubblePosition`, lín. `946`) | Pendiente (Fase 4) | Mover disco fuera del hilo UI sin alterar semántica de markers ni enrutado BT |

### 3.2 Archivos congelados / estrictamente fuera de alcance

| Bloque | Archivos protegidos | Motivo |
|---|---|---|
| **IME (teclado de voz)** | `RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml` | Petición explícita del usuario: el IME no se toca en `1.0.9` |
| **Rust / JNI / Core** | `src/**`, `crates/**`, `scripts/check_jni_parity.py` | Paridad 37 JNI y motor ASR/LLM fuera de alcance |
| **Históricos / Infra / Legales** | `PLAN.md`, `PROGRESS.md`, `scripts/**`, `.github/**`, `LICENSE`, `MODEL_*`, `THIRD_PARTY_NOTICES.md`, `licenses/**` | Registro `1.0.7` y gates protegidos |

---

## 4. Resumen histórico cerrado (`v1.0.8` en `main` `5d9e963`)

- **PR `#26` (`refactor/1.0.8-slim` → `132a2de`):** programa de reducción y limpieza cerrado con equivalencia conductual 100 % en `24 064` líneas de producción (`−25,52 %` vs `32 308`), `multi_stmt = 0`, 67 archivos de test y smoke integral en `A059`.
- **PR `#27` (`feat/flow-bubble-redesign` → `b7f04b8`):** cápsula inicial estilo Wispr en la píldora colapsada (`colorSurfaceInverse` + `[X] · waveform · [✓]`).
- **PR `#28` (`feat/v1.0.8` → `main` `5d9e963`):** salto a `1.0.8` (`versionCode 59`), `RELEASE_NOTES.md`, dry-run de release firmado (`48198048104` ambos jobs `success`), CI verde en `main` (`48200398874`, APK debug `v1.0.8` entregado a Telegram) y limpieza completa de ramas antiguas.

---

## 5. Registro de decisiones (`D61+`)

| # | Decisión | Estado / Razón |
|---|---|---|
| **D61** | **Programa `1.0.9` centrado en acabado visual y fluidez estilo Wispr Flow usando `frontend-design` sobre Java 17 / XML / M3.** | Aplicar jerarquía, profundidad, contraste y física de movimiento del skill `frontend-design` respetando `Theme.Material3.DayNight`, `DynamicColors`, `?attr/color*`, `Canvas` Views, targets ≥ 48 dp y las 8 locales. |
| **D62** | **IME congelado y desacoplamiento obligatorio de `bg_floating_card.xml`.** | `RustInputMethodService.java`, `ime_layout.xml` y drawables del IME no se tocan. Como `ime_layout.xml` comparte `@drawable/bg_dictation_card`, cualquier cambio de superficie de la tarjeta flotante usará un drawable propio (`bg_floating_card.xml`). |
| **D63** | **Posponer el salto de versión `1.0.9` (`versionCode 60`) hasta Fase 4.** | `scripts/check_release_notes.py` valida en cada PR que `RELEASE_NOTES.md` coincida con `app/build.gradle.kts`; mantener ambos en `1.0.8` durante las Fases 1–3 y actualizarlos juntos en Fase 4 evita falsos fallos y mantiene `RELEASE_NOTES.md` veraz. |

---

## 6. Registro de verificación

| Fecha | Commit / Run | Comprobación | Resultado |
|---|---|---|---|
| 2026-12-09 | `2f43d73` (`48198047616`, `48198037396`, `48198048104`) | Pre-merge `PR #28` (`v1.0.8`): `Debug APK → Telegram` + `android_release.yml` (`validation_only=true`) | **VERDE** (los 6 jobs en `success`, APK+AAB firmados y verificados sin crear tag). |
| 2026-12-09 | `5d9e963` (`48200398874`) | Post-merge `main` (`PR #28`): `Debug APK → Telegram` | **VERDE** (`🛡️ Verification & Gauntlet Tests` 6m14s + `🚀 Build & Deploy APK` 6m56s ambos `success`). |
| 2026-12-09 | `feat/v1.0.9` setup (sobre `5d9e963`) | `cargo fmt --check` + `6/6` `check_*.py` + `10/10` `test_*.py` + limpieza de ramas | **PASS** local; solo `main` y `feat/v1.0.9` activas; IME intacto. |
| 2026-12-09 | Fase 1 (`af97c78`, run `48205153003`) | `cargo fmt --check` + `6/6` `check_*.py` + `10/10` `test_*.py` + `WaveformEnvelopeTest` (javac/JUnit) + revisión de diff + CI completa | **PASS** local y **VERDE** en CI (`🛡️ Verification & Gauntlet Tests` + `🚀 Build & Deploy APK` ambos `success`); IME, `bg_dictation_card.xml` y `prompt.txt` sin tocar. |
| 2026-12-09 | Fase 2 (`3a10183`, run `48249077355`) | `cargo fmt --check` + `6/6` `check_*.py` + revisión de diff + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`); `bg_dictation_card.xml`, IME y `prompt.txt` sin tocar. |
| 2026-12-09 | Fase 3 (`6f22c0e`, run `48255509999`) | `cargo fmt --check` + `6/6` `check_*.py` + validación XML de layouts/drawables + revisión de diff + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`); IDs, `bg_dictation_card.xml`, IME y `prompt.txt` sin tocar. |
| 2026-12-09 | Fase 4 (`e6afb70`, run `48267880060`) | `cargo fmt --check` + `6/6` `check_*.py` + `LatestValueTest`/`WaveformEnvelopeTest` (javac/JUnit, 11/11) + `check_release_notes.py` (186 palabras) + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`). |
| 2026-12-09 | Smoke `A059` (APK `1c563760…db1340b`) | Instalación verificada por SHA-256, MainActivity, Models, PostProcess, CustomWords y píldora flotante; logcat revisado | **PASS** sin crashes; sin StrictMode en `shouldShowHeadsetIcon` ni `saveBubblePosition`; overlay apagado al terminar. |
| 2026-12-09 | Release en seco (`48272735271`) | `android_release.yml` `workflow_dispatch` con `validation_only=true` sobre `feat/v1.0.9` | **VERDE** (`🛡️ Release Quality & Verification` + `🚀 Build Signed Release Artifacts` en `success`, sin publicar nada). |

---

## 7. Bloqueos, invariantes y backlog técnico heredado

- **Termux ARM64 sin KVM:** prohibido `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` y `cargo test` en local (`AGENTS.md` §3). Compilación, `lintDebug`, `testDebugUnitTest`, `cargo test` y firma corren en GitHub Actions.
- **Compatibilidad y seguridad:** sin `List.of()`/`Set.of()` (`minSdk = 26`), 37 JNI intactos, `volatile int sessionId`, `// SAFETY:` y `@SuppressLint`/`@SuppressWarnings` justificados, `strings.xml` sincronizados en las 8 locales si se añaden claves.
- **StrictMode restante fuera del alcance de las 2 operaciones pedidas (backlog):** `MainActivity.maybeDownloadDebugModel` (`getFilesDir` en `onResume`), lectura de `floating_bubble_pos` en `FloatingOverlayService.savedSpot`, lectura directa de `mic_mode` en `MainActivity.startMicTest`, y la escritura en `system_server` que llega por Binder desde `AudioManager.setMode` (no es E/S de la app).
- **Bordes opcionales heredados de `A059` (evaluar en Fase 4 si procede):** push-to-talk con Accesibilidad + voz real, snooze + restaurar por notificación, traducción ML Kit / batch en subtítulos, auriculares cableados/BT reales.

---

## 8. Siguiente acción exacta

1. Abrir el PR de `feat/v1.0.9` a `main` (`gh pr create`) con el resumen de las Fases 1–4.
2. Esperar la revisión/orden del usuario: **no** crear tag `v1.0.9` ni mergear sin instrucción explícita.
3. Tras el merge, el release real se publica con el tag `v1.0.9` (el workflow `android_release.yml` ya validado en seco).
