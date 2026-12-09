# plan.md — Pulido UI/UX y Burbuja Flotante estilo Wispr Flow (1.0.9)

> **Estado: Fase 0 cerrada — rama `feat/v1.0.9` creada desde `main` (`5d9e963`, `v1.0.8` / `versionCode 59`, CI verde `48198048104` release dry-run + `48200398874` main debug). Lista para iniciar Fase 1.**
> Seguimiento vivo: **`progress.md`** (único tracker). Reglas del proyecto y arnés: **`AGENTS.md`** (§4 y §7).
> `PLAN.md` / `PROGRESS.md` (1.0.7) son archivos históricos cerrados y **no se tocan ni se renombran**.

---

## 0. Propósito y enfoque visual (Wispr Flow craft sobre stack nativo Android)

Elevar el acabado visual, táctil y de movimiento de **Aura Transcribe** hasta lograr una sensación tan pulida, legible, serena y fluida como **Wispr Flow**, poniendo el foco principal en la **burbuja flotante y su tarjeta**, y alineando la app principal y sus pantallas secundarias bajo un mismo lenguaje visual.

### Dirección de diseño (`frontend-design` skill + stack Android existente)
- Todo trabajo visual debe aplicar los principios de la skill **`frontend-design`** (`/data/data/com.termux/files/home/.agents/skills/frontend-design/SKILL.md`: jerarquía tipográfica intencional, superficies atmosféricas con profundidad real, bordes hairline limpios, física y microinteracciones fluidas, cero estética genérica) **traducidos estrictamente al lenguaje y arquitectura reales del repo**:
  - **Java 17 puro** (sin Kotlin, sin Jetpack Compose) + layouts XML Android + vistas `Canvas` personalizadas (`WaveformView`, `MicLevelView`).
  - **Material Components 3** (`Theme.Material3.DayNight.NoActionBar` + `DynamicColors`) usando **exclusivamente** tokens `?attr/color*`, `?attr/textAppearance*` y `@dimen/*` en tema claro y oscuro (`values-night/`), sin hexadecimales arbitrarios (salvo scrims e indicadores documentados en `colors.xml`).
  - **Ergonomía y accesibilidad:** targets táctiles ≥ `48dp` (`@dimen/min_touch_target`), soporte real de `TouchExploration`/animaciones reducidas, adaptación `w600dp`/`w840dp` y paridad completa en las **8 locales** (`scripts/check_translations.py`).
  - **Habilidades operativas opcionales:** `termux-godmode` / `wikiskill` solo si hiciera falta diagnóstico de dispositivo o entorno, subordinadas siempre a la prohibición de compilar Gradle/Cargo en Termux ARM64 (`AGENTS.md` §3).

---

## 1. Línea base y frontera de alcance (`main` `5d9e963`)

- **Base verificada:** `v1.0.8` (`versionCode 59`) en `main` (`5d9e963`):
  - **PR `#26`** (`refactor/1.0.8-slim` → `132a2de`): programa de reducción/calidad cerrado en `24 064` líneas de producción (`−25,52 %`).
  - **PR `#27`** (`feat/flow-bubble-redesign` → `b7f04b8`): primera cápsula colapsada de la píldora (`colorSurfaceInverse`, `[X] · waveform · [✓]`).
  - **PR `#28`** → `main` (`5d9e963`): integración completa con `android_release.yml` (`validation_only=true` run `48198048104`) y `Debug APK → Telegram` (`48200398874`) en verde.
- **Métricas de partida en disco:** `24 125` líneas de producción (`17 053` Java + `7 072` Rust), `2 429` líneas en `res/layout/` (14 layouts), `41` en `styles.xml`, `67` archivos en `app/src/test` (`589 @Test`).
- **Regla temporal de versión:** `app/build.gradle.kts` y `RELEASE_NOTES.md` se mantienen en `1.0.8` (`versionCode 59`) durante Fases 1–3 y solo suben a `1.0.9` (`versionCode 60`) en **Fase 4** (cierre) para mantener siempre verde `scripts/check_release_notes.py`.

### LO QUE QUEDA CONGELADO / FUERA DE ALCANCE EN 1.0.9 (ESTRICTO)
1. **IME / Teclado de voz — PROHIBIDO TOCAR:**
   - `RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml` permanecen **100 % intactos**.
   - **Acoplamiento crítico detectado:** `bg_dictation_card.xml` se usa actualmente tanto en `ime_layout.xml:66` como en `overlay_floating_dictation.xml:78`. Al rediseñar la tarjeta flotante en Fase 2 **NUNCA** edites `bg_dictation_card.xml`: crea un drawable nuevo exclusivo del overlay (p. ej. `bg_floating_card.xml`) para que el IME no cambie ni un píxel.
