# plan.md — Reducción de código 1.0.8 (comentarios, code smells, optimización)

> **Estado: en ejecución — Fase S de estabilización obligatoria antes de continuar.**
> Fecha de línea base: 2026-12-05 (`06c9f35`, rama `feat/v1.0.8`) · Checkpoint de auditoría: 2026-12-07 (`faac2e2`, rama `refactor/1.0.8-slim`, 51 commits locales sin pushear) · Último CI verde: `d868058` (run `47640961161`).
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
5. **Cero minificación ni compactación sintáctica (regla añadida tras la auditoría 2026-12-07).** Colapsar llaves de `if/for/while/try`, apilar múltiples sentencias en una sola línea, o crear líneas de 120–345 caracteres para bajar el conteo de `\n` **está prohibido**. La métrica real vigila tanto `total` como `code_chars` y `gt120`: la reducción debe venir de **eliminar duplicación, simplificar diseño y refactorizar Rust y Java**, nunca de apretar texto.
6. **CI-first (prohibido apilar commits sobre CI en rojo).** Si GitHub Actions falla en cualquier commit, todo trabajo nuevo de refactor queda bloqueado hasta devolver CI a verde. El harness local de `javac` debe compilar **también `app/src/test`** contra `android.jar` + librerías + JUnit para no quedar ciego ante roturas de tests.
7. **Contabilidad neta honesta del árbol completo.** Toda clase nueva creada fuera del baseline de 86 archivos suma sus líneas al presupuesto de su clúster (`progress.md` §3.2). No se extraen colaboradores con interfaces `Host` que añadan líneas netas sin eliminar duplicación real o aislar lógica pura crítica.

---

## 1. Línea base y estado auditado (`06c9f35` → `faac2e2`)

Medición reproducible con el script de §1.3 en la auditoría del 2026-12-07:

| Ámbito | Baseline (`06c9f35`) | Actual (`faac2e2`) | Δ | Comentarios | Código (líneas) | `code_chars` |
|---|---:|---:|---:|---:|---:|---:|
| Java main (`app/src/main/java`) | 23 782 (60 arch.) | **16 896** (89 arch.) | −6 886 (−29,0 %) | 5 682 → **45** | 16 103 → 14 800 | 518 624 → **518 785 (+161)** |
| Rust `src/` | 6 059 (15 arch.) | **5 217** (15 arch.) | −842 (−13,9 %) | 1 013 → **41** | 4 591 → **4 591 (0 %)** | — |
| Rust `crates/` | 2 467 (11 arch.) | **2 283** (11 arch.) | −184 (−7,5 %) | 232 → **7** | 1 987 → **1 987 (0 %)** | — |
| **Producción (objetivo)** | **32 308 (86)** | **24 396 (115)** | **−7 912 (−24,49 %)** | **6 927 → 93** | **22 681 → 21 378** | — |
| Java test (`app/src/test`) | 11 176 (47 arch.) | 10 299 (62 arch.) | −877 | 1 216 → 594 | 8 345 → 8 160 | — |
| Pending test (`tests/pending`) | 0 (0 arch.) | **0** (0 arch.) | 0 | 0 | 0 | — |
| `res/layout` — fase 5 | 2 662 (14 arch.) | 2 662 (14 arch.) | 0 | 0 | 2 353 | — |
| `res/values*/strings.xml` | 6 407 | 6 407 | intocable | — | — | — |

**Qué reveló la auditoría sobre el −24,49 % actual:**

- **−6 680 líneas (84,4 % del ahorro)** provienen solo de borrar comentarios (`05b0f6d`, `bd29203`), incluyendo comentarios contractuales de la lista blanca y justificaciones de `@SuppressWarnings`.
- **−701 líneas** provienen de 23 commits de minificación mecánica de bloques (`if/for/try` en una línea, llaves colapsadas); los caracteres reales de código Java (`code_chars`) **subieron +161**.
- **+441 líneas netas** fueron *añadidas* por las 29 clases nuevas (1 532 líneas) frente a lo ahorrado en sus orígenes (`OverlayScopeController` +100, `LocalModelSettings` +75, `OverlayDismissTarget` +54, `OverlaySessionController`+`Notifications` +53, `OverlaySnoozeController` +45, `MarkerStore` +44, etc.).
- **Rust (`src/` y `crates/`) tiene 0 % de refactorización de código**: exactamente las mismas 4 591 + 1 987 líneas no-comentario que en `06c9f35`.

### 1.1 Archivos que concentran la masa actual (`faac2e2`)

