# plan.md — Reducción de código 1.0.8 (comentarios, code smells, optimización)

> **Estado: CERRADO E INTEGRADO (`v1.0.8` / `versionCode 59`) — PR `#26` (`refactor/1.0.8-slim`, `a2605eb`) fusionado en `feat/v1.0.8` (`132a2de`, CI `48163844325`) en 24 064 líneas de producción (`−25,52 %`), seguido de PR `#27` (`feat/flow-bubble-redesign`, `d2683d6` / `b7f04b8`, cápsula colapsada estilo Wispr, `+61` Java / `+21` XML → `24 125` prod / `2 429` layouts), versión elevada a `1.0.8` (`versionCode 59`), release firmado validado en seco (`android_release.yml` `validation_only=true`) e integrado en `main`.**
> Fecha de línea base: 2026-12-05 (`06c9f35`) · Cierre de código refactor: `9e7b677` (`48079364383`), docs `a2605eb` (`PR #26` → `132a2de`) · Post-merge PR `#27`: producción **24 125** (Java **17 053** + Rust **7 072**) · Layouts: **2 429** (`styles.xml` **41**) · Registro histórico cerrado.
> Seguimiento del cierre: **`progress.md`**. Reglas permanentes del repositorio: **`AGENTS.md`**.
> Este archivo es el registro del programa 1.0.8 (cerrado). `PLAN.md` y `PROGRESS.md` (mayúsculas) son el registro histórico de la 1.0.7 y **no se tocan ni se renombran**.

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

## 1. Línea base y estado verificado (`06c9f35` → `9e7b677` / `ab355e5`)

Medición reproducible con el script de §1.3 en `HEAD` (`ab355e5`, último código `9e7b677`; runs CI verdes `48079364383`, `48089000462` y `48135779045` en ambos jobs):

| Ámbito | Baseline (`06c9f35`) | Actual (`9e7b677`) | Δ | Comentarios | Código (líneas) | `code_chars` |
|---|---:|---:|---:|---:|---:|---:|
| Java main (`app/src/main/java`) | 23 782 (60 arch.) | **16 992** (90 arch.: 15 452 base + 1 540 nuevas) | −6 790 (−28,55 %) | 5 682 → **67** | 16 103 → **14 879** | 518 624 → **512 051** |
| Rust `src/` | 6 059 (15 arch.) | **4 995** (15 arch.) | −1 064 (−17,56 %) | 976 → **52** | 4 628 → **4 348** | 117 576 → **111 427** |
| Rust `crates/` | 2 467 (11 arch.) | **2 077** (11 arch.) | −390 (−15,81 %) | 227 → **7** | 1 992 → **1 826** | 51 026 → **48 452** |
| **Producción (objetivo)** | **32 308 (86)** | **24 064 (116)** | **−8 244 (−25,52 %)** | **6 885 → 126** | **22 723 → 21 053** | **687 226 → 671 930** |
| Java test (`app/src/test`) | 11 176 (47 arch.) | 10 521 (67 arch.) | −655 | 1 216 → 617 | 8 345 → 8 322 | `587 @Test` / `2 031` asserts |
| Pending test (`tests/pending`) | 0 (0 arch.) | **0** (0 arch.) | 0 | 0 | 0 | — |
| `res/layout` — Ola C | 2 662 (14 arch.) | **2 408** (14 arch.) | −254 | **212 → 0** | — | C1 + C2 (`AuraCard`, `styles.xml` 41) |
| `res/values*/strings.xml` | 6 407 | 6 407 | intocable | — | — | — |