2. **Núcleo Rust y frontera JNI:** `src/`, `crates/`, las 37 declaraciones/exportaciones JNI y nombres de callbacks (`check_jni_parity.py`).
3. **Almacenamiento, credenciales, modelos y servicios de audio/subtítulos:** formato de markers en `filesDir()`, `SecureCredentialStore`, `PostProcessor` / `LocalLlmBridge`, entrega sin modelo GGUF empaquetado (`check_license_docs.py`), manifiesto mono-proceso (`AndroidManifest.xml`), `VoiceRecognitionService` y pipeline `LiveSubtitleService`.
4. **Infraestructura e históricos protegidos:** `scripts/`, `.github/`, `PLAN.md`, `PROGRESS.md`, `LICENSE`, `MODEL_LICENSE.md`, `MODEL_NOTICE.md`, `THIRD_PARTY_NOTICES.md`, `licenses/`.

---

## 2. Fases de ejecución (una ola coherente por commit/push)

### Fase 0 — Baseline, ramas y auditoría visual (**CERRADA**)
- [x] `main` limpio y verde (`5d9e963`, `48198048104` y `48200398874`).
- [x] Rama `feat/v1.0.9` creada desde `main` con `plan.md`, `progress.md`, `AGENTS.md` y `prompt.txt` actualizados.
- [ ] *(Opcional antes de Fase 1)* Auditoría visual en dispositivo físico `A059` (`adb -s 127.0.0.1:5555`, sin alterar volumen) de píldora y tarjeta en apps reales claras y oscuras.

### Fase 1 — Burbuja flotante y forma de onda orgánica estilo Wispr Flow
Objetivo: pasar de una cápsula funcional básica a una píldora flotante táctil, viva y con presencia física impecable sobre cualquier app.
- **`WaveformView.java`:** evolucionar de 5 barras rígidas movidas por un escalar único a una onda orgánica de 7–9 barras (envolvente por barra + variación temporal suave con ataque rápido y decaimiento natural), cero asignaciones en `onDraw()`, animación estable en `60 fps` y degradación estática/suave cuando el sistema tiene `animator_duration_scale == 0` o `TouchExploration`.
- **Píldora colapsada (`bg_dictation_pill.xml`, `overlay_floating_dictation.xml`, `FloatingOverlayService.java`):**
  - Profundidad y separación del fondo mediante elevación limpia y borde `stroke` sutil coherente en claro y oscuro (`?attr/colorSurfaceInverse`, `?attr/colorOutlineVariant` o rol tonal M3 equivalente con contraste garantizado).
  - Diferenciación visual y táctil entre `[X]` (cancelar, superficie neutra sutil) y `[✓]` (confirmar/enviar, acento de envío nítido) conservando targets de `48dp` (`OverlayPillPolicy.showsCancel`/`showsConfirm`), y estado `BUSY` (spinner + cancelación) bien equilibrado visualmente dentro de la cápsula.
  - Transiciones fluidas con interpoladores desacelerados/primavera al cambiar entre reposo (56 dp), idle, cápsula de grabación y confirmación (`ic_check_circle`), compensando el crecimiento cuando la píldora está anclada al borde derecho o al caret (`clampPillToScreen` + anclaje sin saltos visuales).
- **Objetivo de ocultación (`overlay_dismiss_target.xml` / `OverlayDismissTarget.java`):** feedback táctil y de escala/contraste más limpio al acercar la píldora para snooze de 10 minutos.

### Fase 2 — Tarjeta expandida del overlay flotante (desacoplada del IME)
Objetivo: corregir la sensación de tarjeta ancha y semitransparente que deja leer el texto de debajo y trunca la ayuda.
- **Desacoplamiento del IME:** crear `@drawable/bg_floating_card.xml` y asignarlo en `overlay_floating_dictation.xml`, dejando `bg_dictation_card.xml` congelado para `ime_layout.xml`.
- **Legibilidad y profundidad:** ajustar opacidad/backdrop fallback cuando `WindowManager.isCrossWindowBlurEnabled()` es falso (`OverlayTheming.cardSurfaceAlpha`) y definir borde/elevación para que el texto dictado tenga contraste sólido sobre fondos saturados o texto pequeño detrás.
- **Proporciones y jerarquía (`overlay_floating_dictation.xml` + `FloatingOverlayService.java`):**
  - Cabecera compacta y equilibrada (dot de estado/onda/estado breve/`floating_stop_button`/`floating_more_button`), respetando estrictamente `updateStopButtonVisibility` y sin volver clicable el cuerpo de transcripción (`mPanelRoot` / `mPartialScroll`).
  - Permitir hasta 2 líneas limpias en `floating_hint` cuando proceda para evitar truncados abruptos (`…`), pulir `floating_record_row`, el chip/switch `floating_action_strip` y el botón `floating_insert_button`.
  - Transición visual armónica píldora ↔ tarjeta expandida respetando teclado abierto (`handleImeVisibility`) y reposicionamiento al colapsar (`collapsePanel` → `anchorToCaret`).

