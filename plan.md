# plan.md — Reducción de código 1.0.8 (comentarios, code smells, optimización)

> **Estado: en ejecución — Fases S, T, 2 cerradas con CI verde (`47881655241` en `66d5e25`). Fase 4 Ola A1 ejecutada (captura/VAD/pump compartidos, `D52`); Fase 5 (Java + Layouts) REABIERTA para refactorización estructural (`D50` revoca `D48`).**
> Fecha de línea base: 2026-12-05 (`06c9f35`, rama `feat/v1.0.8`) · Último código CI verde confirmado: 2026-12-07 (`66d5e25`, run `47881655241`) · Ola A1: producción **24 340**, gates locales verdes.
> Seguimiento vivo: **`progress.md`** (único tracker). Protocolo de reanudación tras compresión de contexto: **`AGENTS.md` §7**.
> Este archivo es el plan de la 1.0.8. `PLAN.md` y `PROGRESS.md` (mayúsculas) son el registro histórico de la 1.0.7 y **no se tocan ni se renombran**.

---

## 0. Mandato y contrato de equivalencia

Objetivo del usuario: **misma funcionalidad al 100 % respecto a 1.0.7, máximo ahorro real de líneas (objetivo ideal −50 %, ≤ 16 154, o suelo limpio documentado), sin comentarios innecesarios y sin code smells ni código ilegible.**

Reglas duras que gobiernan todo el programa:

1. **Equivalencia conductual, no equivalencia de texto.** Ningún cambio puede alterar: texto transcrito, orden/forma de callbacks, nombres o formato de markers, textos de UI en los 8 locales, códigos de error, tiempos (timeouts, delays, ventanas de snooze), visibilidad de concurrencia (`volatile`/locks), ni el orden de llamadas al sistema (FGS, MediaProjection, AudioRecord, WindowManager).
2. **El ahorro nunca se fabrica.** No se borran tests ni guardas de seguridad sin sustituto, no se bajan aserciones, no se eliminan rutas defensivas load-bearing, no se vacían cuerpos de método, no se usa reflexión ni metaprogramación para esconder líneas. Si un archivo llega a su suelo real, se documenta y el déficit se redistribuye. Ver §2.
3. **Un cambio estructural y un cambio de comportamiento nunca comparten commit.** Verde → transformar → verde → commit.
4. **Los tests son el contrato, no el resultado.** Un test escrito y congelado en la flota final **nunca se edita** salvo `git mv` al promocionarlo desde `tests/pending/`. Si un test y el código discrepan, se corrige el código.
5. **Cero minificación ni compactación sintáctica.** Colapsar llaves de `if/for/while/try`, apilar múltiples sentencias en una sola línea, o crear líneas de >120 caracteres para bajar el conteo de `\n` **está prohibido**. La métrica real vigila tanto `total` como `code_chars` y `gt120`: la reducción debe venir de **eliminar duplicación, simplificar diseño y refactorizar Rust y Java**, nunca de apretar texto.
6. **CI-first (prohibido apilar commits sobre CI en rojo).** Si GitHub Actions falla en cualquier commit, todo trabajo nuevo de refactor queda bloqueado hasta devolver CI a verde.
7. **Contabilidad neta honesta del árbol completo.** Toda clase nueva creada fuera del baseline de 86 archivos suma sus líneas al presupuesto de su clúster (`progress.md` §3.2). No se extraen colaboradores con interfaces `Host` que añadan líneas netas sin eliminar duplicación real o aislar lógica pura crítica.

---

## 1. Línea base y estado verificado (`06c9f35` → `66d5e25` / `5aa6fc3`)

Medición reproducible con el script de §1.3 en `HEAD` (código `66d5e25`, run `47881655241` verde en ambos jobs):

| Ámbito | Baseline (`06c9f35`) | Actual (`66d5e25`) | Δ | Comentarios | Código (líneas) | `code_chars` |
|---|---:|---:|---:|---:|---:|---:|
| Java main (`app/src/main/java`) | 23 782 (60 arch.) | **17 179** (90 arch.: 15 575 base + 1 604 nuevas) | −6 603 (−27,76 %) | 5 682 → **67** | 16 103 → **15 045** | 518 624 → **517 149** |
| Rust `src/` | 6 059 (15 arch.) | **5 084** (15 arch.) | −975 (−16,09 %) | 976 → **52** | 4 628 → **4 439** | 117 576 → **112 103** |
| Rust `crates/` | 2 467 (11 arch.) | **2 077** (11 arch.) | −390 (−15,81 %) | 227 → **7** | 1 992 → **1 826** | 51 026 → **48 452** |
| **Producción (objetivo)** | **32 308 (86)** | **24 340 (116)** | **−7 968 (−24,66 %)** | **6 885 → 126** | **22 723 → 21 310** | **687 226 → 677 704** |
| Java test (`app/src/test`) | 11 176 (47 arch.) | 10 521 (67 arch.) | −655 | 1 216 → 617 | 8 345 → 8 322 | `587 @Test` / `2 031` asserts |
| Pending test (`tests/pending`) | 0 (0 arch.) | **0** (0 arch.) | 0 | 0 | 0 | — |
| `res/layout` — Ola C | 2 662 (14 arch.) | 2 662 (14 arch.) | 0 | **212** | 2 353 | pendiente de Ola C |
| `res/values*/strings.xml` | 6 407 | 6 407 | intocable | — | — | — |

