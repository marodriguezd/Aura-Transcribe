# plan.md — Reducción de código 1.0.8 (comentarios, code smells, optimización)

> **Estado: en ejecución — Fases S, T, 2 y Fase 4 completa (`crates/` + `src/`) cerradas con CI verde (`47857546501` en `04b2c4d`).**
> Fecha de línea base: 2026-12-05 (`06c9f35`, rama `feat/v1.0.8`) · Checkpoint actual: 2026-12-07 (`04b2c4d`, rama `refactor/1.0.8-slim`, CI verde `47857546501`).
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

## 1. Línea base y estado verificado (`06c9f35` → `c945c14`)

Medición reproducible con el script de §1.3 tras cerrar Wave 1 (`c945c14`, run `47835428153` verde):

| Ámbito | Baseline (`06c9f35`) | Actual (`c945c14`) | Δ | Comentarios | Código (líneas) | `code_chars` |
|---|---:|---:|---:|---:|---:|---:|
| Java main (`app/src/main/java`) | 23 782 (60 arch.) | **17 176** (90 arch.) | −6 606 (−27,8 %) | 5 682 → **66** | 16 103 → 15 104 | 518 624 → 517 033 |
| Rust `src/` | 6 059 (15 arch.) | **5 120** (15 arch.) | −939 (−15,5 %) | 1 013 → **57** | 4 591 → **4 464 (−2,8 %)** | 115 956 → **113 499** |
| Rust `crates/` | 2 467 (11 arch.) | **2 077** (11 arch.) | −390 (−15,8 %) | 232 → **7** | 1 987 → **1 826 (−8,1 %)** | 50 881 → **48 452 (−2 429)** |
| **Producción (objetivo)** | **32 308 (86)** | **24 373 (116)** | **−7 935 (−24,56 %)** | **6 927 → 130** | **22 681 → 21 394** | **685 461 → 678 990** |
| Java test (`app/src/test`) | 11 176 (47 arch.) | 10 521 (67 arch.) | −655 | 1 216 → 617 | 8 345 → 8 322 | `587 @Test` / `2 031` asserts |
| Pending test (`tests/pending`) | 0 (0 arch.) | **0** (0 arch.) | 0 | 0 | 0 | — |
| `res/layout` — fase 5 | 2 662 (14 arch.) | 2 662 (14 arch.) | 0 | 0 | 2 353 | pendiente de Fase 5 |
| `res/values*/strings.xml` | 6 407 | 6 407 | intocable | — | — | — |

**Lo ya completado y verificado en CI (`47835428153`):**
- Fases **S** y **T** cerradas con CI verde (`volatile int sessionId`, `OverlaySnoozeController.clear()`, `FloatingOverlayTest` migrado sin perder aserciones, minificación tóxica revertida con `gt120 = 10` solo URLs/regex, `// SAFETY:` y comentarios whitelist restaurados, guardas de visibilidad/migración/JNI restauradas, `OverlayDismissTargetTest` añadido).
- Fase **4 completa (`crates/` + `src/`)** refactorizada y verde en CI (`47857546501`): `crates` 2 283 → 2 077 y `src` 5 237 → 5 120.
- **Dónde está todo el ahorro grande pendiente:** en la **consolidación neta de las clases Java grandes** (`17 246` líneas sin minificar) y en **`res/layout/*.xml`** (`2 661` líneas).

### 1.1 Archivos que concentran la masa actual (`c945c14`)

| Java (`17 246` total) | Base | Actual | | Rust (`7 197` total) | Base | Actual |
|---|---:|---:|---|---|---:|---:|
| `FloatingOverlayService` | 3 729 | 2 298 | | `src/subtitle.rs` | 1 467 | 1 201 |
| `RustInputMethodService` | 1 226 | 1 001 | | `src/engine.rs` | 1 217 | 958 |
| `MainActivity` | 1 187 | 972 | | `src/voice_session.rs` | 845 | 792 |
| `LiveSubtitleService` | 1 280 | 936 | | `src/recog_service.rs` | 773 | 619 |
| `PostProcessor` | 1 382 | 881 | | `crates/aura-core/src/corrector.rs` *(hecho)* | 567 | 440 |
| `PostProcessSettingsActivity` | 1 335 | 870 | | `src/assets.rs` | 426 | 392 |
| `FloatingDictationAccessibilityService` | 1 158 | 776 | | `crates/aura-llm/src/engine.rs` *(hecho)* | 427 | 384 |
| `SettingsManager` | 1 324 | 755 | | `src/corrector.rs` | 322 | 282 |
| `NeuroSymbolicHarness` | 857 | 628 | | `src/transcribe_file.rs` | 233 | 214 |
| `ModelsActivity` | 761 | 584 | | `crates/aura-core/src/context.rs` *(hecho)* | 270 | 213 |
| `TranscribeFileActivity` | 752 | 570 | | `src/audio.rs` | 227 | 219 |
| `AudioDeviceManager` | 699 | 547 | | `src/jni_util.rs` | 237 | 214 |
| 29 colaboradores nuevos (Java) | — | 1 560 | | `crates/aura-llm/src/{sanitize,lib}.rs` *(hecho)* | 423 | 399 |