| Java (`16 896` total) | Base | Actual | | Rust (`7 500` total) | Base | Actual |
|---|---:|---:|---|---|---:|---:|
| `FloatingOverlayService` | 3 729 | 2 283 | | `src/subtitle.rs` | 1 467 | 1 210 |
| `RustInputMethodService` | 1 226 | 997 | | `src/engine.rs` | 1 217 | 961 |
| `MainActivity` | 1 187 | 962 | | `src/voice_session.rs` | 845 | 765 |
| `LiveSubtitleService` | 1 280 | 924 | | `src/recog_service.rs` | 773 | 672 |
| `PostProcessor` | 1 382 | 875 | | `crates/aura-core/src/corrector.rs` | 567 | 516 |
| `PostProcessSettingsActivity` | 1 335 | 868 | | `crates/aura-llm/src/engine.rs` | 427 | 399 |
| `FloatingDictationAccessibilityService` | 1 158 | 772 | | `src/assets.rs` | 426 | 393 |
| `SettingsManager` | 1 324 | 758 | | `src/corrector.rs` | 322 | 282 |
| `NeuroSymbolicHarness` | 857 | 599 | | `crates/aura-core/tests/adversarial_suite.rs` | 265 | 255 |
| `ModelsActivity` | 761 | 583 | | `crates/aura-core/src/phonetic.rs` | 257 | 249 |
| `TranscribeFileActivity` | 752 | 568 | | `crates/aura-core/src/context.rs` | 270 | 235 |
| `AudioDeviceManager` | 699 | 537 | | `src/transcribe_file.rs` | 233 | 229 |
| 29 colaboradores nuevos (Java) | — | 1 532 | | `crates/aura-llm/src/lib.rs` | 213 | 207 |

### 1.2 Los "smells" no son código muerto

Verificado en línea base y reconfirmado en `faac2e2`: no hay features huérfanas (`NeuroSymbolicHarness` lo usa `PostProcessor`; `CorrectionLearner` lo usan IME, overlay y `CustomWordsActivity`). El ahorro real pendiente viene de:
- Refactorización real en **Rust** (S14/S15, hoy al 0 %): helpers JNI compartidos, unificación de callbacks, eliminación de `.clone()` innecesarios y extracción de ramas `match` duplicadas.
- Consolidación real en **Java** sin boilerplate `Host`: tabla real de lectura/escritura en `SettingsManager` (eliminando ~40 métodos get/set repetidos, no solo sus constantes), `safely()` real para los 70 `catch (Throwable)`, eliminación de wrappers/boilerplate innecesario y fusión de micro-clases cuando no aportan costura pura valiosa.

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

La auditoría confirmó una tensión estructural que el plan original subestimaba:
- En Java se extrajeron 29 clases nuevas (1 532 líneas) siguiendo el patrón de colaborador con interfaz `Host` + campos re-declarados, lo que **añadió +441 líneas netas** en vez de reducir.
- Al restaurar las ~150–250 líneas de minificación tóxica (líneas >120 chars y bloques sin llaves apilados) y reintroducir las ~200–350 líneas obligatorias de comentarios de contrato (`// SAFETY:`, `@SuppressWarnings`, invariantes Rust/FGS/BLE), el punto de partida limpio tras la Fase S rondará **~24 800 líneas**.
- **Regla de prioridad absoluta:** **código limpio y legible + tests verdes > número arbitrario**. Queda prohibido acercarse a 16 154 mediante minificación o borrando comentarios de contrato. Si el suelo limpio real documentado (tras exprimir Rust + Java + `SettingsManager` + `safely()` + consolidación de colaboradores) queda entre **17 200 y 20 000 líneas**, ese suelo documentado archivo por archivo es un cierre válido; intentar bajarlo artificialmente rompiendo legibilidad no lo es.

### 2.1 Hitos (checkpoints de decisión)

| Hito | Total | Ratio | Qué exige |
|---|---:|---:|---|
| **S (Estabilización)** | ~24 800 | −23 % | Bug `volatile` corregido, CI verde, minificación revertida, comentarios whitelist restaurados. **Bloqueante.** |
| **A (Helpers reales)** | ≤ 22 600 | −30 % | Tabla ejecutable de markers en `SettingsManager` (S9 real), `safely()` (S3), cierre de `tests/pending` y legacy (T3). |
| **B (Rust + consolidación)** | ≤ 19 400 | −40 % | Fase 4 Rust completa (S14/S15 en `crates/` + `src/`) + Java 17 limpio + eliminación de boilerplate neto. |
| **C (Objetivo ideal)** | ≤ 16 154 | −50 % | Solo si se alcanza con código limpio, idiomático y legible. |
| **Suelo documentado** | 17 200–20 000 | −38 %..−47 % | Resultado legítimo si `progress.md` demuestra en cada archivo por qué bajar más degradaría legibilidad o invariantes. |

### 2.2 Presupuesto por clúster (incluyendo archivos nuevos dentro de su clúster)

**Regla de contabilidad:** todo archivo nuevo en `app/src/main/java` tributa al presupuesto de su clúster padre (`progress.md` §3.2):