**Lo ya completado y verificado en CI (`47881655241` en `66d5e25`):**
- Fases **S** y **T** cerradas con CI verde (`volatile int sessionId`, `OverlaySnoozeController.clear()`, `FloatingOverlayTest` migrado sin perder aserciones, minificación tóxica revertida con `gt120 = 10` solo URLs/regex, `// SAFETY:` y comentarios whitelist restaurados, guardas de visibilidad/migración/JNI restauradas, `OverlayDismissTargetTest` añadido).
- Fase **4** (`crates/` −206 lín. en `c945c14`; `src/` −117 lín. de micro-dedup) y Fase **5** incrementos 1–2 (`VoiceRecognitionService`, `ReasoningOutput`, `abandonPauseAudio`, `overflowCut`, −67 lín.) verdes en CI (`47881655241`). Sin embargo, **Fase 4 (`src/`) y Fase 5 (Java + Layouts) se REABREN (`D50` revoca `D48`)** porque el ahorro estructural real sigue intacto.
- **Dónde está todo el ahorro grande pendiente:** en **Ola A (`src/*.rs` estructural: 5 120 lín., 72 `.clone()`, captura/VAD/streaming gemelos y funciones >120 lín.)**, **Ola B (consolidación Java estructural: eliminar boilerplate `Host` +229 netas, S11/S8, FQNs y UI wiring en 17 179 lín.)**, y **Ola C (`res/layout/*.xml`: 2 662 lín. con 212 lín. de comentarios XML + estilos Material 3)**.

### 1.1 Archivos que concentran la masa actual (`66d5e25`)

| Java (`17 179` total) | Base | Actual | | Rust (`7 197` total) | Base | Actual |
|---|---:|---:|---|---|---:|---:|
| `FloatingOverlayService` | 3 729 | 2 298 | | `src/subtitle.rs` | 1 467 | 1 201 |
| `RustInputMethodService` | 1 226 | 975 | | `src/engine.rs` | 1 217 | 958 |
| `MainActivity` | 1 187 | 972 | | `src/voice_session.rs` | 845 | 639 |
| `LiveSubtitleService` | 1 280 | 929 | | `src/recog_service.rs` | 773 | 619 |
| `PostProcessor` | 1 382 | 881 | | `crates/aura-core/src/corrector.rs` *(hecho)* | 567 | 440 |
| `PostProcessSettingsActivity` | 1 335 | 870 | | `src/assets.rs` | 426 | 392 |
| `FloatingDictationAccessibilityService` | 1 158 | 776 | | `crates/aura-llm/src/engine.rs` *(hecho)* | 427 | 384 |
| `SettingsManager` | 1 324 | 755 | | `src/corrector.rs` | 322 | 282 |
| `NeuroSymbolicHarness` | 857 | 593 | | `src/transcribe_file.rs` | 233 | 214 |
| `ModelsActivity` | 761 | 584 | | `crates/aura-core/src/context.rs` *(hecho)* | 270 | 213 |
| `TranscribeFileActivity` | 752 | 570 | | `src/audio.rs` | 227 | 219 |
| `AudioDeviceManager` | 699 | 547 | | `src/jni_util.rs` | 237 | 214 |
| 30 colaboradores nuevos (Java) | — | 1 604 | | `crates/aura-llm/src/{sanitize,lib}.rs` *(hecho)* | 423 | 399 |

### 1.2 Los "smells" no son código muerto

No hay features huérfanas (`NeuroSymbolicHarness` lo usa `PostProcessor`; `CorrectionLearner` lo usan IME, overlay y `CustomWordsActivity`). El ahorro real pendiente viene de:
- **Rust `src/` (5 120 lín. totales; 4 485 prod + 635 inline tests):** `src/voice_session.rs` (792) y `src/recog_service.rs` (619) siguen duplicando apertura de stream `cpal`, VAD y `streaming_pump`; quedan **72 `.clone()`** y **6 `env.new_string`** (`jni_util.rs` subió `+10` a 214 con `with_new_string`); y siguen funciones largas en `engine.rs` (958), `subtitle.rs` (1 201) y `assets.rs` (392).
- **Java estructural (17 179 lín. / 90 arch.):** el barrido anterior de bloques literales de 4–6 líneas dejó intactos el boilerplate de interfaces `Host` de 1 solo llamador (`+229` líneas netas entre `OverlayScopeController`, `OverlayDismissTarget`, `LocalModelSettings` y sus hosts), **S11** (`wrapForNight` ×5), **S8**, ~250 nombres totalmente cualificados (`android.widget.*`), spinners/diálogos repetidos entre Activities y duplicación interna de UI en `FloatingOverlayService` (2 298) y actividades grandes.
- **XML (`res/layout/*.xml`, 2 662 lín.):** **212** líneas de comentarios XML narrativos + decenas de tarjetas/títulos/cuerpos/botones repetidos extraíbles a `styles.xml`.

### 1.3 Script de medición (usar en cada checkpoint)

```bash
python3 - <<'EOF'
import os
def scan(d, exts):
    t=c=b=n=cc=gt120=0
    for root,_,fs in os.walk(d):
        for f in fs:
            if f.endswith(exts):
                n+=1
                for line in open(os.path.join(root,f),encoding='utf-8',errors='ignore'):
                    raw=line.rstrip('\n'); s=raw.strip(); t+=1
                    if len(raw)>120: gt120+=1
                    if not s: b+=1
                    elif s.startswith(('//','/*','*','*/')): c+=1
                    else: cc+=len(s)
    return n,t,c,b,cc,gt120
tot=0
for label,d,e in [("java-main","app/src/main/java",('.java',)),
                  ("rust-src","src",('.rs',)),("rust-crates","crates",('.rs',))]:
    n,t,c,b,cc,gt=scan(d,e); tot+=t
    print(f"{label:12} files={n:4d} total={t:6d} comments={c:5d} blank={b:5d} code={t-c-b:6d} code_chars={cc:7d} gt120={gt:4d}")
print(f"{'PRODUCTION':12} total={tot:6d}  target<=16154  now_ratio={tot/32308:.3f}")
EOF
```