**Lo ya completado y verificado en CI y hardware real (hasta `9e7b677` / `ab355e5`):**
- Fases **S** y **T** cerradas (`volatile int sessionId`, `OverlaySnoozeController.clear()`, `FloatingOverlayTest` migrado sin perder aserciones, minificación tóxica revertida con `gt120 = 10` solo URLs/regex, `// SAFETY:` y comentarios whitelist restaurados, guardas de visibilidad/migración/JNI restauradas, `OverlayDismissTargetTest` añadido).
- Fase **4** (**Rust**) cerrada (`crates/` −206 lín. en `c945c14`; **Ola A1** en `b543aab` `47909705650`; **Ola A2** en `2423977` `47935916475`: `src/` `4 995`, `crates/` `2 077`, total Rust **7 072**).
- Fase **5** (**Olas B1–B4, C1–C2**) cerradas con CI verde: **B1** (`bec475d` `47943493650`, eliminados 3 `Host`, `OverlayDismissTarget`), **C1** (`39f0950` `47948254851`, 212 comentarios XML eliminados), **B2** (`D55` cerrada tras auditoría sin ahorro estructural), **B3** (`dea99cd` `48023136721`, `FloatingOverlayService` consolidado a **2 256** lín. + **S8** evaluado/cerrado en `D56`), **C2** (`0baea35` `48049549860`, `AuraCard` en `styles.xml` **41** lín., layouts **2 408** lín., `D57`), **B4** (`9e7b677` `48079364383`, 8 clases consolidadas, Java **16 992**, `D58`).
- **Ola D / Fase 6 cerrada y validada con OK del usuario (`D59`):** auditoría final, `android_release.yml` (`validation_only=true`, run `48089000462`), `debug_telegram.yml` (`48135779045`) y smoke en hardware real `arm64-v8a` A059 (paridad APK `a96a6d82…`, `ACTION_SEND`, `ModelsActivity` + SHA-256 Nemotron, posprocesado remoto y local `libaura_llm.so` + fallbacks, enrutado audio + *fail-closed* Bluetooth, `RecognizeActivity`, `VoiceRecognitionService`, overlay pill/tarjeta) verificados en verde. El rediseño visual de la burbuja flotante estilo Wispr Flow queda diferido a una **rama `feat/` nueva** tras cerrar el PR `#26`.

### 1.1 Archivos que concentran la masa actual (`9e7b677`)

| Java (`16 992` total) | Base | Actual | | Rust (`7 072` total) | Base | Actual |
|---|---:|---:|---|---|---:|---:|
| `FloatingOverlayService` | 3 729 | 2 256 | | `src/subtitle.rs` *(hecho)* | 1 467 | 1 171 |
| `RustInputMethodService` | 1 226 | 962 | | `src/engine.rs` *(hecho)* | 1 217 | 946 |
| `MainActivity` | 1 187 | 961 | | `src/voice_session.rs` *(hecho)* | 845 | 633 |
| `LiveSubtitleService` | 1 280 | 924 | | `src/recog_service.rs` *(hecho)* | 773 | 483 |
| `PostProcessor` | 1 382 | 879 | | `crates/aura-core/src/corrector.rs` *(hecho)* | 567 | 440 |
| `PostProcessSettingsActivity` | 1 335 | 843 | | `src/assets.rs` *(hecho)* | 426 | 376 |
| `FloatingDictationAccessibilityService` | 1 158 | 776 | | `crates/aura-llm/src/engine.rs` *(hecho)* | 427 | 384 |
| `SettingsManager` | 1 324 | 754 | | `src/corrector.rs` *(hecho)* | 322 | 282 |
| `NeuroSymbolicHarness` | 857 | 593 | | `src/transcribe_file.rs` *(hecho)* | 233 | 213 |
| `ModelsActivity` | 761 | 584 | | `crates/aura-core/src/context.rs` *(hecho)* | 270 | 213 |
| `TranscribeFileActivity` | 752 | 567 | | `src/audio.rs` *(hecho)* | 227 | 466 |
| `AudioDeviceManager` | 699 | 528 | | `src/jni_util.rs` *(hecho)* | 237 | 196 |
| 30 colaboradores nuevos (Java) | — | 1 540 | | `crates/aura-llm/src/{sanitize,lib}.rs` *(hecho)* | 423 | 399 |

### 1.2 Los "smells" no son código muerto