| # | Clúster | Baseline | Actual (`faac2e2`, incl. nuevos) | Objetivo ideal | Estado real |
|---|---|---:|---:|---:|---|
| C1 | Overlay flotante (`FloatingOverlayService` + 10 nuevos) | 3 729 | 2 283 + 577 = **2 860** | 1 750 | En curso (CI roto en `FloatingOverlayTest`; `sessionId` sin `volatile`; 27 `catch (Throwable)`). |
| C2 | Accessibility (`FloatingDictationAccessibilityService` + `TextFieldSelection`) | 1 158 | 772 + 43 = **815** | 500 | Falta justificación `@SuppressWarnings`; `Delivery` movido a `OverlayDelivery.Kind`. |
| C3 | IME (`RustInputMethodService`) | 1 226 | **997** | 600 | Minificado en bloques; 10 `catch (Throwable)`; falta consolidación. |
| C4 | Ajustes y credenciales (`SettingsManager` + 3 + `MarkerStore`) | 2 444 | 1 066 + 42 = **1 108** | 1 150 | S9 incompleto (`MarkerStore` solo movió strings; faltan getters/setters por tabla). |
| C5 | Post-proceso (`PostProcessor` + 5 + `LocalModelSettings`, `HttpErrorText`, `CredentialRedaction`, `ProviderEndpoint`, `PromptTemplate`) | 3 812 | 2 230 + 425 = **2 655** | 1 800 | `LocalModelSettings` (293) extraído sin tests y con +75 líneas netas. |
| C6 | Activities (5 + `ModelDownloadProgress`, `SystemBars`) | 3 344 | 2 624 + 64 = **2 688** | 1 550 | `MainActivity` (962), `ModelsActivity` (583), `TranscribeFileActivity` (568) con duplicación UI/adapters. |
| C7 | Subtítulos y audio (9 + 6 nuevos + `Notifications`) | 3 715 | 2 332 + 225 = **2 557** | 1 750 | `LiveSubtitleService` (924) y `AudioDeviceManager` (537) aún altos. |
| C8 | Cola Java (resto + `NativeLibraries`, `UiNotify`, `RecognitionSessionPolicy`) | 4 354 | 2 060 + 64 = **2 124** | 2 100 | `CorrectionLearner` y `AppProfileRules` en `SUELO`; `NeuroSymbolicHarness` muy minificado. |
| | **Java subtotal** | **23 782** | **16 896** | **11 200** | |
| C9 | **Rust** (26 archivos) | **8 526** | **7 500** | **4 950** | Solo limpieza de comentarios (`-1 026`); 0 % código refactorizado. |
| | **TOTAL** | **32 308** | **24 396** | **16 150** | |

---

## 3. Política de comentarios (lista blanca obligatoria)

**Se elimina (completado salvo re-auditoría de `LocalModelSettings`/`Overlay*`):**
- Comentarios que narran el código, cabeceras decorativas (`// ----`), historial inline, código comentado, Javadoc trivial que repite la firma.

**Se conserva (OBLIGATORIO — violado en el barrido actual `05b0f6d`/`bd29203`, debe restaurarse en Fase S):**
1. Cabeceras de licencia MIT y avisos legales si las hubiera en el origen.
2. **`// SAFETY:` en cada bloque `unsafe` no-JNI de Rust.** Hoy faltan en **11 sitios**: `src/assets.rs:361`, `src/audio.rs:10,11,12,13,16,30,37,44,47` (puede consolidarse con un comentario `// SAFETY:` claro sobre el invariante del puntero y rango de `len` si se agrupan o documentan), y `src/engine.rs:809` (`libc::getauxval(AT_HWCAP)`).
3. **Justificación in-situ de cada `@SuppressWarnings`, `tools:ignore` y `noinspection` (`AGENTS.md` §6).** Hoy falta en:
   - `FloatingDictationAccessibilityService.java:303` (`@SuppressWarnings("deprecation")`: `getParcelableArray(String)` sigue siendo necesario en API < 33).
   - Verificar `BoundedSourceCopy.java:50` (`// noinspection ResultOfMethodCallIgnored`).
4. **Comentarios "por qué" de workarounds de plataforma (máximo 1–2 líneas concisas):**
   - Orden obligatorio FGS `mediaProjection` en Android 14+ (`LiveSubtitleService.java`).
   - `root = null` deliberado en `LayoutInflater.inflate` para ventanas `WindowManager`/IME.
   - `TYPE_BLE_SPEAKER` (27) excluido por ser altavoz LE Audio output-only (`AudioRoutingPolicy.java`, `AudioDeviceManager.java`).
   - `pp_default_prompt` / `pp_style_*` en una línea XML por AAPT2 (strings.xml está intocado, referencia en `PromptProfiles` si aplica).
   - `App.onCreate`: orden síncrono de `migrateIfNeeded` antes de crear componentes.
5. **Notas de invariante de concurrencia:**
   - `OverlaySessionController.java`: por qué `sessionId` es `volatile` (leído desde hilos nativos JNI/`cpal` en callbacks `onAudioLevel`/`postForSession` y mutado en hilo UI).
   - `src/engine.rs`: por qué `model_language` se re-lee en cada `run()`, doble pasada de `att_context_right`, `catch_unwind` + recuperación de mutex envenenado en `transcribe_shared`.
   - `src/voice_session.rs` / `src/recog_service.rs`: por qué el callback de `cpal` solo hace trabajo O(1) y usa `call_and_clear` en JNI.
6. **Punteros concisos (`// ver AGENTS.md §4.4`)** cuando el contrato largo ya vive en `AGENTS.md`.

**Tope de comentarios:** ~250–900 líneas justificadas y útiles en todo el repo (hoy hay solo 93 totales y 1 `//` en todo Java, lo que es insuficiencia grave en puntos críticos).

---

## 4. Catálogo de smells con evidencia y estado real (`faac2e2`)