---

## 2. Presupuesto de reducción: aritmética honesta

**Umbral contractual ideal:** 32 308 → **≤ 16 154** líneas (−50,0 %).
**Regla de prioridad absoluta:** **código limpio y legible + tests verdes > número arbitrario**. Queda prohibido acercarse a 16 154 mediante minificación o borrando comentarios de contrato. Si el suelo limpio real documentado (tras exprimir `src/*.rs` + consolidación Java + `res/layout`) queda entre **17 200 y 20 000 líneas**, ese suelo documentado archivo por archivo es un cierre legítimo.

### 2.1 Hitos (checkpoints de decisión)

| Hito | Total | Ratio | Qué exige |
|---|---:|---:|---|
| **S (Estabilización)** | 24 766 | −23,3 % | **ALCANZADO (`1c25c74` / `6a82cb1`)**: `volatile`, CI verde, minificación revertida, comentarios whitelist restaurados. |
| **A (Helpers + Clústeres iniciales)** | ≤ 22 600 | −30 % | Cerrar Fase 4 `src/` Clúster 2–3 y primera ola de consolidación neta Java. |
| **B (Rust completo + Java)** | ≤ 19 400 | −40 % | Fase 4 Rust completa (`crates/` + `src/`) + consolidación Java 17 limpia. |
| **C (Objetivo ideal)** | ≤ 16 154 | −50 % | Solo si se alcanza con código limpio, idiomático y legible. |
| **Suelo documentado** | 17 200–20 000 | −38 %..−47 % | Resultado legítimo si `progress.md` demuestra archivo por archivo por qué bajar más degradaría legibilidad o invariantes. |

### 2.2 Presupuesto por clúster (incluyendo archivos nuevos dentro de su clúster)

**Regla de contabilidad:** todo archivo nuevo en `app/src/main/java` tributa al presupuesto de su clúster padre (`progress.md` §3.2):

| # | Clúster | Baseline | Actual (`66d5e25`, incl. nuevos) | Objetivo ideal | Estado real |
|---|---|---:|---:|---:|---|
| C1 | Overlay flotante (`FloatingOverlayService` + 10 nuevos) | 3 729 | 2 298 + 650 = **2 948** | 1 750 | S1/S2/S18 cerrados; quitar `Host` de `Scope`/`Dismiss` + B3 + S8 en Fase 5. |
| C2 | Accessibility (`FloatingDictationAccessibilityService` + `TextFieldSelection`) | 1 158 | 776 + 43 = **819** | 500 | Pendiente de consolidación estructural Ola B4. |
| C3 | IME (`RustInputMethodService`) | 1 226 | **975** | 600 | `abandonPauseAudio()` compartido (11 sitios); S11 + Ola B4 pendientes. |
| C4 | Ajustes y credenciales (`SettingsManager` + 3 + `MarkerStore`) | 2 444 | 1 322 + 42 = **1 364** | 1 150 | Aliases eliminados (`2da59b0`, D47); afinar `SettingsManager` en Ola B4. |
| C5 | Post-proceso (`PostProcessor` + 5 + 6 nuevos incl. `LocalModelSettings`, `ReasoningOutput`) | 3 812 | 2 338 + 471 = **2 809** | 1 800 | `ReasoningOutput` hecho (`−26` netas); quitar `LocalModelSettings.Host` + B4. |
| C6 | Activities (5 + `ModelDownloadProgress`, `SystemBars`) | 3 344 | 2 634 + 64 = **2 698** | 1 550 | `MainActivity` (972), `ModelsActivity` (584), `TranscribeFileActivity` (570) en Ola B2/B4. |
| C7 | Subtítulos y audio (9 + 6 nuevos + `Notifications`) | 3 716 | 2 639 + 270 = **2 909** | 1 750 | `overflowCut` hecho; quitar Javadoc/`@SuppressLint` sin nota + Ola B4. |
| C8 | Cola Java (resto + `NativeLibraries`, `UiNotify`, `RecognitionSessionPolicy`) | 4 353 | 2 593 + 64 = **2 657** | 2 100 | `VoiceRecognitionService` `dispatch` hecho; `CorrectionLearner`/`AppProfileRules` en `SUELO`. |
| | **Java subtotal** | **23 782** | **17 179** *(15 575 + 1 604)* | **11 200** | |
| C9 | **Rust** (26 archivos: `crates/` 2 077 + `src/` 5 084) | **8 526** | **7 161** | **4 950** | `crates/` hecho (`47835428153`); `src/` Ola A1 hecha (`D52`), Ola A2 pendiente. |
| | **TOTAL** | **32 308** | **24 376** | **16 154** | |

---

## 3. Política de comentarios (lista blanca obligatoria)

**Se elimina:** narración del código, cabeceras decorativas, historial inline, código comentado, Javadoc trivial.

**Se conserva (OBLIGATORIO):**
1. Cabeceras de licencia MIT y avisos legales si existieran en el origen.
2. **`// SAFETY:` en cada bloque `unsafe` no-JNI de Rust** (restaurados en `304df64` para `src/assets.rs`, `src/audio.rs`, `src/engine.rs`; mantenerlos al refactorizar `src/`).
3. **Justificación in-situ de cada `@SuppressWarnings`, `@SuppressLint`, `tools:ignore` y `noinspection` (`AGENTS.md` §6).**
4. **Comentarios "por qué" de workarounds de plataforma (máximo 1–2 líneas concisas):** orden FGS `mediaProjection` (Android 14+), `root = null` en `inflate` (`WindowManager`/IME), `TYPE_BLE_SPEAKER` (27) excluido, `pp_default_prompt` en una línea XML por AAPT2, orden síncrono de `migrateIfNeeded` en `App.onCreate`.
5. **Notas de invariante de concurrencia:** `volatile int sessionId` en `OverlaySessionController`, `model_language` re-leído en cada `run()`, doble pasada `att_context_right`, `catch_unwind` + recuperación de mutex envenenado en `transcribe_shared`, callback `cpal` O(1) y `call_and_clear` en JNI.
6. **Punteros concisos (`// ver AGENTS.md §4.4`)** cuando el contrato ya viva allí.