### 1.2 Los "smells" no son código muerto

No hay features huérfanas (`NeuroSymbolicHarness` lo usa `PostProcessor`; `CorrectionLearner` lo usan IME, overlay y `CustomWordsActivity`). El ahorro real pendiente viene de:
- **Rust `src/` (`4 591` líneas de código intactas):** helpers JNI compartidos en `jni_util.rs`, extracción de `VoiceSessionSlot` entre `floating.rs`/`ime.rs`/`recognize.rs` manteniendo explícitos los símbolos JNI, reducción de los **82 `.clone()`** y partición limpia de `engine.rs`, `subtitle.rs`, `voice_session.rs` y `recog_service.rs`.
- **Java Fase 5 (sin `Host`-bloat ni minificación):** reducción real de duplicación interna en UI/diálogos/listeners/adaptadores de las 10 clases grandes y consolidación de `res/layout/*.xml` en `styles.xml`.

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

| # | Clúster | Baseline | Actual (`c945c14`, incl. nuevos) | Objetivo ideal | Estado real |
|---|---|---:|---:|---:|---|
| C1 | Overlay flotante (`FloatingOverlayService` + 10 nuevos) | 3 729 | 2 298 + 592 = **2 890** | 1 750 | S1/S2/S18 cerrados; consolidar duplicación UI interna en Fase 5 (sin más `Host`). |
| C2 | Accessibility (`FloatingDictationAccessibilityService` + `TextFieldSelection`) | 1 158 | 776 + 43 = **819** | 500 | Pendiente de consolidación Fase 5. |
| C3 | IME (`RustInputMethodService`) | 1 226 | **975** | 600 | `abandonPauseAudio()` compartido (11 sitios); resto en Fase 5. |
| C4 | Ajustes y credenciales (`SettingsManager` + 3 + `MarkerStore`) | 2 444 | 1 114 + 42 = **1 156** | 1 150 | **En objetivo** tras eliminar aliases duplicados (`2da59b0`, D47). |
| C5 | Post-proceso (`PostProcessor` + 5 + 5 nuevos incl. `LocalModelSettings`) | 3 812 | 2 266 + 427 = **2 693** | 1 800 | `PostProcessor` (881) y `PostProcessSettingsActivity` (870) en Fase 5. |
| C6 | Activities (5 + `ModelDownloadProgress`, `SystemBars`) | 3 344 | 2 634 + 64 = **2 698** | 1 550 | `MainActivity` (972), `ModelsActivity` (584), `TranscribeFileActivity` (570) en Fase 5. |
| C7 | Subtítulos y audio (9 + 6 nuevos + `Notifications`) | 3 715 | 2 419 + 239 = **2 658** | 1 750 | `LiveSubtitleService` (929) y `AudioDeviceManager` (547) en Fase 5; `overflowCut` compartido. |
| C8 | Cola Java (resto + `NativeLibraries`, `UiNotify`, `RecognitionSessionPolicy`) | 4 354 | 2 101 + 64 = **2 165** | 2 100 | `CorrectionLearner`/`AppProfileRules` en `SUELO`; resto cercano a objetivo. |
| | **Java subtotal** | **23 782** | **17 246** | **11 200** | |
| C9 | **Rust** (26 archivos: `crates/` 2 077 + `src/` 5 120) | **8 526** | **7 197** | **4 950** | **Fase 4 cerrada y verde en CI** (`47857546501`): `crates` −206, `src` −117. |
| | **TOTAL** | **32 308** | **24 373** | **16 154** | |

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

## 4. Catálogo de smells con evidencia y estado real (`c945c14`)