| # | Smell | Estado en `faac2e2` | Evidencia / Trabajo pendiente |
|---|---|---|---|
| S1 | Bloque `findViewById` duplicado en overlay | **Cerrado** | `bindOverlayViews()` unificó las dos copias en `FloatingOverlayService`. |
| S2 | Método-dios `reapplyTheme()` (242 líneas) | **Cerrado** | Reducido con `copyChrome()` e `inflateThemedOverlay()`. |
| S3 | `catch (Throwable)` repetido (104 en baseline) | **Parcial (70 abiertos)** | Quedan **70** en Java: 27 en `FloatingOverlayService`, 10 en `RustInputMethodService`, 7 en `TranscribeFileActivity`, 5 en `RecognizeActivity`, 5 en `VoiceRecognitionService`. Falta helper `safely()` o narrowing real. |
| S4 | `catch (Throwable)` prohibido en `AudioRecordBridge` | **Cerrado (`7164e06`)** | Acotado a `Exception` y `RuntimeException` (pendiente validar en CI). |
| S5 | Método-dios `RustInputMethodService.onCreateInputView()` | **Cerrado** | Dividido en `buildInputView`, `wireInputListeners`, `installRepeatKey`, `sendKey`. |
| S6 | `MainActivity.startDebugModelDownload()` (206 líneas + 6 copias `postToUi`) | **Cerrado** | `postToUi` unificado + descarga dividida + `ModelDownloadProgress`. |
| S7 | God class `FloatingOverlayService` (3 729 → 2 283) | **Parcial (neto inflado)** | Extraídos `OverlayWindowGeometry`, `OverlaySnoozeController`, `OverlayDelivery`, `OverlayGestures`, `OverlayNotifications`, `OverlayTheming`, `OverlaySessionController`, `OverlayBubblePosition`, `OverlayDismissTarget`, `OverlayScopeController`. Aún faltan piezas (ej. anclaje al caret / tarjeta), pero **sin seguir añadiendo líneas netas con interfaces `Host` redundantes**. |
| S8 | Estado paralelo en flags booleanos del overlay | **Abierto** | Evaluar con tabla de verdad tras estabilizar `OverlaySessionController`; no forzar si rompe semántica. |
| S9 | `SettingsManager` (65 métodos, 86 `MarkerFileHelper`) | **Cosmético / Incompleto** | `MarkerStore` (42 líneas) solo extrajo 13 `String`s y un `isKnown()` muerto en producción; `SettingsManager.java:35-48` los re-declara y conserva los ~40 getters/setters repetidos (y quedan 71 usos de `MarkerFileHelper.` en Java). Falta una tabla/helper `readBool/writeBool/readStr/writeStr` que sí reduzca líneas reales. |
| S10 | Carga nativa `System.loadLibrary` repetida (16 usos) | **Cerrado** | `NativeLibraries.ensureAsrLoaded()` + `LocalLlmBridge` perezoso (2 usos totales). |
| S11 | `Context`/inflater temático repetido | **Abierto (aplazado)** | Sigue repetido en IME, overlay y `OverlayDismissTarget`; unificar si da ahorro neto limpio (`DynamicColors` opcional por parámetro booleano). |
| S12 | `Toast.makeText` repetido (42 usos) | **Cerrado** | `UiNotify` + `SystemBars` unificó además 8 listeners de insets. |
| S13 | Builders de notificación/FGS duplicados | **Cerrado** | `Notifications` unifica canal + builder entre overlay y subtítulos (sin test unitario; validado por compile/CI). |
| S14 | Rust: `.clone()` defensivo y plumbing JNI | **Abierto (0 %)** | **88 `.clone()`** (`voice_session.rs` 27, `subtitle.rs` 16, `recog_service.rs` 14, `engine.rs` 12, `transcribe_file.rs` 9, `aura-core` 6), **11 `env.new_string`**, **8 `catch_unwind`**. |
| S15 | Rust: bloques `match` y funciones largas | **Abierto (0 %)** | `src/subtitle.rs` (1 210), `src/engine.rs` (961), `src/voice_session.rs` (765), `src/recog_service.rs` (672). |
| S16 | Métodos Java > 60 líneas | **Cerrado (en longitud)** | Ya hay **0 métodos top-level > 60 líneas** en Java main (conviene vigilar que descomponer no haya creado indirección innecesaria). |
| S17 | Idiomas Java 17 y limpieza | **Mal aplicado (minificación)** | Se usó "S17" como excusa para 23 commits de colapsar bloques en una sola línea (101 líneas >120 chars, hasta 345 chars). Hay que **deshacer esa minificación** y aplicar Java 17 real (switch expressions, `var` donde mejora claridad, collections factory/helpers). |
| **S18** | **Regresiones introducidas por el programa (2026-12-07)** | **CRÍTICO — ABIERTO** | 1) `OverlaySessionController.sessionId` perdió `volatile` (data race ARM64); 2) `FloatingOverlayTest` roto en CI por borrar `FloatingDictationAccessibilityService.Delivery`; 3) 11 fallos de CI ignorados; 4) `SNOOZE_MARKER` escrito directo en `FloatingOverlayService.onDestroy()` (línea 1728) saltándose `OverlaySnoozeController`; 5) Comentarios whitelist y `// SAFETY:` borrados; 6) 101 líneas >120 chars / multi-sentencia. |

---

## 5. Orden obligatorio de fases (revisado tras auditoría)