---

## 4. Catálogo de smells con evidencia y estado real (`66d5e25`)

| # | Smell | Estado en `66d5e25` | Evidencia / Trabajo pendiente |
|---|---|---|---|
| S1 | Bloque `findViewById` duplicado en overlay | **Cerrado** | `bindOverlayViews()` en `FloatingOverlayService`. |
| S2 | Método-dios `reapplyTheme()` (242 líneas) | **Cerrado** | `copyChrome()` + `inflateThemedOverlay()`. |
| S3 | `catch (Throwable)` repetido (104 en baseline) | **Evaluado (D47 — 70 abiertos)** | Los restantes son heterogéneos o guardas FGS/`addView` (§7); no forzar `safely()` con lambdas salvo donde simplifique de verdad en Ola B3/B4. |
| S4 | `catch (Throwable)` prohibido en `AudioRecordBridge` | **Cerrado (`7164e06`)** | Acotado a `Exception` y `RuntimeException`. |
| S5 | Método-dios `RustInputMethodService.onCreateInputView()` | **Cerrado** | Dividido en helpers cohesivos. |
| S6 | `MainActivity.startDebugModelDownload()` (206 líneas) | **Cerrado** | `postToUi` + `ModelDownloadProgress`. |
| S7 | God class `FloatingOverlayService` (3 729 → 2 298) + 3 `Host` | **Reabierto (Ola B1/B3)** | 3 interfaces `Host` añaden **+229 netas** de boilerplate (`OverlayScopeController` 187, `OverlayDismissTarget` 164, `LocalModelSettings` 293 + stubs en padres). Quitar `Host` + consolidar UI interna. |
| S8 | Estado paralelo en flags booleanos del overlay | **Abierto (Ola B3)** | Evaluar con tabla de verdad (`mIsResting*`, `mHoldArmed`, `mPillConfirmShowing`, `mSession.*`); nunca se evaluó antes de `D48`. |
| S9 | `SettingsManager` (1 324 → 755) | **Evaluado (D47)** | Aliases duplicados eliminados en `2da59b0`; revisar helpers internos remanentes en Ola B4. |
| S10 | Carga nativa `System.loadLibrary` repetida (16 usos) | **Cerrado** | `NativeLibraries.ensureAsrLoaded()` + `LocalLlmBridge`. |
| S11 | `Context`/inflater temático repetido (`wrapForNight` ×5) | **Abierto (Ola B2)** | Unificar en `ThemePrefs.themedContext`/`themedInflater` entre `FloatingOverlayService` (2×), `OverlayDismissTarget` y `RustInputMethodService` (2×). |
| S12 | `Toast.makeText` repetido + insets | **Cerrado** | `UiNotify` + `SystemBars`. |
| S13 | Builders de notificación/FGS duplicados | **Cerrado** | `Notifications`. |
| S14 | Rust: `.clone()` defensivo y plumbing JNI | **En curso (`crates/` hecho; `src/` reabierto Ola A)** | **`crates/` cerrado (`c945c14`, −206 lín., 3 `.clone()`).** En `src/` siguen **72 `.clone()`** (`voice_session.rs` 24, `subtitle.rs` 15, `engine.rs` 13, `recog_service.rs` 9, `transcribe_file.rs` 7, `corrector.rs` 4) + **6 `env.new_string`** (`assets.rs` 4, `jni_util.rs` 1, `recog_service.rs` 1; `jni_util.rs` engordó `204 → 214`). |
| S15 | Rust: bloques `match`, funciones largas y captura/streaming gemelos | **En curso (`crates/` hecho; `src/` reabierto Ola A)** | Falta unificar apertura `cpal`/VAD/`streaming_pump` entre `voice_session.rs` (792) y `recog_service.rs` (619) + simplificar `subtitle.rs` (1 201), `engine.rs` (958) y `assets.rs` (392). |
| S16 | Métodos Java > 60 líneas | **Cerrado** | 0 métodos top-level > 60 líneas en Java main. |
| S17 | Idiomas Java 17, FQNs, comentarios/supresiones y limpieza | **En curso (Ola B1/B2/C1)** | Quedan ~250 FQNs (`android.widget.*`), spinners/diálogos repetidos, Javadoc fuera de whitelist en `ReasoningOutput.java:3`, `@SuppressLint("MissingPermission")` sin nota en `LiveSubtitleService.java:364`, y **212** líneas de comentarios XML en `res/layout/`. Respetar `minSdk = 26`. |
| S18 | Regresiones de auditoría 2026-12-07 (`volatile`, CI, snooze, whitelist) | **Cerrado (`304df64`..`6a82cb1`)** | `volatile int sessionId`, CI verde (`47881655241` en `66d5e25`), `mSnooze.clear()`, `// SAFETY:` (incluidos 2 completados en `jni_util.rs`/`engine.rs`), indentaciones saneadas. |

---

## 5. Orden obligatorio de fases (estado vivo)