| # | Smell | Estado en `c945c14` | Evidencia / Trabajo pendiente |
|---|---|---|---|
| S1 | Bloque `findViewById` duplicado en overlay | **Cerrado** | `bindOverlayViews()` en `FloatingOverlayService`. |
| S2 | Método-dios `reapplyTheme()` (242 líneas) | **Cerrado** | `copyChrome()` + `inflateThemedOverlay()`. |
| S3 | `catch (Throwable)` repetido (104 en baseline) | **Evaluado (D47 — 70 abiertos)** | Los restantes son heterogéneos o guardas FGS/`addView` (§7); no forzar `safely()` con lambdas salvo donde simplifique de verdad en Fase 5. |
| S4 | `catch (Throwable)` prohibido en `AudioRecordBridge` | **Cerrado (`7164e06`)** | Acotado a `Exception` y `RuntimeException`. |
| S5 | Método-dios `RustInputMethodService.onCreateInputView()` | **Cerrado** | Dividido en helpers cohesivos. |
| S6 | `MainActivity.startDebugModelDownload()` (206 líneas) | **Cerrado** | `postToUi` + `ModelDownloadProgress`. |
| S7 | God class `FloatingOverlayService` (3 729 → 2 298) | **Parcial (Fase 5)** | Colaboradores extraídos. Pendiente reducir duplicación interna de tarjeta/anclaje/listeners **exigiendo ahorro neto de líneas (sin más `Host`)**. |
| S8 | Estado paralelo en flags booleanos del overlay | **Abierto (Fase 5)** | Evaluar con tabla de verdad; no forzar si rompe semántica. |
| S9 | `SettingsManager` (1 324 → 755) | **Cerrado (D47)** | Aliases duplicados eliminados en `2da59b0`; lectura/escritura ya pasa por `readMarker`/`writeMarker`/`readFlagMarker` + `MarkerStore`. |
| S10 | Carga nativa `System.loadLibrary` repetida (16 usos) | **Cerrado** | `NativeLibraries.ensureAsrLoaded()` + `LocalLlmBridge`. |
| S11 | `Context`/inflater temático repetido | **Abierto (Fase 5)** | Evaluar `ThemePrefs.themedInflater` en IME, overlay y `OverlayDismissTarget`. |
| S12 | `Toast.makeText` repetido + insets | **Cerrado** | `UiNotify` + `SystemBars`. |
| S13 | Builders de notificación/FGS duplicados | **Cerrado** | `Notifications`. |
| S14 | Rust: `.clone()` defensivo y plumbing JNI | **En curso (Clúster 1 hecho)** | **`crates/` cerrado (`c945c14`, −206 lín.).** Quedan en `src/`: **82 `.clone()`** (`voice_session.rs` 27, `subtitle.rs` 16, `recog_service.rs` 14, `engine.rs` 12, `transcribe_file.rs` 9, `corrector.rs` 4) + **11 `env.new_string`** (`jni_util.rs` 5, `assets.rs` 4, `recog_service.rs` 2). |
| S15 | Rust: bloques `match` y funciones largas | **En curso (Clúster 1 hecho)** | **`crates/` cerrado (`c945c14`).** Quedan en `src/`: `subtitle.rs` (1 210), `engine.rs` (972), `voice_session.rs` (765), `recog_service.rs` (672), `assets.rs` (395), `corrector.rs` (282), `transcribe_file.rs` (229), `audio.rs` (211). |
| S16 | Métodos Java > 60 líneas | **Cerrado** | 0 métodos top-level > 60 líneas en Java main. |
| S17 | Idiomas Java 17 y limpieza | **En curso (Fase 5)** | Minificación revertida en Fase S (`gt120 = 10` solo URLs/regex). Aplicar Java 17 limpio en Fase 5 **respetando `minSdk = 26`**. |
| S18 | Regresiones de auditoría 2026-12-07 (`volatile`, CI, snooze, whitelist) | **Cerrado (`304df64`..`6a82cb1`)** | `volatile int sessionId`, CI verde, `mSnooze.clear()`, `// SAFETY:` y `@SuppressWarnings` restaurados, indentaciones saneadas. |

---

## 5. Orden obligatorio de fases (estado vivo)