No hay features huérfanas (`NeuroSymbolicHarness` lo usa `PostProcessor`; `CorrectionLearner` lo usan IME, overlay y `CustomWordsActivity`). Estado real del ahorro ejecutado y pendiente:
- **Rust (`7 072` lín. = `4 995` `src/` + `2 077` `crates/`):** **Fase 4 cerrada** (`crates/` en `c945c14`, **Ola A1** en `b543aab`, **Ola A2** en `2423977` / `47935916475`).
- **Java estructural (`16 992` lín. / 90 arch.):** cerradas **B1** (`bec475d`, 3 `Host` eliminados), **B2** (`D55` cerrada tras auditoría), **B3** (`dea99cd`, `FloatingOverlayService` `2 298 → 2 256` + S8 cerrado en `D56`) y **B4** (`D58`, 8 clases consolidadas, `17 066 → 16 992`, CI verde `48079364383` en `9e7b677`).
- **XML (`res/layout/*.xml`, `2 408` lín.):** cerradas **C1** (`39f0950`, 212 comentarios XML eliminados) y **C2** (`0baea35` / `48049549860`, `AuraCard` en `styles.xml` `41` lín., `D57`). Queda opcionalmente extraer conjuntos de texto/botón 100 % idénticos en C2 solo si hay equivalencia total.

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

| # | Clúster | Baseline | Actual (`9e7b677`, incl. nuevos) | Objetivo ideal | Estado real |
|---|---|---:|---:|---:|---|
| C1 | Overlay flotante (`FloatingOverlayService` + 10 nuevos) | 3 729 | 2 256 + 606 = **2 862** | 1 750 | S1/S2/S18/B1 (`Host` quitado)/B3 (`2 298 → 2 256`) y S8 (`D56`) cerrados. |
| C2 | Accessibility (`FloatingDictationAccessibilityService` + `TextFieldSelection`) | 1 158 | 776 + 43 = **819** | 500 | Auditada en B4 sin ahorro neto seguro (`D58`). |
| C3 | IME (`RustInputMethodService`) | 1 226 | **962** | 600 | `abandonPauseAudio()` y `beginRecordingSession()` compartidos; S11 cerrado (`D55`); B4 local (`D58`). |
| C4 | Ajustes y credenciales (`SettingsManager` + 3 + `MarkerStore`) | 2 444 | 1 321 + 42 = **1 363** | 1 150 | Aliases eliminados (`2da59b0`, D47); `submitResolved` en B4 (`D58`). |
| C5 | Post-proceso (`PostProcessor` + 5 + 6 nuevos incl. `LocalModelSettings`, `ReasoningOutput`) | 3 812 | 2 309 + 451 = **2 760** | 1 800 | `ReasoningOutput`, B1 (`LocalModelSettings.Host` quitado) y B4 (`PostProcessor` 879, `PostProcessSettingsActivity` 843) cerrados (`D58`). |
| C6 | Activities (5 + `ModelDownloadProgress`, `SystemBars`) | 3 344 | 2 620 + 64 = **2 684** | 1 550 | `MainActivity` (961) y `TranscribeFileActivity` (567) en B4; `ModelsActivity` (584) sin ahorro neto (`D58`). |
| C7 | Subtítulos y audio (9 + 6 nuevos + `Notifications`) | 3 716 | 2 615 + 270 = **2 885** | 1 750 | `overflowCut` hecho; B4: `LiveSubtitleService` 924 y `AudioDeviceManager` 528. |
| C8 | Cola Java (resto + `NativeLibraries`, `UiNotify`, `RecognitionSessionPolicy`) | 4 353 | 2 593 + 64 = **2 657** | 2 100 | `VoiceRecognitionService` `dispatch` hecho; `CorrectionLearner`/`AppProfileRules` en `SUELO`. |
| | **Java subtotal** | **23 782** | **16 992** *(15 452 + 1 540)* | **11 200** | |
| C9 | **Rust** (26 archivos: `crates/` 2 077 + `src/` 4 995) | **8 526** | **7 072** | **4 950** | Fase 4 cerrada (`crates/` `47835428153`; `src/` A1 `47909705650` + A2 `47935916475`). |
| | **TOTAL** | **32 308** | **24 064** | **16 154** | |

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

## 4. Catálogo de smells con evidencia y estado real (`9e7b677` / `ab355e5`)