| Fase | Alcance | Estado | Gate de salida |
|---|---|---|---|
| **0** | Inventario y presupuesto | **Cerrada** | `progress.md` con 86 filas + 30 nuevas en §3. |
| **S** | Estabilización y rescate | **Cerrada (`1c25c74`, `6a82cb1`)** | `volatile`, CI verde, minificación revertida, comentarios whitelist restaurados. |
| **T** | Flota de tests y guardas | **Cerrada (`aa724a0`)** | 67 archivos (587 `@Test`, 2 031 asserts), 0 ediciones congeladas, CI verde. |
| **1** | Comentarios y blancos | **Cerrada** | Solo comentarios whitelist + `// SAFETY:`. |
| **2** | Helpers Java | **Cerrada (`2da59b0`, `f80ef68`)** | `NativeLibraries`, `UiNotify`, `SystemBars`, `Notifications`, D47 (`S9`/`S3`). |
| **3** | Métodos-dios Java | **Cerrada** | 0 métodos top-level > 60 líneas. |
| **4** | **Rust (`crates/` → `src/` en Olas A1–A2)** | **Reabierta (`D50` — refactor estructural)** | `crates/` hecho (`c945c14`). Ejecutar **Ola A1** (`audio` + `voice_session` + `recog_service`) y **Ola A2** (`jni_util` + `engine` + `subtitle` + `assets`) con CI verde (`478...` ambos jobs `success`). |
| **5** | **Consolidación estructural Java (`B1`–`B4`) + `res/layout` (`C1`–`C2`)** | **Reabierta (`D50` — refactor estructural)** | Ejecutar **Ola B1–B4** (quitar `Host` +229, S11, UI/FQN, S8 + grandes clases) y **Ola C1–C2** (212 comentarios XML + `styles.xml`). CI verde en cada push. |
| **6** | **Cierre, auditoría final y device smoke (`Ola D`)** | **Final** | Definition of Done §14 completo. |

---

## 6. Fases restantes en detalle (Plan estructural `D50` — Olas A, B, C y D)

**Regla crítica de paridad JNI y `Host`:** `scripts/check_jni_parity.py` lee textualmente los 37 nombres `#[no_mangle] pub unsafe extern "system" fn Java_dev_notune_transcribe_*` en los `.rs` (**PROHIBIDO** generar funciones JNI con macros). Además, **nunca** pushear un commit `docs:` separado sobre una ejecución CI en curso (`D51`): actualizar `progress.md` en el **mismo commit** que el código, y validar en CI con `gh run view <id> --json conclusion,jobs` que **ambos** jobs terminan en `"success"` (`cancelled` NO es verde).

### Ola A — Rust `src/` estructural (`5 120 → ≤ 4 650`, ~−450 líneas reales; 1 push por sub-ola A1 y A2)

1. **Ola A1 — Captura `cpal`, VAD y streaming compartidos (`src/audio.rs`, `src/voice_session.rs`, `src/recog_service.rs`):**
   - `src/audio.rs` (219):
     - Extraer `open_mic_16k_mono(...)` unificando `cpal::default_host` + `default_input_device` + `StreamConfig { channels: 1, sample_rate: SampleRate(16000), .. }` + `build_input_stream` + `s.play()` + `SendStream` entre `voice_session.rs:322-410` y `recog_service.rs:184-235`. Mantener `// SAFETY:` en `SendStream` y `fast_sum_squares`.
     - Extraer `EndpointVad` (`observe(&self, data_len: usize, level: f32) -> bool`) que encapsule `noise_floor_bits`, `speech_started`, `last_voice_ms`, `speech_run_samples`, `started_at` y devuelva `true` **únicamente** en la transición `speech_started: false → true`, unificando `voice_session.rs:352-375` y `recog_service.rs:321-358` con ordenación `Acquire`/`Release` intacta y coste O(1) en callback `cpal`.
   - `src/voice_session.rs` (792, 24 `.clone()`) + `src/recog_service.rs` (619, 9 `.clone()`):
     - Extraer un helper compartido `run_streaming_pump(...)` que unifique el bucle idéntico de espera a `engine::get_engine()`, adquisición bajo `stream_lock`, `attach_current_thread`, `drain` a `local` y restauración mid-stream (`voice_session.rs:414-575` vs `recog_service.rs:399-528`). Eliminar `.clone()` evitables.
     - **TRAMPA CRÍTICA:** `RecogServiceCallbackSafetyTest.java` exige **≥5 `jni_util::call_and_clear(`** en `src/recog_service.rs` y **prohíbe** `env.call_method` crudo en ese archivo.
   - Gate A1: `cargo fmt --all -- --check` + `6/6 check_*.py` (JNI 37) + `10/10 test_*.py` + `progress.md` en el mismo commit → push → esperar ambos jobs `success`.

2. **Ola A2 — JNI compacto y motores centrales (`src/jni_util.rs`, `src/engine.rs`, `src/subtitle.rs`, `src/assets.rs`):**
   - `src/jni_util.rs` (214 → ~145): reemplazar `with_new_string` (que engordó `204 → 214` por wrapping de closures) por un helper compacto `call_str_session(env, obj, method, text, session_id)` para las 3 funciones `(Ljava/lang/String;I)V` y un helper compacto para `notify_status`/`notify_subtitle`. Exigir ahorro neto `< 204`.
   - `src/engine.rs` (958 → ~870): deduplicar las 2 invocaciones idénticas de `Engine::load(...)` en `do_load` (`L882` y `L916`), reducir los 13 `.clone()` innecesarios y descomponer/limpiar `run_stream` (153 lín.) manteniendo `model_language` re-leído por `run()`, reintento de `att_context_right` con `None`, `panic::catch_unwind` + recuperación de mutex envenenado y `// SAFETY:` en `mallopt`.
   - `src/subtitle.rs` (1 201 → ~1 080): factorizar `.lock().unwrap_or_else(|p| p.into_inner())` / checks repetidos de `GENERATION`, limpiar los 15 `.clone()` innecesarios en `initNative` (224 lín.), `run_stream_worker` (129 lín.) y `pushAudio` (125 lín.), preservando las constantes `MAX_FINAL_LAG_SAMPLES = 8s`, `MAX_PARTIAL_LAG_SAMPLES = 3s` y `MAX_PARTIAL_COST_SECS = 2.0`.
   - `src/assets.rs` (392 → ~310): deduplicar llamadas JNI con helpers tipados pequeños (`call_obj`, `call_int`), conservando **intactos** `extract_builtin_model`/`invalidate_builtin_model` (referenciados en `engine.rs:908` y `ModelAvailability`), el cierre determinista de `InputStream` y `let out` en `jni_get_string`.
   - Gate A2: igual que A1 → push → esperar ambos jobs `success`.