| Fase | Alcance | Skill principal | Gate de salida |
|---|---|---|---|
| **0** | Inventario y presupuesto | — | Hecho; actualizado con §3.1 (86 filas) + §3.2 (29 archivos nuevos) en `progress.md`. |
| **S** | **Estabilización y rescate (BLOQUEANTE)** | `debugging`, `clean-code` | `volatile int sessionId`, CI **100 % verde** con los 51+ commits pendientes validados en GitHub Actions, minificación revertida (`gt120` minificado = 0, sin líneas multi-sentencia), `SNOOZE_MARKER` por `OverlaySnoozeController`, comentarios whitelist + `// SAFETY:` restaurados. |
| **T** | **Cierre real de la flota de tests** | `tdd`, `clean-code` §5 | Resolver los 12/47 tests heredados + tests pendientes de extractos Fase 5 (`OverlayDismissTarget`, `OverlayScopeController`, `LocalModelSettings` en su lógica pura/host), auditar caídas de aserciones, reponer guardas no frágiles para los 4 checks eliminados, `tests/pending/` funcional y con `TARGET PASS x/y` real, **CI 100 % verde**. |
| **2** | **Cierre de helpers Java reales (S9, S3, S11)** | `refactoring-patterns` | `SettingsManager` tabla ejecutable (matando duplicación real, no solo strings de `MarkerStore`), `safely()` para reducir los 70 `catch (Throwable)`, `themedInflater` si ahorra neto; CI verde. |
| **4** | **Rust (`crates/*` primero, luego `src/*`)** | `m15-anti-pattern` + `rust-best-practices` | Eliminar `.clone()` innecesarios, consolidar helpers JNI/callbacks y partir matches/funciones en `subtitle.rs`, `engine.rs`, `voice_session.rs`, `recog_service.rs`, `aura-core`, `aura-llm`. Máximo 1 clúster Rust por run de CI. `cargo fmt --check`, `check_jni_parity` = 37, **CI `cargo test`/`clippy`/build nativo verde**. |
| **5** | **Consolidación Java + Layouts (`res/layout`)** | `refactor` + `clean-code` | Reducir duplicación interna en `FloatingOverlayService`, `LiveSubtitleService`, `MainActivity`, `ModelsActivity`, `PostProcessSettingsActivity`, `RustInputMethodService`, `AudioDeviceManager`, `TranscribeFileActivity` **exigiendo ahorro neto de líneas (sin `Host` bloated)**; extraer estilos a `styles.xml` en `res/layout` (sin tocar `strings.xml`); evaluar S8. CI verde. |
| **6** | **Cierre, auditoría final y smoke en device** | `remove-technical-debt`, `minimalist-review` | Definition of Done §14 completo. |

---

## 6. Fases restantes en detalle

### Fase S — Estabilización y rescate (obligatoria ANTES de Fase T/2/4/5)

1. **S.1 — Concurrencia y diseño inmediato:**
   - En `OverlaySessionController.java`, marcar `private volatile int sessionId;` (y revisar `state`/`holdRecording` para garantizar visibilidad si algún hilo secundario los lee — hoy `postForSession`/`onAudioLevel` leen `sessionId()`, mientras que los callbacks internos corren en `mMainHandler`; documentar explícitamente la invariante de hilos).
   - En `FloatingOverlayService.java:1728` (`onDestroy`), sustituir la escritura directa `MarkerFileHelper.writeString(this, SNOOZE_MARKER, null)` por una llamada limpia al controlador (`mSnooze.clear()` o `mSnooze.leave()` según semántica exacta — verificar `onDestroy` vs `leaveSnooze` para no disparar UI si ya está destruido).
   - Restaurar una guarda de test (sin reflexión frágil sobre nombres de campos privados si no hace falta, o verificando el contrato de visibilidad) para que nunca vuelva a perderse `volatile` en los IDs de sesión de `OverlaySessionController`, `RustInputMethodService`, `RecognizeActivity` y `VoiceRecognitionService`.
2. **S.2 — Desatascar CI inmediatamente:**
   - Diagnosticar `FloatingOverlayTest.java:13-17` y `f694c79`: decidir según §13 si `FloatingOverlayTest` se sustituye ahora por su versión contractual en la flota final (usando `OverlayDelivery.Kind` y `OverlayWindowGeometry` / `OverlayBubblePosition` + conservando sus 20 casos / 39+ aserciones sin perder ni una!) o si `FloatingDictationAccessibilityService.Delivery` se conserva como alias temporal hasta T3. **Recomendación:** sustituir `FloatingOverlayTest` limpiamente en un solo commit respetando todas sus aserciones en términos de `OverlayDelivery.Kind` + `OverlayWindowGeometry` y registrándolo en `progress.md` §4.2, O restaurar el enum delegado si aún no se toca la flota.
   - **Push a `refactor/1.0.8-slim` y verificar en GitHub Actions (`gh run list` / `gh run view`) que `:app:testDebugUnitTest`, `:app:lintDebug` y `:app:assembleDebug` pasen en verde para todos los 51+ commits pendientes.** Si aparecen errores nuevos de lint o tests en CI (muy probable tras 60 commits a ciegas), corregirlos todos hasta lograr **CI 100 % verde** antes de continuar.
3. **S.3 — Revertir minificación tóxica:**
   - Limpiar el estilo en todos los archivos tocados por `a59a4b5`, `0702378`, `17b2661` y los commits `refactor: compact ...` donde se apilaron sentencias en una línea (`NeuroSymbolicHarness.java:498`, `MainActivity.java:666`, `AudioDeviceManager.java:464`, `SourceLanguageResolver.java:13-19`, `LocalLlmModelStore.java:141`, `AudioRecordBridge.java`, etc.).
   - Regla práctica de formato Java: máximo ~100–120 columnas (salvo literales URL/SHA-256), nunca dos sentencias de control (`for`/`if`/`try`) en la misma línea, nunca `catch (...) {}` ni bloques multi-sentencia en una sola línea. Pasar a legibilidad limpia y medir `gt120` y `code_chars` tras el saneo.