| # | Smell | Estado en `9e7b677` | Evidencia / Trabajo pendiente |
|---|---|---|---|
| S1 | Bloque `findViewById` duplicado en overlay | **Cerrado** | `bindOverlayViews()` en `FloatingOverlayService`. |
| S2 | Método-dios `reapplyTheme()` (242 líneas) | **Cerrado** | `copyChrome()` + `inflateThemedOverlay()`. |
| S3 | `catch (Throwable)` repetido (104 en baseline) | **Evaluado (`D47` — ~70 abiertos)** | Los restantes son heterogéneos o guardas FGS/`addView` (§7); no forzar `safely()` con lambdas salvo donde simplifique de verdad en Ola B4. |
| S4 | `catch (Throwable)` prohibido en `AudioRecordBridge` | **Cerrado (`7164e06`)** | Acotado a `Exception` y `RuntimeException`. |
| S5 | Método-dios `RustInputMethodService.onCreateInputView()` | **Cerrado** | Dividido en helpers cohesivos. |
| S6 | `MainActivity.startDebugModelDownload()` (206 líneas) | **Cerrado** | `postToUi` + `ModelDownloadProgress`. |
| S7 | God class `FloatingOverlayService` (`3 729 → 2 256`) + 3 `Host` | **Cerrado (B1 + B3)** | Interfaces `Host` eliminadas en B1 (`bec475d`); consolidación interna de `FloatingOverlayService` cerrada en B3 (`dea99cd`). |
| S8 | Estado paralelo en flags booleanos del overlay | **Evaluado y cerrado (`D56`)** | Tabla de verdad verificada en B3 (`dea99cd`); los flags modelan estados ortogonales del ciclo overlay/hold/confirm. |
| S9 | `SettingsManager` (`1 324 → 754`) | **Evaluado (`D47`) + B4 (`D58`)** | Aliases duplicados eliminados en `2da59b0`; `submitResolved` compartido en B4. |
| S10 | Carga nativa `System.loadLibrary` repetida (16 usos) | **Cerrado** | `NativeLibraries.ensureAsrLoaded()` + `LocalLlmBridge`. |
| S11 | `Context`/inflater temático repetido (`wrapForNight`) | **Evaluado y cerrado (`D55`)** | Auditoría B2 verificó divergencias reales por superficie; no aportaba ahorro neto seguro. |
| S12 | `Toast.makeText` repetido + insets | **Cerrado** | `UiNotify` + `SystemBars`. |
| S13 | Builders de notificación/FGS duplicados | **Cerrado** | `Notifications`. |
| S14 | Rust: `.clone()` defensivo y plumbing JNI | **Cerrado (`crates/` + A1 + A2)** | `crates/` (`c945c14`), Ola A1 (`b543aab`) y Ola A2 (`2423977` / `47935916475`) completadas (`src/` en `4 995` lín.). |
| S15 | Rust: bloques `match`, funciones largas y captura/streaming gemelos | **Cerrado (`Olas A1–A2`)** | Captura `cpal`/VAD/`streaming_pump` en `src/audio.rs` (`b543aab`) + `attach_thread` y refactor en `jni_util` (196), `engine` (946), `subtitle` (1 171) y `assets` (376) (`2423977`). |
| S16 | Métodos Java > 60 líneas | **Cerrado** | 0 métodos top-level > 60 líneas en Java main. |
| S17 | Idiomas Java 17, FQNs, comentarios/supresiones y limpieza | **Cerrado (B1/C1/B4/Ola D)** | Javadoc no-whitelist en `ReasoningOutput` limpiado en B1; nota `@SuppressLint` presente en `LiveSubtitleService`; 212 comentarios XML eliminados en C1 (`39f0950`); B4 consolidó duplicación interna real (`D58`). Los FQN→import siguen descartados por coste neto (`D55`). |
| S18 | Regresiones de auditoría 2026-12-07 (`volatile`, CI, snooze, whitelist) | **Cerrado (`304df64`..`ab355e5`)** | `volatile int sessionId`, CI verde (`48079364383` en `9e7b677`, `48089000462` en `b532b28`, `48135779045` en `ab355e5`), `mSnooze.clear()`, `// SAFETY:` saneados. |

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
| **4** | **Rust (`crates/` → `src/` en Olas A1–A2)** | **Cerrada** | **Ola A1** (`b543aab`, `47909705650`) y **Ola A2** (`2423977`, `47935916475`), ambas con CI verde (ambos jobs `success`). `src/` 5 084 → **4 995**. |
| **5** | **Consolidación estructural Java (`B1`–`B4`) + `res/layout` (`C1`–`C2`)** | **Cerrada (`B1`–`B4` y `C1`–`C2`, `D54`–`D58`, CI verde `48079364383` en `9e7b677`)** | Completa. |
| **6** | **Cierre, auditoría final y device smoke (`Ola D`)** | **Cerrada (auditoría + `48089000462` + smoke A059 con OK de usuario)** | Definition of Done §14 satisfecho (`progress.md` §7 y `D59`; rediseño burbuja diferido a `feat/`). |