### Ola B — Java estructural (`17 179 → ≤ 15 200`, ~−1 500..−2 000 líneas reales; 1 push por sub-ola B1..B4)

- **Regla de hierro de tests en toda Ola B:** `app/src/test/` (67 archivos) es **INTOCABLE**; nunca cambiar firmas públicas o package-private usadas por esos tests. Prohibido `List.of()`/`Set.of()`/`Map.of()` (`minSdk 26`). Prohibida minificación (`gt120 <= 10`, `multi_stmt == 0`); debe bajar tanto `total` como `code_chars`.

1. **Ola B1 — Eliminar boilerplate `interface Host` y deuda whitelist (~−150..−230 netas, 0 tests rotos):**
   - `OverlayScopeController.java` (187 lín., **0 tests**, `+100` netas) + `mScopeHost` (`FloatingOverlayService.java:151-169`): eliminar `interface Host` pasando referencia package-private a `FloatingOverlayService` (o reintegrar si ahorra más neto).
   - `OverlayDismissTarget.java` (164 lín.): `OverlayDismissTargetTest` **SOLO** llama a `static boolean isOverTarget(...)`. Conservar `static isOverTarget(...)` intacto para el test congelado y eliminar `interface Host` + `mDismissHost` (`FloatingOverlayService.java:106-119`).
   - `LocalModelSettings.java` (293 lín., **0 tests**, `+75` netas) + `mLocalModelHost` (`PostProcessSettingsActivity.java:98-113`): eliminar `interface Host` pasando referencia package-private a `PostProcessSettingsActivity`.
   - Limpiar Javadoc fuera de whitelist en `ReasoningOutput.java:3` (conservar `\u003c`/`\u003e`) y añadir justificación concisa en `LiveSubtitleService.java:364` sobre `@SuppressLint("MissingPermission")`.
   - Push + verificar CI ambos jobs `success`.

2. **Ola B2 — Helpers multi-caller reales + S11 + limpieza de FQNs (~−350..−500 netas):**
   - **S11:** añadir `ThemePrefs.themedContext(Context)` / `ThemePrefs.themedInflater(Context)` unificando las 5 copias de `ThemePrefs.wrapForNight(ctx, ThemePrefs.getMode(ctx))` + `DynamicColors` + `LayoutInflater` en `FloatingOverlayService` (2×), `OverlayDismissTarget` y `RustInputMethodService` (2×).
   - **UI multi-caller (`UiNotify` o helper pequeño usado en 4+ Activities):** unificar los **19** `ArrayAdapter` + `OnItemSelectedListener` anónimos repetidos (`ModelsActivity` 7, `PostProcessSettingsActivity` 6, `LiveSubtitleActivity` 4, `MainActivity` 2) y los **14** `MaterialAlertDialogBuilder` repetidos.
   - Reemplazar los ~250 nombres totalmente cualificados (`android.widget.*`, `android.view.*`, `java.util.*`, ej. `MainActivity.java:224-260`) por `import` normales.
   - Push + verificar CI ambos jobs `success`.

3. **Ola B3 — Consolidación estructural de `FloatingOverlayService` (2 298 → ≤ 1 850) y S8 (~−400..−500 netas):**
   - Evaluar **S8** con tabla de verdad real de flags (`mIsResting`, `mIsRestingLeft`, `mIsRestingInPlace`, `mHoldArmed`, `mPillConfirmShowing`, `mSession.*`).
   - Consolidar helpers repetidos (`setVis`, `updateLayout`, `cancelAnimator`, `resolveAttrColor`, `replaceCallback`), reduciendo sus 149 métodos y 80 campos sin perder `volatile int sessionId` ni los guardas `catch (Throwable)` de FGS/`WindowManager` ni `mSnooze.clear()`.
   - Push + verificar CI ambos jobs `success`.

4. **Ola B4 — Consolidación estructural de las demás clases grandes Java (~−400..−700 netas):**
   - Atacar duplicación interna real (wiring de switches/listeners, handlers UI, helpers de diálogo/estado, adapters) en `MainActivity` (972), `RustInputMethodService` (975), `LiveSubtitleService` (929), `PostProcessor` (881), `PostProcessSettingsActivity` (870), `FloatingDictationAccessibilityService` (776), `SettingsManager` (755), `ModelsActivity` (584), `TranscribeFileActivity` (570) y `AudioDeviceManager` (547).
   - Push + verificar CI ambos jobs `success`.

### Ola C — Layouts XML (`app/src/main/res/layout/*.xml`, `2 662 → ≤ 2 200`, ~−400..−460 líneas)