4. **S.4 — Restaurar comentarios de la lista blanca (§3):**
   - Añadir `// SAFETY:` en los 11 bloques `unsafe` de `src/assets.rs`, `src/audio.rs` y `src/engine.rs`.
   - Añadir la justificación junto a `@SuppressWarnings("deprecation")` en `FloatingDictationAccessibilityService.java:303`.
   - Restaurar notas breves "por qué" en `src/engine.rs`, `LiveSubtitleService.java` (FGS `mediaProjection`), `AudioRoutingPolicy.java` (`TYPE_BLE_SPEAKER`), `App.java` (orden síncrono de migración), y `Overlay*`/`FloatingOverlayService` (`Root = null` en inflate).
5. **S.5 — Reconstruir el harness local de typecheck:**
   - Asegurar que el script local de verificación en `$TMPDIR` compile **tanto `app/src/main/java` como `app/src/test/java`** (usando `junit-4.13.2.jar` + `mockito`/`okhttp-mockwebserver`/`org.json` si están en `~/.gradle/caches` o al menos todos los tests JVM puros), para evitar otra racha ciega.

### Fase T — Cierre real de la flota de tests (antes de Fase 2/4/5)

1. Auditar los **12 archivos heredados intactos** (`progress.md` §4.2):
   - **No reescribir por capricho** las suites ricas y complejas que ya están en JVM pura y funcionan perfecto (`PostProcessorTest` 1 841, `CredentialOperationsTest` 898, `CredentialMigrationTest` 888, `SecureCredentialStoreTest` 697, `CredentialReadTest` 149, `SubtitleTranslationPipelineTest` 145, `PostProcessConfigurationGuardTest` 283, `AudioRecordBridgeTest` 243, `AudioDeviceManagerTest` 130, `AuraTranscribeBrandingTest` 79): esas suites tienen cobertura profunda de bordes y su tamaño no cuenta para el −50 % de producción. Marcar su estado honestamente en `progress.md`: solo sustituir si una API de su costura cambia en el refactor (como `AccessibilityInsertionTest` -> `TextFieldSelectionTest` / `FloatingOverlayTest` -> `OverlayDelivery`/`OverlayWindowGeometry`), conservando **el 100 % de sus casos y aserciones**.
2. Auditar las caídas de aserciones en los **28 tests reescritos** (`CorrectionLearnerTest` 59→46, `AudioRoutingPolicyTest` 64→53, `LocalLlmModelStoreTest` 51→42, `NativeSessionPolicyTest` 18→10, `MarkerFileHelper*` 40→22, `SubtitleTranslationTargetsTest` 23→16) comparando contra `06c9f35` y restaurando cualquier caso límite omitido.
3. Extraer/cubrir en `tests/pending/` (rojo → verde → `git mv`) la lógica de negocio nueva sin tests de Fase 5 (lógica pura/de estado de `OverlayScopeController`, `OverlayDismissTarget`, `LocalModelSettings` validación/formateo) y las costuras de **Fase 2** (`SettingsManager` tabla de markers, `safely()`) y **Fase 4** (tests unitarios Rust en `crates/*` y `src/*` ejecutados en CI).
4. Restaurar cobertura equivalente para las 4 guardas borradas (`SessionIdVisibilityTest`, `StartupMigrationOrderingTest`, `RecogServiceCallbackSafetyTest`, `TranscribeFileCancellationTest`) sin atarlas a nombres de variables locales si van a cambiar, o ejecutando comprobaciones AST/unitarias equivalentes.

### Fase 2 — Cierre de helpers Java reales

1. **S9 real en `SettingsManager`:** sustituir el envoltorio cosmético actual de `MarkerStore` + los 13 aliases privados + los ~40 métodos `get/is/set` repetidos por una tabla/mapa declarativo de markers (booleanos y strings) con `readFlag`/`writeFlag`/`readValue`/`writeValue` genéricos, verificando que los 13 nombres de archivo y sus valores por defecto coincidan al 100 % con Rust y `MarkerStoreTest`.
2. **S3 (`safely()`):** crear un helper acotado para los `catch (Throwable)` repetitivos de logging/best-effort en `FloatingOverlayService` (27), `RustInputMethodService` (10), `TranscribeFileActivity` (7), `RecognizeActivity` (5), `VoiceRecognitionService` (5) — **respetando §7**: no alterar los guardas críticos documentados de arranque FGS / `addView` ni tragar `Error` en rutas de audio/routing (`AudioRecordBridge`).
3. **S11 (`ThemePrefs.themedInflater`):** evaluar e implementar si produce ahorro neto real en `FloatingOverlayService`, `RustInputMethodService` y `OverlayDismissTarget`.

### Fase 4 — Rust (`crates/*` primero, luego `src/*`)