| Fase | Alcance | Estado | Gate de salida |
|---|---|---|---|
| **0** | Inventario y presupuesto | **Cerrada** | `progress.md` con 86 filas + 29 nuevas en §3. |
| **S** | Estabilización y rescate | **Cerrada (`1c25c74`, `6a82cb1`)** | `volatile`, CI verde, minificación revertida, comentarios whitelist restaurados. |
| **T** | Flota de tests y guardas | **Cerrada (`aa724a0`)** | 67 archivos (587 `@Test`, 2 031 asserts), 0 ediciones congeladas, CI verde. |
| **1** | Comentarios y blancos | **Cerrada** | Solo comentarios whitelist + `// SAFETY:`. |
| **2** | Helpers Java | **Cerrada (`2da59b0`, `f80ef68`)** | `NativeLibraries`, `UiNotify`, `SystemBars`, `Notifications`, D47 (`S9`/`S3`). |
| **3** | Métodos-dios Java | **Cerrada** | 0 métodos top-level > 60 líneas. |
| **4** | **Rust (`crates/` → `src/` en 4 clústeres)** | **Cerrada** | Clústeres 1–4 verdes en CI (último: `47857546501` en `04b2c4d`). `crates` 2 077 + `src` 5 120 = 7 197 líneas. |
| **5** | **Consolidación Java neta + `res/layout`** | **En curso (incrementos 1–2: `VoiceRecognitionService`, `ReasoningOutput`, `RustInputMethodService`, `LiveSubtitleService`)** | Reducción neta real en las 10 clases grandes + `styles.xml` en layouts + S8/S11. CI verde. |
| **6** | **Cierre, auditoría final y device smoke** | **Final** | Definition of Done §14 completo. |

---

## 6. Fases restantes en detalle

### Fase 4 — Rust `src/` (Clústeres 2, 3 y 4; máximo 1 clúster por push a CI)

**Regla crítica de paridad JNI:** `scripts/check_jni_parity.py` lee textualmente los nombres `#[no_mangle] pub unsafe extern "system" fn Java_dev_notune_transcribe_*` en los archivos `.rs`. **PROHIBIDO generar funciones JNI con macros**; deja siempre las 37 firmas explícitas.

1. **Clúster 2 (`src/` pequeños y medianos — hacer primero):**
   - `src/jni_util.rs` (204 lín.): extraer un helper `call_with_string(env, obj, method, sig, value, extra_args, context)` que unifique `notify_status`, `notify_status_with_session`, `notify_text_with_session`, `notify_partial_with_session` y `notify_subtitle` (las 5 repiten exactamente el mismo `match env.new_string(...)` + `call_and_clear` + `clear_exception`).
   - `src/floating.rs` (81) + `src/ime.rs` (80) + `src/recognize.rs` (72): compartir el manejo del `Mutex<Option<VoiceSessionState>>` (p. ej. un wrapper/slot `VoiceSessionSlot` en `voice_session.rs` con `init`/`cleanup`/`with_active`) para que los 18 entrypoints JNI explícitos queden de 1–2 líneas cada uno (conservando `clear_ephemeral_context` donde corresponda según cada superficie).
   - `src/assets.rs` (395), `src/corrector.rs` (282), `src/transcribe_file.rs` (229), `src/audio.rs` (211): eliminar `.clone()` innecesarios (`transcribe_file.rs` tiene 9, `corrector.rs` 4), simplificar boilerplate JNI de `assets.rs` (`new_string` / buffers) preservando determinismo al cerrar streams Java, errores y `// SAFETY:`.
   - Verificar `cargo fmt --all -- --check`, `scripts/check_jni_parity.py` (37), `tests/RecogServiceCallbackSafetyTest`, actualizar `progress.md`, push y **esperar CI verde (`478...`)**.
2. **Clúster 3 (`src/voice_session.rs` + `src/recog_service.rs`):**
   - `src/voice_session.rs` (765 lín., **27 `.clone()`**) + `src/recog_service.rs` (672 lín., **14 `.clone()`**, 2 `env.new_string`).
   - Reducir clonados de `Arc`/`String`/`Vec` innecesarios usando borrows/referencias, extraer helpers limpios para callbacks y apertura de stream.
   - **PITFALL:** `RecogServiceCallbackSafetyTest.java` exige que **todos** los callbacks de `src/recog_service.rs` pasen por `jni_util::call_and_clear` (o `notify_*`) y prohíbe `env.call_method` crudo en `recog_service.rs`. Mantener callback `cpal` O(1) y `SendStream` `// SAFETY:`.
   - Push y **esperar CI verde**.
3. **Clúster 4 (`src/engine.rs` + `src/subtitle.rs`):**
   - `src/engine.rs` (972 lín., **12 `.clone()`**) + `src/subtitle.rs` (1 210 lín., **16 `.clone()`**).
   - Extraer funciones pequeñas y limpias para ramas `match` repetidas, estados de pipeline/decodificación y construcción de resultados sin alterar semántica ni orden.
   - Mantener intactos: re-lectura de `model_language` en cada `run()`, reintento de `att_context_right` con `None`, `panic::catch_unwind` + recuperación de mutex envenenado, `MAX_FINAL_LAG_SAMPLES`/`MAX_PARTIAL_LAG_SAMPLES`/`MAX_PARTIAL_COST_SECS`, y todos los `// SAFETY:`.
   - Push y **esperar CI verde**.