1. **Ola C1 (cero riesgo visual — obligatorio):** eliminar las **212** líneas de comentarios XML narrativos no-whitelist distribuidas en 12 layouts (`overlay_floating_dictation.xml` 62, `activity_main.xml` 36, `ime_layout.xml` 31, etc.), dejando el árbol XML inflado 100 % idéntico byte a byte.
2. **Ola C2 (estilos Material 3 seguros en `app/src/main/res/values/styles.xml`):** extraer únicamente conjuntos 100 % idénticos sin overrides de color ni márgenes conflictivos (`AuraCard`, `AuraCardTitle`, `AuraBodyText`, `AuraCaptionText`, `AuraFullButton`, `AuraCardRow`) conservando intactos todos los `@+id/...`, `?attr/color*`, touch targets ≥ 48 dp, y **sin tocar `res/values*/strings.xml`**.
3. Push + verificar `scripts/check_translations.py` y CI ambos jobs `success`.

### Ola D — Fase 6: Cierre y verificación final

1. Re-auditar §3 (comentarios whitelist + `// SAFETY:`), §4 (S1–S18 cerrados o documentados), §12 (`--follow` `^(A|M) > 1` vacío), `code_chars` y `gt120`.
2. Correr los **6** gates `scripts/check_*.py` + **10** `scripts/test_*.py` + `cargo fmt --all -- --check` + CI (`debug_telegram.yml` y `android_release.yml` con `workflow_dispatch` `validation_only=true`), confirmando verde total.
3. Registrar en `progress.md` §7 las pruebas manuales pendientes en dispositivo arm64 físico.
4. Añadir entrada de resumen en `CHANGELOG.md` solo si procede cerrar el PR.

---

## 7. Invariantes intocables (lista de "no optimizar")

Contratos de `AGENTS.md` que **nunca** se modifican aunque parezcan smells:

1. `AndroidManifest.xml` sin `android:process` (invariante mono-proceso).
2. **37** declaraciones JNI con paridad exacta, explícitas en texto fuente (sin macros) y nombres `Java_dev_notune_transcribe_*`.
3. Nombres y firmas de callbacks: `onStatusUpdate`, `onTextTranscribed`, `onAudioLevel`, `onRmsChanged`, `onSubtitleText`, `onPartialText`, `onAutoStop`.
4. Orden de carga: `c++_shared` → motor (`android_transcribe_app` / `aura_llm`).
5. `panic::catch_unwind` + recuperación de mutex envenenado en `transcribe_shared`.
6. `Engine` re-lee `model_language` en cada `run()`; reintento de `att_context_right` con `None`.
7. Nombres, semántica y atomicidad de todos los markers de `filesDir()`.
8. `pp_api_key_enc` cifrado + `CredentialOperations` fuera del hilo principal.
9. `MAX_FINAL_LAG_SAMPLES=8s`, `MAX_PARTIAL_LAG_SAMPLES=3s`, `MAX_PARTIAL_COST_SECS=2.0` y el orden FGS `mediaProjection`.
10. `pp_default_prompt` / `pp_style_*` en **una sola línea XML** con `\n`.
11. Touch targets mínimo 48 dp; `resultPending` como única fuente de verdad para `ime_cancel`.
12. 8 locales completos; `scripts/check_translations.py` verde.
13. `kotlin-stdlib` `1.8.22` constraint; `lintDebug` con `abortOnError=true`.
14. Textos legales byte-idénticos a sus copias empaquetadas; SHA-256 del modelo y revisión de Hugging Face sincronizados.
15. `RELEASE_NOTES.md`: 125–250 palabras, solo la versión publicada.
16. **Compatibilidad runtime `minSdk = 26`:** en Java main no usar APIs de librería estándar introducidas después de API 26 (`List.of`, `Set.of`, etc.) sin verificar desugaring/lint.

---

## 8. Verificación (este host es Termux arm64, sin KVM)

- **Prohibido en local (`AGENTS.md` §3):** `cargo build`, `cargo check`, `cargo ndk`, `cargo test` (y evitar cargas nativas Gradle pesadas; toda compilación arm64 y suite Rust corre en GitHub Actions).
- **Permitido en local:** `cargo fmt --all` / `--check`, todos los `python3 scripts/check_*.py` (6 gates) y `scripts/test_*.py` (10 self-tests), `cmp`, `git`, medición §1.3, auditoría `--follow` de tests. (Si se necesita reproducir un fallo JVM/lint puntual, en este host hay JDK 21 + Android SDK, pero el gate oficial sigue siendo GitHub Actions.)
- **Obligatorio en CI (GitHub Actions — `gh` SÍ está autenticado en este host):** comprobar con `gh run list --branch refactor/1.0.8-slim` y `gh run view <id> --json conclusion,jobs` tras **cada** ola A1–A2 y B1–C2. Un run SOLO está verde cuando **ambos** jobs (`🛡️ Verification & Gauntlet Tests` y `🚀 Build & Deploy APK`) terminan en `"success"` (`cancelled` NO es verde).
- **Regla anti-cancelación (`D51`):** nunca pushear un commit `docs:` suelto mientras el run de código siga ejecutándose (cancela el build por concurrencia y quema cuota de egress de caché). Actualizar `progress.md` en el **mismo commit** que el código. Si GitHub falla por cuota de egress o Maven Central `429 Too Many Requests` en `Generate resolved Gradle dependency license report`, esperar brevemente y reintentar una vez con `gh run rerun <id> --failed`.

---