1. Empezar por `crates/aura-core` (`corrector.rs` 516, `phonetic.rs` 249, `context.rs` 235) y `crates/aura-llm` (`engine.rs` 399, `sanitize.rs` 192, `lib.rs` 207): reducir `.clone()` usando slices/referencias/`Cow`, simplificar helpers repetidos.
2. Seguir con `src/jni_util.rs`, `src/assets.rs`, `src/corrector.rs`, `src/audio.rs`, `src/transcribe_file.rs`: unificar el patrón repetido de `env.new_string` / retorno de error / `catch_unwind` en helpers con pruebas en CI.
3. Refactorizar los grandes (`src/subtitle.rs` 1 210, `src/engine.rs` 961, `src/voice_session.rs` 765, `src/recog_service.rs` 672): extraer subfunciones limpias para ramas `match` duplicadas, reducir `.clone()` (de 82 a lo estrictamente necesario por ownership/hilos) y eliminar duplicación entre `ime.rs`/`floating.rs`/`recognize.rs` si es seguro para la paridad JNI (mantener los 37 símbolos exactos).
4. **Regla estricta:** en local solo `cargo fmt --all -- --check` y `scripts/check_jni_parity.py`. **Un solo módulo/clúster Rust por push + verificación obligatoria de `cargo test`/`clippy`/build arm64 en GitHub Actions.**

### Fase 5 — Consolidación Java y layouts

1. **Principio anti-bloat:** en `FloatingOverlayService` (2 283), `PostProcessSettingsActivity` (868), `MainActivity` (962), `RustInputMethodService` (997), `LiveSubtitleService` (924), `PostProcessor` (875), `ModelsActivity` (583), `TranscribeFileActivity` (568), `AudioDeviceManager` (537), solo crear una clase nueva si genera **reducción neta real** del conjunto o aísla lógica pura altamente testeable. Eliminar la duplicación de UI/adaptadores/diálogos/listeners mediante helpers cohesionados del paquete sin boilerplate de interfaces `Host` de 15 métodos.
2. Evaluar **S8** (colapsar flags booleanos paralelos de `FloatingOverlayService`) con una tabla de verdad probada antes en tests.
3. **`res/layout` (2 662 líneas):** extraer atributos y estilos repetidos de botones, filas, cards e iconos a `res/values/styles.xml` sin alterar apariencia ni IDs ni `strings.xml`.
4. Aplicar idiomas **Java 17 reales** (switch expressions, pattern matching donde aplique, `List.of`/`Set.of` respetando `minSdk = 26` — ojo: `List.of`/`Set.of` requieren API 30+ en runtime si no hay desugaring; verificar compatibilidad `minSdk = 26` antes de usar APIs JDK 11+!).

### Fase 6 — Cierre

1. Re-auditar §3 (comentarios whitelist + `// SAFETY:`), §4 (S1–S18 todos cerrados o justificados), §12 (`--follow` = 0 ediciones a tests congelados), `code_chars`, `gt120`.
2. Correr todos los gates locales + CI (`debug_telegram` y `android_release` con `validation_only=true`).
3. Ejecutar prueba manual completa en dispositivo físico arm64 y anotar en `progress.md` §7.
4. Actualizar `AGENTS.md` §7 y añadir entrada de resumen en `CHANGELOG.md` (solo si el usuario decide cerrar release/PR).

---

## 7. Invariantes intocables (lista de "no optimizar")

Contratos de `AGENTS.md` que **nunca** se modifican aunque parezcan smells:

1. `AndroidManifest.xml` sin `android:process` (invariante mono-proceso).
2. **37** declaraciones JNI con paridad exacta y nombres `Java_dev_notune_transcribe_*`.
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
16. **Compatibilidad runtime `minSdk = 26`:** en Java main no usar APIs de librería estándar introducidas después de Android 8.0/API 26 salvo las soportadas por `coreLibraryDesugaring` si estuviera habilitado (confirmar en `app/build.gradle.kts`; p. ej., evitar `List.of`/`Set.of`/`String.isBlank` a ciegas si el project usa `Arrays.asList`/`Collections.unmodifiableSet`/`trim().isEmpty()`).

---

## 8. Verificación (este host es Termux arm64, sin KVM)

- **Prohibido en local (`AGENTS.md` §3):** `./gradlew`, `cargo build`, `cargo check`, `cargo ndk`, `cargo test` (puede colgar el host).
- **Permitido en local:** `cargo fmt --all -- --check`, todos los `python3 scripts/check_*.py` y `scripts/test_*.py`, `cmp`, `git`, medición §1.3, y `javac` off-device contra `android.jar` (API 37) + librerías de Gradle cache + JUnit (`$TMPDIR/tc/`).
- **Regla obligatoria del harness local:** debe compilar **`app/src/main/java` Y `app/src/test/java`** (o todos los tests puros + con dependencias de Gradle cache) para detectar errores como el de `FloatingOverlayTest` antes de commitear.
- **Obligatorio en CI (GitHub Actions):** `gh run list` / `gh run view <id>` debe comprobarse tras la Fase S, tras cada clúster de Fase 4 (Rust) y tras cada hito de Fase 2/5. Nunca acumular commits locales sin CI verde.

---