### Fase 5 — Consolidación Java neta y Layouts (`res/layout`)

1. **Principio anti-bloat y compatibilidad `minSdk = 26`:**
   - En `FloatingOverlayService` (2 298), `RustInputMethodService` (1 001), `MainActivity` (972), `LiveSubtitleService` (936), `PostProcessor` (881), `PostProcessSettingsActivity` (870), `FloatingDictationAccessibilityService` (776), `SettingsManager` (755), `ModelsActivity` (584), `TranscribeFileActivity` (570), `AudioDeviceManager` (547): buscar **ahorro neto real** eliminando lógica duplicada de UI, listeners, diálogos, spinners, adaptadores o bindings entre métodos hermanos.
   - **Prohibido:** crear nuevas clases `Host` con interfaces de 10–15 métodos que suman más boilerplate del que ahorran, o minificar sentencias en una sola línea (>120 cols o multi-sentencia).
   - **Cuidado `minSdk = 26`:** nunca introducir `List.of()`, `Set.of()`, `Map.of()` ni APIs JDK 11+ no soportadas en API 26 (`lintDebug` falla en `NewApi`).
2. **Evaluar S8 y S11:**
   - **S8:** solo si existe una tabla de verdad idéntica que simplifique flags paralelos de `FloatingOverlayService`; si no, documentar y cerrar.
   - **S11 (`ThemePrefs.themedInflater`):** unificar inflado temático (`FloatingOverlayService`, `RustInputMethodService`, `OverlayDismissTarget`) solo si produce ahorro neto limpio.
3. **Layouts (`app/src/main/res/layout/*.xml`, 2 662 líneas):**
   - Los archivos con más masa son `activity_main.xml` (907), `overlay_floating_dictation.xml` (326), `activity_models.xml` (299), `activity_post_process_settings.xml` (252), `ime_layout.xml` (218).
   - Extraer conjuntos repetidos de atributos (botones, tarjetas, filas de ajustes, divisores, iconos, textos) a `app/src/main/res/values/styles.xml`, manteniendo 100 % idénticos los `@+id/...`, apariencia visual, `?attr/color*` tokens, touch targets ≥ 48 dp, y **sin tocar `res/values*/strings.xml`**.

### Fase 6 — Cierre

1. Re-auditar §3 (comentarios whitelist + `// SAFETY:`), §4 (S1–S18 cerrados o justificados), §12 (`--follow` `^(A|M) > 1` vacío), `code_chars` y `gt120`.
2. Correr los 6 gates `scripts/check_*.py` + 10 `scripts/test_*.py` + `cargo fmt --all -- --check` + CI (`debug_telegram.yml` y `android_release.yml` con `workflow_dispatch` `validation_only=true`).
3. Registrar en `progress.md` §7 las pruebas manuales en dispositivo arm64 físico (o marcar pendiente para verificación humana en hardware real).
4. Actualizar `AGENTS.md` §7 y añadir entrada de resumen en `CHANGELOG.md` solo si procede cerrar el PR.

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
- **Obligatorio en CI (GitHub Actions):** `gh run list` / `gh run view <id>` debe comprobarse tras **cada** clúster de Fase 4 (Rust) y cada hito de Fase 5. Nunca acumular commits con CI rojo.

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
- **Costuras creadas (`29` archivos Java):**
  `CaptionSegmentBuffer`, `CaptionWindow`, `CommittedTranscript`, `CredentialRedaction`, `HttpErrorText`, `LocalModelSettings`, `MarkerStore`, `ModelDownloadProgress`, `NativeLibraries`, `Notifications`, `OverlayBubblePosition`, `OverlayDelivery`, `OverlayDismissTarget`, `OverlayGestures`, `OverlayNotifications`, `OverlayScopeController`, `OverlaySessionController` (`volatile int sessionId`), `OverlaySnoozeController`, `OverlayTheming`, `OverlayWindowGeometry`, `PromptTemplate`, `ProviderEndpoint`, `RecognitionSessionPolicy`, `SubtitlePartialPolicy`, `SubtitleTextMetrics`, `SubtitleTranslationQueue`, `SystemBars`, `TextFieldSelection`, `UiNotify`.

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