---

## 6. Fases restantes en detalle (Plan estructural `D50` — Olas A, B, C y D)

**Regla crítica de paridad JNI y `Host`:** `scripts/check_jni_parity.py` lee textualmente los 37 nombres `#[no_mangle] pub unsafe extern "system" fn Java_dev_notune_transcribe_*` en los `.rs` (**PROHIBIDO** generar funciones JNI con macros). Además, **nunca** pushear un commit `docs:` separado sobre una ejecución CI en curso (`D51`): actualizar `progress.md` en el **mismo commit** que el código, y validar en CI con `gh run view <id> --json conclusion,jobs` (o la API pública REST de GitHub si `gh` no tiene sesión en el harness activo) que **ambos** jobs terminan en `"success"` (`cancelled` NO es verde).

### Ola A — Rust `src/` estructural (`5 120 → ≤ 4 650`, ~−450 líneas reales; 1 push por sub-ola A1 y A2)

1. **Ola A1 — CERRADA (`b543aab`, CI verde `47909705650`, `D52`):** `SendStream`, `open_mic_16k_mono`, `EndpointVad` y `run_streaming_pump` consolidados en `src/audio.rs` (466), consumidos por `src/voice_session.rs` (639) y `src/recog_service.rs` (489, 6 `jni_util::call_and_clear(`, 0 `env.call_method` crudo). `src/` `5 120 → 5 084` (`code_chars` `−1 418`).

2. **Ola A2 — CERRADA (`2423977`, CI verde `47935916475`, `D53`):** `jni_util` (196), `engine` (946), `subtitle` (1 171), `assets` (376), `attach_thread` compartido en `jni_util` y aplicado a 7 sitios; `src/` `5 084 → 4 995` (`code_chars` −660).

### Ola B — Java estructural (**CERRADA:** `16 992`, `B1`–`B4` cerradas con CI verde `48079364383`)

- **Regla de hierro de tests en toda Ola B:** `app/src/test/` (67 archivos) es **INTOCABLE**; nunca cambiar firmas públicas o package-private usadas por esos tests. Prohibido `List.of()`/`Set.of()`/`Map.of()` (`minSdk 26`). Prohibida minificación (`gt120 <= 10`, `multi_stmt == 0`); debe bajar tanto `total` como `code_chars`.

1. **Ola B1 — CERRADA (`bec475d`, CI verde `47943493650`):** eliminadas las 3 interfaces `interface Host` (`OverlayScopeController`, `OverlayDismissTarget`, `LocalModelSettings` + stubs en padres) manteniendo `OverlayDismissTarget.isOverTarget(...)` intacto, y limpiado Javadoc de `ReasoningOutput`.
2. **Ola B2 — CERRADA (`D55`):** auditados `S11` (`ThemePrefs.wrapForNight`), adapters y diálogos entre Activities; se cerró sin cambio estructural neto por divergencias reales entre superficies y para evitar wrappers artificiales.
3. **Ola B3 — CERRADA (`dea99cd`, CI verde `48023136721`, `D56`):** `FloatingOverlayService` consolidado (`2 298 → 2 256`: `cancelAnimator` y `canMoveWindow()` compartidos) y S8 evaluado/cerrado con tabla de verdad conservando `volatile int sessionId`, guardas de FGS/`WindowManager` y `mSnooze.clear()`.
4. **Ola B4 — CERRADA Y VERDE (`48079364383` en `9e7b677`, `D58`):** consolidación estructural neta real en `RustInputMethodService` (962), `MainActivity` (961), `LiveSubtitleService` (924), `PostProcessor` (879), `PostProcessSettingsActivity` (843), `SettingsManager` (754), `TranscribeFileActivity` (567) y `AudioDeviceManager` (528). `FloatingDictationAccessibilityService` (776) y `ModelsActivity` (584) auditadas sin ahorro neto seguro. Java `16 992`, producción `24 064`.