## 9. Riesgos y rollback

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Data race en callbacks JNI/audio (como `OverlaySessionController.sessionId`) | Alta | Crítico | `volatile` obligatorio en todo contador/flag leído desde hilos nativos/audio; restaurar test de visibilidad. |
| Acumular commits con CI rojo | Alta | Alto | Regla §0.6: paro inmediato al primer CI rojo; harness local compila tests también. |
| Minificación disfrazada de refactor | Alta | Alto | Regla §0.5: prohibido colapsar bloques multi-sentencia o pasar de 120 cols; vigilar `code_chars` y `gt120`. |
| Boilerplate de interfaces `Host` que infla LOC neto | Alta | Medio | Regla §0.7: contabilizar archivos nuevos en `progress.md` §3.2; exigir ahorro neto por extracción. |
| Rust roto sin compilación local | Alta | Alto | Commits pequeños (1 módulo/clúster Rust por push) + espera activa a CI verde. |
| Pérdida de edge cases al reescribir tests heredados ricos | Media | Alto | Auditar asserts antes/después; conservar intactos los tests JVM ricos que ya funcionan. |

---

## 10. Commits y PRs

- Rama: `refactor/1.0.8-slim`.
- Formato: imperativo en inglés sin punto final (`fix:`, `refactor:`, `test:`, `docs:`, `chore:`).
- Granularidad: un cambio lógico o un módulo por commit, actualizando `progress.md` en el mismo commit.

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
  *(La versión previa sin `--follow` en `progress.md` y `AGENTS.md` ocultaba el historial previo al `git mv`, mientras que contar commits con `--oneline` daba falsos positivos sobre `git mv` puros `R100`. Con `^(A|M)` > 1 se detecta cualquier edición posterior a su creación o reescritura inicial.)*
- **Tests heredados que ya son JVM puros y completos** (`PostProcessorTest`, `Credential*Test`, `SubtitleTranslationPipelineTest`, etc.): **no es obligatorio reescribirlos** si mantienen 100 % de fidelidad y no bloquean ningún refactor; la métrica del programa aplica al código de producción, no a encoger tests buenos arriesgando edge cases.

---

## 13. Contrato de API objetivo (actualizado)

- **Sobreviven (con sus APIs públicas/package usadas por los tests):**
  `PostProcessor`, `PostProcessConfiguration`, `PromptProfiles`, `SettingsManager`, `NeuroSymbolicHarness`, `CorrectionLearner`, `SecureCredentialStore`, `CredentialOperations`, `MarkerFileHelper`, `ModelImportHelper`, `FileAudioChunks`, `DictationSessionLimit`, `DeviceMemoryPolicy`, `DeviceStorage`, `AudioRoutingPolicy`, `AudioDeviceManager`, `AudioRecordBridge`, `SourceLanguageResolver`, `SubtitleDisplayStabilizer`, `SubtitleContextWindow`, `OnDeviceSubtitleTranslator`, `InputFieldHeuristic`, `OverlayPillPolicy`, `OverlayScopePolicy`, `OverlayAnchorPolicy`, `ThemePrefs`, `App`.
- **Costuras creadas (`29` archivos hasta `faac2e2`):**
  `CaptionSegmentBuffer`, `CaptionWindow`, `CommittedTranscript`, `CredentialRedaction`, `HttpErrorText`, `LocalModelSettings`, `MarkerStore`, `ModelDownloadProgress`, `NativeLibraries`, `Notifications`, `OverlayBubblePosition`, `OverlayDelivery` (reemplazó a `FloatingDictationAccessibilityService.Delivery` con `OverlayDelivery.Kind`), `OverlayDismissTarget`, `OverlayGestures`, `OverlayNotifications`, `OverlayScopeController`, `OverlaySessionController` (**debe llevar `volatile int sessionId`**), `OverlaySnoozeController`, `OverlayTheming`, `OverlayWindowGeometry`, `PromptTemplate`, `ProviderEndpoint`, `RecognitionSessionPolicy`, `SubtitlePartialPolicy`, `SubtitleTextMetrics`, `SubtitleTranslationQueue`, `SystemBars`, `TextFieldSelection`, `UiNotify`.

---

## 14. Definition of Done

1. **CI 100 % verde** en GitHub Actions (`debug_telegram` + `android_release` `validation_only=true`) sobre el commit final, sin fallos en `testDebugUnitTest`, `lintDebug`, build nativo ni `cargo test`/`clippy`.
2. **Estabilidad y equivalencia 100 %:** 0 data races (`volatile` en todos los IDs de sesión), 0 fugas de estado (`OverlaySnoozeController`), todos los invariantes de §7 intactos.
3. **Calidad real de código:** 0 líneas minificadas (sin bloques multi-sentencia ni líneas >120 chars salvo URLs/literales), Rust realmente refactorizado (`crates/` y `src/`), `SettingsManager` sin duplicación mecánica de getters/setters, reducción neta sustancial de producción (≤ 16 154 si es limpio, o suelo real honestamente documentado archivo por archivo).
4. **Comentarios whitelist intactos:** todos los `// SAFETY:` en `unsafe`, justificaciones de `@SuppressWarnings`/`tools:ignore` y workarounds críticos presentes.
5. **Flota de tests coherente:** 0 tests rotos, auditoría de aserciones restaurada donde cayó, tests de los colaboradores nuevos, `tests/pending/run.sh` sin fallos bloqueantes, 0 ediciones ilegales a tests congelados.
6. **Los 6 gates Python ejecutables + 10 self-tests + `cargo fmt --all -- --check` verdes** (`verify_artifact_notices` y `verify_signing_identity` verdes en CI).
7. **Smoke manual en dispositivo arm64** anotado en `progress.md` §7.
8. `AGENTS.md`, `plan.md`, `progress.md` 100 % sincronizados con las cifras reales en disco.