## 9. Riesgos y rollback

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Data race en callbacks JNI/audio | Media | Crítico | `volatile` obligatorio en contadores/flags leídos entre hilos (`SessionIdVisibilityTest`). |
| Macros Rust rompiendo `check_jni_parity.py` | Alta | Alto | Dejar las 37 funciones `#[no_mangle] pub unsafe extern "system" fn` explícitas; compartir helpers dentro del cuerpo. |
| Romper `RecogServiceCallbackSafetyTest` al refactorizar `recog_service.rs` | Media | Alto | Enrutar todo callback por `jni_util::call_and_clear` (sin `env.call_method` crudo). |
| Rust roto sin compilación local | Alta | Alto | 1 clúster Rust por push + espera activa a CI verde (`cargo test` + `cargo-ndk`). |
| `NewApi` por APIs JDK 11+ en `minSdk 26` | Media | Medio | Evitar `List.of`/`Set.of` y comprobar `lintDebug` en CI. |
| Minificación o boilerplate `Host` inflando LOC | Media | Alto | Vigilar `code_chars`, `gt120` y contabilidad neta §3.2; calidad > número. |

---

## 10. Commits y PRs

- Rama: `refactor/1.0.8-slim`.
- Formato: imperativo en inglés sin punto final (`fix:`, `refactor:`, `test:`, `docs:`, `chore:`).
- Granularidad: un clúster/módulo por commit, actualizando `progress.md` en el mismo commit.

---

## 11. Fuera de alcance (explícito)

- `app/src/androidTest/**`, `res/values*/strings.xml`, `scripts/**`, `.github/workflows/**`, `app/build.gradle.kts`, `Cargo.toml`, versiones fijadas, `PLAN.md` y `PROGRESS.md` (1.0.7), borrar features para ahorrar líneas.

---

## 12. Flota de tests: reglas de inmutabilidad y auditoría

- **Auditoría real de inmutabilidad (usar `--follow` para rastrear `git mv` sin falsos positivos en la reescritura inicial):**
  ```bash
  for f in $(git ls-files 'app/src/test/**/*.java' 'tests/pending/**/*.java'); do
    n=$(git log --follow --name-status --format="" 06c9f35..HEAD -- "$f" | grep -cE '^(A|M)' || true)
    [ "$n" -gt 1 ] && echo "EDITED ${n}x $f"
  done
  ```
- **Tests heredados ricos (`PostProcessorTest`, `Credential*Test`, `SubtitleTranslationPipelineTest`, etc.):** se conservan intactos mientras compilen y pasen; su tamaño no cuenta para el −50 % de producción.

---

## 13. Contrato de API objetivo (actualizado)

- **Sobreviven (con sus APIs públicas/package usadas por los tests):**
  `PostProcessor`, `PostProcessConfiguration`, `PromptProfiles`, `SettingsManager`, `NeuroSymbolicHarness`, `CorrectionLearner`, `SecureCredentialStore`, `CredentialOperations`, `MarkerFileHelper`, `ModelImportHelper`, `FileAudioChunks`, `DictationSessionLimit`, `DeviceMemoryPolicy`, `DeviceStorage`, `AudioRoutingPolicy`, `AudioDeviceManager`, `AudioRecordBridge`, `SourceLanguageResolver`, `SubtitleDisplayStabilizer`, `SubtitleContextWindow`, `OnDeviceSubtitleTranslator`, `InputFieldHeuristic`, `OverlayPillPolicy`, `OverlayScopePolicy`, `OverlayAnchorPolicy`, `ThemePrefs`, `App`.
- **Costuras creadas (`30` archivos Java):**
  `CaptionSegmentBuffer`, `CaptionWindow`, `CommittedTranscript`, `CredentialRedaction`, `HttpErrorText`, `LocalModelSettings` *(0 tests congelados)*, `MarkerStore`, `ModelDownloadProgress`, `NativeLibraries`, `Notifications`, `OverlayBubblePosition`, `OverlayDelivery`, `OverlayDismissTarget` *(el test congelado solo llama a `static isOverTarget`)*, `OverlayGestures`, `OverlayNotifications`, `OverlayScopeController` *(0 tests congelados)*, `OverlaySessionController` (`volatile int sessionId`), `OverlaySnoozeController`, `OverlayTheming`, `OverlayWindowGeometry`, `PromptTemplate`, `ProviderEndpoint`, `ReasoningOutput`, `RecognitionSessionPolicy`, `SubtitlePartialPolicy`, `SubtitleTextMetrics`, `SubtitleTranslationQueue`, `SystemBars`, `TextFieldSelection`, `UiNotify`.

---

## 14. Definition of Done

1. **CI 100 % verde** en GitHub Actions (`debug_telegram` + `android_release` `validation_only=true`) sobre el commit final (`testDebugUnitTest`, `lintDebug`, build nativo arm64, `cargo test`/`clippy`).
2. **Estabilidad y equivalencia 100 %:** 0 data races (`volatile` en todos los IDs de sesión), 0 fugas de estado, todos los invariantes de §7 intactos.
3. **Calidad real de código:** 0 líneas minificadas (sin bloques multi-sentencia ni líneas >120 chars salvo URLs/literales), Rust realmente refactorizado (`crates/` y `src/`), consolidación limpia en Java y `res/layout`, reducción neta sustancial de producción (≤ 16 154 si es limpio, o suelo real documentado archivo por archivo).
4. **Comentarios whitelist intactos:** todos los `// SAFETY:` en `unsafe`, justificaciones de `@SuppressWarnings`/`@SuppressLint`/`tools:ignore` y workarounds críticos presentes.
5. **Flota de tests coherente:** 67+ archivos verdes, 0 ediciones ilegales a tests congelados (`--follow` `^(A|M) > 1` vacío).
6. **Los 6 gates Python + 10 self-tests + `cargo fmt --all -- --check` verdes** (`verify_artifact_notices` y `verify_signing_identity` verdes en CI).
7. **Smoke manual en dispositivo arm64** anotado en `progress.md` §7.
8. `AGENTS.md`, `plan.md`, `progress.md` 100 % sincronizados con las cifras reales en disco.