### Ola C — Layouts XML (`app/src/main/res/layout/*.xml`, `2 662 → 2 408`, −254 líneas; C1 + C2 CERRADAS)

1. **Ola C1 — CERRADA (`39f0950`, CI verde `47948254851`):** eliminadas las **212** líneas de comentarios XML no-whitelist en 12 layouts (`2 662 → 2 450`) con árbol XML canónico 100 % idéntico.
2. **Ola C2 — CERRADA (`0baea35`, CI verde `48049549860`, `D57`):** extraído `AuraCard` en `app/src/main/res/values/styles.xml` (`32 → 41` lín.) y aplicado a las **14** `MaterialCardView` idénticas (`res/layout` `2 450 → 2 408`). *(Opcional en B4/cierre: extraer conjuntos de texto/botón 100 % idénticos solo si mantienen equivalencia total sin tocar `@+id/...`, touch targets ≥ 48 dp ni `res/values*/strings.xml`.)*

### Ola D — Fase 6: Cierre y verificación final (**CERRADA Y VERIFICADA**)

1. Re-auditar §3 (comentarios whitelist + `// SAFETY:`), §4 (S1–S18 cerrados o documentados), §12 (`--follow` `^(A|M) > 1` vacío), `code_chars`, `gt120 <= 10` y `multi_stmt == 0` — **HECHO**.
2. En Termux ARM64 (`AGENTS.md` §3), correr localmente solo los **6** gates `scripts/check_*.py` + **10** `scripts/test_*.py` + `cargo fmt --all -- --check` + reconciliación §3.1/§3.2; verificar Gradle/Cargo/lint/signing en GitHub Actions (`debug_telegram.yml` y `android_release.yml` vía `workflow_dispatch` `validation_only=true` `48089000462`) — **HECHO y VERDE**.
3. Registrar en `progress.md` §7 las pruebas en dispositivo `arm64-v8a` real A059 (OK del usuario, `D59`), manteniendo cualquier rediseño visual de la burbuja flotante fuera de `refactor/1.0.8-slim` (en nueva rama `feat/` post-merge).
4. Añadir entrada de resumen en `CHANGELOG.md` únicamente al preparar el merge final del PR `#26`.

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
- **Obligatorio en CI (GitHub Actions):** comprobar tras **cada** ola A2 y B1–C2 con `gh run list --branch refactor/1.0.8-slim` y `gh run view <id> --json conclusion,jobs` — o si `gh` carece de credenciales en la subshell del arnés activo, consultar la API pública REST de GitHub (`https://api.github.com/repos/marodriguezd/Aura-Transcribe/actions/runs?branch=refactor/1.0.8-slim&per_page=10` y `.../actions/runs/<id>/jobs`). Un run SOLO está verde cuando **ambos** jobs (`🛡️ Verification & Gauntlet Tests` y `🚀 Build & Deploy APK`) terminan en `"success"` (`cancelled` NO es verde).
- **Regla anti-cancelación (`D51`):** nunca pushear un commit `docs:` suelto mientras el run de código siga ejecutándose (cancela el build por concurrencia y quema cuota de egress de caché). Actualizar `progress.md` en el **mismo commit** que el código. Si GitHub falla por cuota de egress o Maven Central `429 Too Many Requests` en `Generate resolved Gradle dependency license report`, esperar brevemente y reintentar una vez (`gh run rerun <id> --failed` si está autenticado, o desde GitHub UI / commit vacío si no).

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