### Fase 3 — Pulido UI/UX coherente en la app principal y pantallas secundarias
Objetivo: llevar la misma claridad editorial y calma visual a la app principal y ajustes, respetando `DynamicColors`, tablet layouts y los 8 idiomas.
- **`activity_main.xml` + `styles.xml` + `dimens.xml`:**
  - Mejorar jerarquía visual de tarjetas (`AuraCard` o variantes explícitas en `styles.xml`), separar visualmente estado del micrófono/accesibilidad/modelo (chips o insignias limpias) de las acciones primarias vs secundarias (`Button` relleno vs tonal/outlined), evitando listas uniformes de botones pesados.
  - Revisar márgenes verticales, ritmo entre secciones y cabeceras con `MaterialToolbar` consistente en modo claro, oscuro y `w600dp`/`w840dp`.
- **Pantallas secundarias:** alinear `recognize_activity.xml`, `activity_models.xml`, `activity_post_process_settings.xml`, `activity_custom_words.xml`, `activity_live_subtitle.xml`, `activity_accessibility_disclosure.xml` y `transcribe_file_activity.xml` sin romper IDs Java existentes, targets ≥ 48 dp ni cadenas en `strings.xml`.

### Fase 4 — Fluidez sin jank (`StrictMode`), smoke visual en A059 y cierre 1.0.9
- **Fluidez de UI (resolver deuda detectada en A059):** sacar del hilo principal las 2 operaciones síncronas de disco reportadas por `StrictMode` en logcat (`AudioDeviceManager.shouldShowHeadsetIcon` y `FloatingOverlayService.saveBubblePosition`) manteniendo el 100 % de equivalencia semántica y tests verdes.
- **Tests:** añadir cobertura unitaria pura en `app/src/test/` para cualquier nueva lógica pura de estado/geometría/onda (sin debilitar ni saltar tests existentes).
- **Verificación física en `A059` (`adb -s 127.0.0.1:5555`):** capturar y revisar en pantalla real (tema claro y oscuro, apps variadas, sin cambiar volumen ni saltar permisos): píldora reposo/idle/grabación/procesando/confirmación, tarjeta expandida, dismiss/snooze y pantallas principales.
- **Cierre de versión:** subir `app/build.gradle.kts` a `1.0.9` (`versionCode 60`), cerrar sección en `CHANGELOG.md`, redactar `RELEASE_NOTES.md` (125–250 palabras, solo `1.0.9`), validar `Debug APK → Telegram` + `android_release.yml` (`validation_only=true`), abrir PR a `main` y dejar listo tras merge.

---

## 3. Reglas operativas, gates y verificación (recordatorio obligatorio)

- **Host Termux ARM64 (`AGENTS.md` §3):** **NUNCA** ejecutar `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` ni `cargo test` en local. Toda compilación/test/lint/signing corre en GitHub Actions.
- **Local antes de cada push (`set -euo pipefail`):**
  1. `cargo fmt --all -- --check`
  2. `for s in scripts/check_*.py; do python3 "$s"; done`
  3. `for t in scripts/test_*.py; do python3 "$t"; done`
  4. Revisar `git diff --stat` para confirmar que **ni `ime_layout.xml`, ni `RustInputMethodService.java`, ni `bg_dictation_card.xml`, ni `prompt.txt`** están tocados.
- **CI-first:** una ola coherente por push; actualizar `progress.md` en el **mismo commit** que los cambios; un run solo es verde si **ambos** jobs (`🛡️ Verification & Gauntlet Tests` y `🚀 Build & Deploy APK`) terminan en `"success"`.
- **Inmutabilidad técnica (`AGENTS.md` §4 y §6):** `minSdk = 26` (prohibido `List.of()`/`Set.of()`), `multi_stmt == 0`, no añadir/modificar cadenas sin sincronizar las **8 locales**, conservar `volatile int sessionId`, `// SAFETY:` y callbacks JNI intactos.
