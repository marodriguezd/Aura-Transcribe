# plan.md — Reducción de código 1.0.8 (comentarios, code smells, optimización)

> **Estado: planificación cerrada. Ejecución NO iniciada.**
> Fecha de línea base: 2026-12-05 · Rama: `feat/v1.0.8` · Árbol limpio.
> Seguimiento vivo: **`progress.md`** (único tracker). Protocolo de reanudación
> tras compresión de contexto: **`AGENTS.md` §7**.
> Incluye la **reescritura completa de la flota de tests** (§12): los tests son el
> criterio de medida y **no se editan nunca** durante el programa.
> Este archivo es el plan de la 1.0.8. `PLAN.md` y `PROGRESS.md` (mayúsculas) son
> el registro histórico de la 1.0.7 y **no se tocan ni se renombran**.

---

## 0. Mandato y contrato de equivalencia

Objetivo del usuario, literal: **misma funcionalidad al 100 %, hasta la mitad de
líneas, sin comentarios innecesarios y sin code smells.**

De ahí se derivan tres reglas duras que gobiernan todo el programa:

1. **Equivalencia conductual, no equivalencia de texto.** Ningún cambio puede
   alterar: texto transcrito, orden/forma de callbacks, nombres o formato de
   markers, textos de UI en los 8 locales, códigos de error, tiempos (timeouts,
   delays, ventanas de snooze), ni el orden de llamadas al sistema (FGS,
   MediaProjection, AudioRecord, WindowManager).
2. **El ahorro nunca se fabrica.** No se borran tests, no se bajan aserciones, no
   se eliminan rutas defensivas load-bearing, no se vacían cuerpos de método, no
   se usa reflexión ni metaprogramación para "esconder" líneas. Si un archivo
   llega a su suelo real, se documenta y el déficit se redistribuye a archivos
   con margen. Ver §2.
3. **Un cambio estructural y un cambio de comportamiento nunca comparten
   commit.** Verde → transformar → verde → commit (skill `refactoring-patterns`,
   fase 6).
4. **Los tests son el contrato, no el resultado.** La flota nueva se escribe una
   vez (§12) y queda congelada: ni un `assert` se relaja, ni un caso se borra, ni
   un test se adapta al código. Cuando el test y el código discrepan, se cambia
   el código. Si un test exige edición para compilar, el contrato de API
   objetivo (§13) estaba mal definido y se corrige **el contrato antes de
   escribir el test**, no después.

---

## 1. Línea base medida (no estimada)

Medición reproducible con el script de §1.3. Fecha 2026-12-05, rama `feat/v1.0.8`.

| Ámbito | Ficheros | Líneas | Comentarios | En blanco | Código |
|---|---:|---:|---:|---:|---:|
| Java main (`app/src/main/java`) | 60 | **23 782** | 5 682 | 1 997 | 16 103 |
| Rust `src/` | 15 | **6 059** | 1 013 | 455 | 4 591 |
| Rust `crates/` | 11 | **2 467** | 232 | 248 | 1 987 |
| **Producción (objetivo del plan)** | **86** | **32 308** | **6 927** | **2 700** | **22 681** |
| Java test (`app/src/test`) — **se reescribe, no cuenta para el −50 %** | 47 | 11 176 | 1 216 | 1 615 | 8 345 |
| AndroidTest — **se conserva** (requiere device) | 1 | 172 | 27 | 22 | 123 |
| `res/xml` (layouts) — opcional, fase 5 | 14 | 2 662 | 0 | 309 | 2 353 |
| `res/values*/strings.xml` — **intocable** (8 locales) | — | 6 407 | — | — | — |

**Umbral contractual:** 32 308 → **≤ 16 154** líneas (−50,0 %).

Los tests **no** entran en esa cuenta: se reescriben (§12) pero su tamaño no es
una métrica de éxito. Lo que sí es métrica es que la flota nueva sea más
pequeña que la vieja (objetivo ≤ 60 % de 11 176 líneas) y que no tenga
comentarios que repitan el código.

### 1.1 Archivos que concentran la masa (70 % del total)

| Java | Líneas | | Rust | Líneas |
|---|---:|---|---|---:|
| `FloatingOverlayService` | 3 729 | | `subtitle.rs` | 1 467 |
| `PostProcessor` | 1 382 | | `engine.rs` | 1 217 |
| `PostProcessSettingsActivity` | 1 335 | | `voice_session.rs` | 845 |
| `SettingsManager` | 1 324 | | `recog_service.rs` | 773 |
| `LiveSubtitleService` | 1 280 | | `aura-core/corrector.rs` | 567 |
| `RustInputMethodService` | 1 226 | | `aura-llm/engine.rs` | 427 |
| `MainActivity` | 1 187 | | `assets.rs` | 426 |
| `FloatingDictationAccessibilityService` | 1 158 | | `src/corrector.rs` | 322 |
| `NeuroSymbolicHarness` | 857 | | `aura-core/context.rs` | 270 |
| `ModelsActivity` | 761 | | `aura-core/phonetic.rs` | 257 |
| `TranscribeFileActivity` | 752 | | `jni_util.rs` | 237 |
| `AudioDeviceManager` | 699 | | `transcribe_file.rs` | 233 |

### 1.2 Los "smells" no son código muerto

Verificado: **no hay miembros privados sin usar** (1 falso positivo, `isCjk`) y no
hay features huérfanas (`NeuroSymbolicHarness` lo usa `PostProcessor`;
`CorrectionLearner` lo usan IME, overlay y `CustomWordsActivity`). El ahorro no
viene de borrar código muerto: viene de **duplicación, métodos-dios, estado
paralelo, try/catch repetido y comentarios**. Eso hace el −50 % alcanzable pero
exige refactor real, no poda.

### 1.3 Script de medición (usar en cada checkpoint)

```bash
python3 - <<'EOF'
import os
def scan(d, exts):
    t=c=b=n=0
    for root,_,fs in os.walk(d):
        for f in fs:
            if f.endswith(exts):
                n+=1
                for line in open(os.path.join(root,f),encoding='utf-8',errors='ignore'):
                    s=line.strip(); t+=1
                    if not s: b+=1
                    elif s.startswith(('//','/*','*','*/')): c+=1
    return n,t,c,b
tot=0
for label,d,e in [("java-main","app/src/main/java",('.java',)),
                  ("rust-src","src",('.rs',)),("rust-crates","crates",('.rs',))]:
    n,t,c,b=scan(d,e); tot+=t
    print(f"{label:12} files={n:4d} total={t:6d} comments={c:5d} blank={b:5d} code={t-c-b:6d}")
print(f"{'PRODUCTION':12} total={tot:6d}  target<=16154  now_ratio={tot/32308:.3f}")
EOF
```

---

## 2. Presupuesto de reducción: aritmética honesta

El −50 % **no** sale de quitar comentarios. Los números:

- Comentarios totales: **6 927**. Se conservan ~**900** (ver §3) → −6 027.
- Líneas en blanco: **2 700**. Se conservan ~1 400 como separadores → −1 300.
- Subtotal "gratis": −7 327 → quedan **24 981** líneas.
- Para llegar a 16 154 hay que quitar **8 827 líneas de código real**:
  **−38,9 % del código** (22 681 → 13 854).

Ese 38,9 % es el verdadero trabajo. Es alcanzable porque el código tiene
duplicación mecánica masiva (evidencia en §4), pero **no en todos los archivos**:
una clase de política pura de 120 líneas no baja a 60 sin volverse ilegible.

### 2.1 Hitos (checkpoints de decisión, no de calendario)

| Hito | Total | Ratio | Qué exige |
|---|---:|---:|---|
| **A** | 22 600 | −30 % | Solo comentarios + blancos + duplicación mecánica (helpers). Riesgo casi nulo. |
| **B** | 19 400 | −40 % | Extracción de métodos-dios y dedup de estado. Requiere tests verdes. |
| **C** | ≤16 154 | −50 % | Descomposición de las 8 clases-dios en colaboradores cohesivos. Techo contractual. |
| **Suelo** | 17 200 | −46,7 % | Si C no se alcanza sin riesgo conductual, se para aquí y se reporta con evidencia. |

Regla: **el hito C es el objetivo; el suelo es un resultado legítimo solo si
`progress.md` documenta archivo por archivo por qué no baja más.**

### 2.2 Presupuesto por clúster (suma exacta = 16 150)

| # | Clúster | Archivos | Base | Objetivo | Δ |
|---|---|---|---:|---:|---:|
| C1 | Overlay flotante | `FloatingOverlayService` | 3 729 | 1 750 | −53 % |
| C2 | Accessibility | `FloatingDictationAccessibilityService` | 1 158 | 500 | −57 % |
| C3 | IME | `RustInputMethodService` | 1 226 | 600 | −51 % |
| C4 | Ajustes y credenciales | `SettingsManager`, `SecureCredentialStore`, `CredentialMigration`, `MarkerFileHelper` (2 444) | 2 444 | 1 150 | −53 % |
| C5 | Post-proceso | `PostProcessor`, `PostProcessSettingsActivity`, `PromptProfiles`, `AppProfileRules`, `LocalLlmModelStore`, `LocalLlmBridge` (3 812) | 3 812 | 1 800 | −53 % |
| C6 | Activities | `MainActivity`, `ModelsActivity`, `TranscribeFileActivity`, `RecognizeActivity`, `LiveSubtitleActivity` (3 344) | 3 344 | 1 550 | −54 % |
| C7 | Subtítulos y audio | `LiveSubtitleService`, `AudioDeviceManager`, `AudioRecordBridge`, `VoiceRecognitionService`, `SubtitleDisplayStabilizer`, `OnDeviceSubtitleTranslator`, `SourceLanguageResolver`, `SubtitleContextWindow`, `AudioRoutingPolicy` (3 715) | 3 715 | 1 750 | −53 % |
| C8 | Cola Java | resto (`NeuroSymbolicHarness` 857, `CorrectionLearner` 503, `App`, `ModelImportHelper`, políticas, helpers) (4 354) | 4 354 | 2 100 | −52 % |
| | **Java subtotal** | | **23 782** | **11 200** | **−52,9 %** |
| C9 | **Rust** (JNI, engine, subtitle, audio, corrector, LLM) | 26 | 8 526 | 4 950 | −41,9 % |
| | **TOTAL** | 86 | **32 308** | **16 150** | **−50,0 %** |

Nota deliberada: **Rust baja menos (−42 %) que Java (−53 %)** porque el código
Rust es `unsafe`/JNI con invariantes de memoria; forzar −53 % ahí sería
irresponsable. La diferencia la paga Java, donde la duplicación es mecánica y
está cubierta por 11 176 líneas de tests JVM.

---

## 3. Qué es un comentario innecesario (y qué NO se toca)

**Se elimina:**

- Comentarios que repiten el código (`// incrementa el contador`, `// set the text`).
- Cabeceras de sección decorativas (`// ---- setup ----`, `// ===== region =====`).
- Historial de cambios inline (`// 1.0.6: antes hacíamos X`, `// fixed in #123`).
- Código comentado (no hay, pero regla para el futuro).
- Javadoc de métodos privados triviales que solo reformula la firma.
- Comentarios obsoletos o que contradicen el código actual.
- Explicaciones largas de algo que se entiende mejor con un nombre de método:
  se sustituyen por el método extraído (skill `clean-code` §3).

**Se conserva (obligatorio, no negociable):**

1. Cabeceras de licencia MIT y avisos legales de cualquier archivo.
2. `// SAFETY:` en cada bloque `unsafe` de Rust (hoy 6; deben seguir existiendo,
   y añadirse en los que se toquen si falta).
3. Justificación de cada `@SuppressWarnings`/`tools:ignore` **en el lugar** —
   `AGENTS.md` §6 lo exige explícitamente.
4. Comentarios "por qué" de workarounds de plataforma que nadie puede deducir del
   código: orden obligatorio de FGS `mediaProjection` (Android 14+), `Root = null`
   en `inflate` (WindowManager/IME), `TYPE_BLE_SPEAKER` excluido, offset de
   `TYPE_APPLICATION_OVERLAY`, `pp_default_prompt` en una sola línea XML con `\n`
   (AAPT2 colapsa newlines), trampa de `READ_USER_DICTIONARY`.
5. Notas de invariante de concurrencia: por qué `Engine` re-lee
   `model_language` en cada `run()`, por qué `catch_unwind` + recuperación de
   mutex envenenado, por qué el callback de audio no puede hacer trabajo O(n).
6. Cualquier comentario que un gate (`scripts/*.py`) lea o que documente un
   contrato citado en `AGENTS.md` §4.

**Tope de comentarios:** ~900 líneas en total (≈1 por archivo no trivial). Si un
archivo se queda sin el comentario que explicaba el porqué y ese porqué ya está
en `AGENTS.md`, se añade un puntero de una línea (`// ver AGENTS.md §4.4`) en vez
de repetirlo.

---

## 4. Catálogo de smells con evidencia (medido, no supuesto)

| # | Smell | Evidencia exacta | Refactoring (skill) |
|---|---|---|---|
| S1 | **Bloque `findViewById` duplicado** | `FloatingOverlayService`: bloque de 25 líneas idéntico en `setupOverlayView()` (531) y `reapplyTheme()` (2738) | Extract Method `bindOverlayViews()` (`refactoring-patterns`, Extract Method) |
| S2 | **Método-dios de re-tematización** | `reapplyTheme()` = 242 líneas: guarda 15 estados de vista a mano, quita la vista, reinfla, reasigna 25 ids, restaura 15 estados | Replace Method with Method Object + re-derivar en vez de guardar (`refactor-method-complexity-reduce`) |
| S3 | **`catch (Throwable) { Log }` repetido** | 104 en Java; **45 solo en `FloatingOverlayService`**, casi todos con la misma forma de 3 líneas | Extract helper `safely(String what, Runnable)` o narrowing a excepciones concretas (`clean-code` §4) |
| S4 | **`catch (Throwable)` prohibido por el propio contrato** | `AudioRecordBridge` líneas 77/128/139/158/175 — `AGENTS.md` §4.4 dice "no blanket catch en rutas de routing" | Narrowing documentado + un único helper de release |
| S5 | **Método-dios de IME** | `RustInputMethodService.onCreateInputView()` = 293 líneas (tema + inflate + 20+ `findViewById` + 10 listeners) | Extract Method por responsabilidad (`refactor`) |
| S6 | **Descarga de modelo con duplicación de post-UI** | `MainActivity.startDebugModelDownload()` 206 líneas; **6 copias** del bloque `ui = sActiveInstance.get(); if (ui!=null) ui.runOnUiThread(... isFinishing/isDestroyed ...)`; cuerpo del `try` sin indentar (919+) | Extract `postToUi(Runnable)` + indentation fix (`clean-code`) |
| S7 | **God class de 123 métodos** | `FloatingOverlayService`: 3 729 líneas, 123 métodos (scope, caret, drag, panel, entrega, tema, notificación, sesión, haptics) | Extract Class en colaboradores: `OverlayWindowGeometry`, `OverlaySnoozeController`, `OverlayDelivery`, `OverlayTheming`, `OverlayGestures`, `OverlayNotifications` (`refactor`, Extract Class) |
| S8 | **Estado paralelo en flags booleanos** | `mScopeHidden`, `mIsResting`, `mIsRestingInPlace`, `mResultPending`, `mPillConfirmShowing`, `mIsRecording`, `mSnoozed`, `mHoldRecording`… | Replace Type Code/booleans with a single derived state (`refactoring-patterns`, Organizing Data) — **solo si la tabla de verdad es idéntica** |
| S9 | **Ajustes como métodos repetidos** | `SettingsManager`: 65 métodos / 1 324 líneas; 86 usos de `MarkerFileHelper` con el mismo patrón get/set por archivo | Tabla de markers + `readMarker/writeMarker` genéricos (`refactor`, Replace Duplicated Code with Table) |
| S10 | **Carga de librerías nativa repetida** | 16 `System.loadLibrary` en 6 superficies, cada una con su `try/catch` y orden | `NativeLibraries.ensureLoaded()` con el orden `c++_shared` → motor |
| S11 | **`Context`/inflater temático repetido** | Patrón `ThemePrefs.wrapForNight` + `ContextThemeWrapper` + `DynamicColors` + `inflate(...,null)` en overlay, IME y activities | `ThemePrefs.themedInflater(Context)` |
| S12 | **`Toast.makeText` repetido** | 42 usos, varios con el mismo helper de duración/coleo | `UiNotify.toast(ctx, res)` |
| S13 | **Builders de notificación/FGS duplicados** | overlay + `VoiceRecognitionService` + subtítulos | `Notifications` helper común |
| S14 | **Rust: `clone()` defensivo y plumbing JNI** | 88 `.clone()`; 12 `env.new_string` con el mismo `match`/`?`; 8 `catch_unwind` | `m15-anti-pattern` + `rust-best-practices` (Ch.1/Ch.4) |
| S15 | **Rust: bloques de match largos** | `subtitle.rs` (1 467) y `engine.rs` (1 217) con ramas extensas | Extract fn por rama; `impl` de enums (`refactor-method-complexity-reduce`) |
| S16 | **Métodos largos varios** | `PostProcessSettingsActivity` 146 líneas (1181); `SettingsManager` 124 (981); `TranscribeFileActivity` 195 (404); `MainActivity` 175 (193); `FloatingDictationAccessibilityService` 100 (861) | Extract Method + Guard Clauses |
| S17 | **`var`/records/switch-expression no usados** | Java 17 disponible; hay cadenas de `if/else if` sobre enums y `new int[]{...}` por todas partes | Idiomas Java 17 (`clean-code` §2, `principle-subtract-before-you-add`) |

**Anti-smell (NO tocar aunque lo parezca):** los `catch (Throwable)` de arranque
de FGS/`addView` (evitan crash-loop, comentados), las 4 `expect()` de Rust (2 en
`build.rs`, 2 en tests), el re-leer `model_language`, la doble pasada de
`att_context_right`, los contadores de generación de sesión, `mScopeStateKnown`
antes del primer foco, y todo marcador cuyo nombre/formato lea Rust.

---

## 5. Estrategia: fases y una skill por fase

| Fase | Alcance | Skill principal | Gate de salida |
|---|---|---|---|
| **0** | Inventario y presupuesto por archivo | `refactor` + `m15-anti-pattern` | `progress.md` con 86 filas base/objetivo |
| **T** | Flota de tests nueva y congelada (§12) | `mattpocock/skills@tdd` (rojo primero) + `clean-code` §5 | Bucket K 100 % verde; bucket T compilando por archivo con `PASS x/y` |
| **1** | Comentarios y blancos (mecánico) | `clean-code` §3 | −7 300 líneas, CI verde, sin cambios de código |
| **2** | Helpers transversales (S1, S3, S10–S13, S16) | `refactoring-patterns` | Hito A (22 600) |
| **3** | Métodos-dios Java (S2, S5, S6, S9) | `refactor-method-complexity-reduce` | Hito B (19 400) |
| **4** | Rust (S14, S15) | `m15-anti-pattern` + `rust-best-practices` | `cargo fmt --check` + CI `test`/`clippy` |
| **5** | Descomposición de god classes (S7, S8) + layouts | `refactor` (Extract Class) + `principle-subtract-before-you-add` | Hito C (≤16 154) o suelo documentado |
| **6** | Cierre: auditoría y gates completos | `remove-technical-debt` (disciplina de fases) + `minimalist-review` (guts check de alcance) | Definition of Done §14 |

Orden obligatorio: **0 → T → 1 → 2 → 3 → 4 → 5 → 6**. La fase T va **antes** de
tocar una línea de producción: sin la flota congelada no hay medida. La fase 5 no
empieza sin fase 2 y 3 cerradas porque descomponer una clase-dios sin haber
extraído antes los helpers transversales duplica el trabajo.

La fase T **sí se ejecuta** en este programa (no es planificación): el usuario la
pidió explícitamente y es la herramienta de medida del resto.

---

## 6. Fases en detalle

### Fase 0 — Inventario y presupuesto

1. Ejecutar §1.3 y volcar el resultado en `progress.md` (tabla por archivo).
2. Repartir el objetivo de cada clúster (§2.2) entre sus archivos, con la regla:
   `objetivo_i = código_i × 0,62 + comentarios_retenidos_i + blancos_i × 0,5`.
3. Marcar los archivos **intocables** (ver §7) y los **protegidos** (los que
   sólo admiten fase 1: `MarkerFileHelper`, políticas puras ya pequeñas).
4. Congelar el baseline en un commit vacío de documentación:
   `docs: record 1.0.8 code-reduction baseline`.
5. **Gate:** 86 filas con base y objetivo; suma de objetivos ≤ 16 154.

### Fase T — Flota de tests nueva y congelada

**Objetivo:** una única flota, escrita contra el estado final, que sirva de
termómetro mientras el código se refactoriza. Sin editar tests nunca.

**T0 — Extraer el contrato de comportamiento.** Leer los 47 archivos de
`app/src/test` y volcar en `docs/test-contract.md` **solo aserciones de
comportamiento** (entradas → salidas), sin nombres de métodos privados ni
estructura. Ese documento es la fuente de verdad para escribir la flota nueva y
sobrevive a la compresión de contexto.

**T1 — Congelar el contrato de API objetivo (§13).** Fijar por escrito exactamente las
costuras que la flota puede tocar: clases públicas existentes que
sobreviven + los colaboradores nuevos que la fase 5 va a crear (`MarkerStore`,
`NativeLibraries`, `OverlaySnoozeController`, `OverlayDelivery`, `OverlayTheming`,
`OverlayWindowGeometry`, `OverlayGestures`, `OverlayNotifications`, `UiNotify`,
`Notifications`). A partir de aquí, esos nombres son **contrato**: si la
implementación quiere otro nombre, se renombra la implementación.

**T2 — Escribir la flota en tres buckets.**

| Bucket | Qué contiene | Ubicación | Estado hoy |
|---|---|---|---|
| **K (contrato vivo)** | Invariantes + goldens de comportamiento que ya existen: corrector ES/EN, prompts/presets, fallback del post-proceso, markers, credenciales, chunking, guardas de sesión, routing de audio, políticas del overlay, memoria por dispositivo | `app/src/test/java/dev/notune/transcribe/` | **Verde desde el minuto uno** |
| **T (objetivo)** | Comportamiento que exige la arquitectura final: helpers transversales, colaboradores del overlay, tabla de markers, estados derivados | `tests/pending/java/dev/notune/transcribe/` | **Rojo**: la clase aún no existe o no cumple |
| **G (proceso)** | Los 8 gates Python y sus self-tests | `scripts/` | **No se tocan** (son legales/CI) |

Reglas de escritura (idénticas para K y T):

- Nombre de test = escenario + resultado esperado (`shouldRejectDigitalField`).
- Arrange-Act-Assert visible; un concepto por test.
- Sin comentarios que repitan el código; como máximo un `// ver docs/test-contract.md §X`.
- Nada de `Thread.sleep`; tiempo inyectado. Nada de red, disco real ni Android.
- Los valores esperados se copian del contrato, **nunca** se ejecutan para
  descubrirlos (`assert something wrong, read the failure` solo en T0).

**T3 — Sustituir la flota vieja por clúster.** La flota vieja no es parte del
programa: sus 47 archivos se reemplazan por la flota nueva y desaparecen. Para no
quedarse sin red de seguridad a mitad de camino, el reemplazo se hace **clúster a
clúster**: cuando las aserciones de un archivo viejo viven ya en K o T, el archivo
se borra (mapeo anotado en `progress.md`). Al cerrar T3 el contador es `0/47` y
solo existe la flota nueva. Ese es el estado que describen `plan.md` y
`progress.md`.

**T4 — Promoción (durante las fases 2-5).** Cuando un clúster alcanza su estado
objetivo, sus tests pasan de rojo a verde y se promocionan con
`git mv tests/pending/java/dev/notune/transcribe/XTest.java app/src/test/java/dev/notune/transcribe/XTest.java`.
El paquete ya es el final, así que la promoción es un movimiento puro: **cero
ediciones**. Si un test no compila al promocionarse, se arregla el código.

**Runner (bucket T, sin Gradle).** `tests/pending/run.sh`: compila **cada archivo
por separado** con `javac` (SDK 37 + JUnit del repo o jar en `/tmp`) y ejecuta;
un archivo cuyo tipo aún no existe cuenta como `FAIL` de ese archivo, no rompe el
resto. Salida única y parseable: `TARGET PASS x/y`. Se guarda en
`progress.md` en cada checkpoint; `y` no cambia nunca, `x` solo sube.

**Gate de la fase T:** bucket K 100 % en verde con el código **sin tocar** (si K
falla hoy, la aserción estaba mal extraída, no el código); bucket T con `x/y`
registrado y `y` congelado; `docs/test-contract.md` completo; 47 archivos viejos
con su mapeo de reemplazo anotado.

**Coste:** ~11 000 líneas de test a reescribir. Se hace por clúster (C1…C9) en
el mismo orden que el código, y no bloquea la fase 1 (comentarios), que puede
empezar con K cerrado.

### Fase 1 — Comentarios y blancos (mecánica, riesgo ~0)

- Aplicar §3 archivo por archivo, en commits por clúster (C1…C9).
- No tocar una sola línea de código en esta fase: el diff debe ser solo borrado
  de comentarios/blancos y, como máximo, un `// ver AGENTS.md §X` de reemplazo.
- Colapsar líneas en blanco dobles; mantener una entre métodos y una entre
  secciones lógicas.
- **Gate:** `git diff --stat` muestra solo `-`; CI verde; `cargo fmt --check`;
  `javac` off-device de los archivos tocados; ratio total ≤ 24 981.

### Fase 2 — Helpers transversales

Por orden de retorno y riesgo:

1. **S10** `NativeLibraries.ensureLoaded()` — 6 superficies, orden garantizado.
2. **S13/S12** `Notifications` + `UiNotify` — unifica toasts y builders.
3. **S11** `ThemePrefs.themedInflater()` — unifica tema+inflate.
4. **S1** `bindOverlayViews()` — mata la duplicación de 25 líneas.
5. **S3/S4** `safely()` acotado + narrowing de `catch (Throwable)` en routing.
6. **S6** `postToUi(Runnable)` en `MainActivity`.
7. **S9** tabla de markers en `SettingsManager` (mayor riesgo de la fase: los
   nombres de archivo son contrato con Rust → tabla **generada desde los
   nombres actuales**, con test que compara la lista literal).
- **Gate:** cada helper llega con su uso migrado en el mismo commit y CI verde.
  Sin helpers "para el futuro": si un helper tiene un solo uso, no se crea
  (`principle-subtract-before-you-add`). **T3 cerrado:** cero archivos de la
  flota vieja. A partir de este punto existe una sola flota (K + T pendientes de
  promoción), tal y como pide el mandato.

### Fase 3 — Métodos-dios Java

- **S2** `reapplyTheme`: sustituir el guardado/restaurado manual de 15 estados por
  **re-derivación** desde el estado del servicio (`updatePillGlyph`,
  `updateStopButtonVisibility`, `applyScopeVisibility`, `showBodyText`…), que ya
  son la única fuente de verdad según `AGENTS.md` §4.4. Objetivo: 242 → ~60.
- **S5** `onCreateInputView`: partir en `buildThemedInputView()`,
  `bindInputViews()`, `wireInputListeners()`, `restoreInputState()`.
- **S6** `startDebugModelDownload`: extraer `prepareModelsDir()`,
  `checkFreeSpace()`, `downloadToTemp()`, `postToUi()`; arreglar la indentación
  del `try`.
- **S16** el resto de métodos > 60 líneas, uno por commit.
- **Gate:** Hito B; tests JVM verdes; `lintDebug` sin nuevas supresiones.

### Fase 4 — Rust

- `crates/*` primero (sin JNI, riesgo bajo), `src/*` después.
- **S14:** eliminar `clone()` innecesario (pasar `&str`/`&[T]`/`Cow`), unificar el
  plumbing `env.new_string` en un helper que preserve el manejo de excepciones
  JNI, y mantener **todos** los `catch_unwind` y la recuperación de mutex
  envenenado (son contrato, no smell).
- **S15:** extraer ramas de `match` a funciones con nombre; no cambiar el orden de
  matching (afecta comportamiento).
- Añadir `// SAFETY:` donde falte al tocar un `unsafe`.
- **Gate:** `cargo fmt --all -- --check` local; `cargo test`/`clippy` **solo en
  CI** (host arm64 Termux: prohibido `cargo build/check/test` local, `AGENTS.md`
  §3); `scripts/check_jni_parity.py` verde con **37** declaraciones.

### Fase 5 — God classes y layouts

- **S7** descomposición de `FloatingOverlayService` en colaboradores con estado
  explícito. Regla de seguridad: **cada colaborador se extrae con su estado y sus
  transiciones juntos**, y el servicio conserva el orden de las llamadas.
  Prohibido introducir un bus de eventos o reflexión para reducir líneas.
- **S8** solo si se puede escribir una tabla de verdad que reproduzca los 8 flags
  actuales; si no, se deja y se anota como decisión.
- Layouts (`res/layout`, 2 662 líneas): unificar estilos repetidos en
  `styles.xml`, quitar atributos redundantes; **nunca** tocar `strings.xml`.
- **Gate:** Hito C, o informe de suelo: para cada archivo que no llega, la razón
  concreta y las líneas que faltan.

### Fase 6 — Cierre

- Auditoría final de comentarios: ¿queda alguno que repita el código?
- Auditoría de smells: repetir el inventario de §4 y demostrar que cada S está
  cerrado o justificado.
- Revisión de "¿esto sigue siendo legible?" — si un archivo quedó más críptico
  que antes, se revierte esa pieza aunque cueste líneas (`clean-code`: la
  métrica no es el número, es el lector).
- Actualizar `AGENTS.md` solo si algún contrato cambió de *forma* (no debería).

---

## 7. Invariantes intocables (lista de "no optimizar")

Contratos de `AGENTS.md` que **se ven como smells y no lo son**. Cualquier PR que
los toque se rechaza:

1. `AndroidManifest.xml` sin `android:process`.
2. **37** declaraciones JNI con paridad exacta y nombres `Java_dev_notune_transcribe_*`.
3. Nombres y firmas de callbacks: `onStatusUpdate`, `onTextTranscribed`,
   `onAudioLevel`, `onRmsChanged`, `onSubtitleText`, `onPartialText`, `onAutoStop`.
4. Orden de carga: `c++_shared` → motor (`android_transcribe_app` / `aura_llm`).
5. `panic::catch_unwind` + recuperación de mutex envenenado en `transcribe_shared`.
6. `Engine` re-lee `model_language` en cada `run()`; reintento de
   `att_context_right` con `None`.
7. Nombres, semántica y atomicidad de todos los markers de `filesDir()`
   (`auto_record`, `model_language`, `floating_bubble_pos`, `pp_local_model`, …).
8. `pp_api_key_enc` cifrado + `CredentialOperations` fuera del hilo principal.
9. `MAX_FINAL_LAG_SAMPLES=8s`, `MAX_PARTIAL_LAG_SAMPLES=3s`, `MAX_PARTIAL_COST_SECS=2.0`
   y el orden FGS `mediaProjection`.
10. `pp_default_prompt` / `pp_style_*` en **una sola línea XML** con `\n`.
11. `ai` 48 dp de touch target; `resultPending` como única fuente de verdad.
12. 8 locales completos; `scripts/check_translations.py` verde.
13. `kotlin-stdlib` 1.8.22 constraint; `lintDebug` con `abortOnError=true`.
14. Textos legales byte-idénticos a sus copias empaquetadas; SHA-256 del modelo y
    revisión de Hugging Face sincronizados.
15. `release notes` 125–250 palabras, sólo la versión publicada.

---

## 8. Verificación (este host es Termux arm64, sin KVM)

**Permitido en local** (`AGENTS.md` §3):
`cargo fmt --all -- --check`, todos los `python3 scripts/check_*.py` y
`scripts/test_*.py`, `cmp`, `git`, `javac` off-device con el SDK 37 (patrón ya
usado en la 1.0.7) y ejecución de tests JVM puros con un shim de JUnit en
`$TMPDIR` (no se commitea).

**Harness local de typecheck (reconstruible, no se commitea).** `/tmp` no es
escribible en Termux y desaparece entre sesiones; el harness vive en
`$TMPDIR/opencode/tc/` y se rehace en minutos:

1. `libs/`: copiar todos los `.jar` del caché de Gradle
   (`~/.gradle/caches/modules-2`) y extraer el `classes.jar` de cada `.aar`.
   Los AAR modernos **no** traen las clases `R` (non-transitive R).
2. `gen/dev/notune/transcribe/R.java`: generar solo los símbolos que usan las
   fuentes (parseo de `R.<tipo>.<nombre>`), con `int = 0`; idem
   `BuildConfig.java` (`DEBUG = true`, `APPLICATION_ID`).
3. Stubs para los `R.attr` de librería referenciados
   (`androidx.appcompat.R.attr.*`, `com.google.android.material.R.attr.*`).
4. `javac -proc:none -source 17 -target 17 -cp "android-37.0/android.jar:libs/*`
   sobre `app/src/main/java` + `gen/`. El resultado útil es «0 errores»: no
   ejecuta nada, pero atrapa cualquier rotura de tipos, firmas o símbolos antes
   de tocar CI.

Con eso se puede editar Android sin device y sin Gradle, como exige §8 para la
fase 5.

**Prohibido en local:** `./gradlew`, `cargo build`, `cargo check`, `cargo ndk`,
`cargo test` (puede colgar el host).

**Obligatorio en CI** tras cada fase (workflows existentes, sin cambios):
- `debug_telegram.yml` en push a `feat/**`: validación + build debug.
- `android_release.yml` con `workflow_dispatch` y `validation_only=true` antes
  de cualquier tag (no se publica nada en este programa).
- Seguimiento con `gh run list` / `gh run view`.

**Matriz mínima por fase:**

| Comprobación | Local | CI |
|---|---|---|
| `check_jni_parity.py` (37) | sí | sí |
| `check_translations.py` | sí | sí |
| `check_repo_hygiene.py` | sí | sí |
| `check_release_notes.py`, `check_license_docs.py`, `check_release_workflow.py` | sí | sí |
| `test_check_*.py` | sí | sí |
| `javac` de archivos tocados | sí | — |
| `lintDebug` | no | sí |
| `testDebugUnitTest` | no | sí |
| `assembleDebug` + build nativo | no | sí |
| `cargo fmt --check` | sí | sí |
| `tests/pending/run.sh` (bucket T, `PASS x/y`) | sí | no (rojo esperado) |
| bucket K (`:app:testDebugUnitTest`) | no | sí, **obligatorio 100 %** |

**Gate humano final (device arm64):** instalar el APK de CI y recorrer, con
`docs/ui/overlay-1.0.7.md` como referencia: overlay (pill, spinner, paste, snooze
de 10 min, caret), IME, popup, servicio de reconocimiento, subtítulos,
transcripción de fichero, importación de modelo, post-proceso local y cloud. Sin
esto el programa no se declara cerrado, solo "compilado"; se anota en
`progress.md` §7 como no verificado.

---

## 9. Riesgos y rollback

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Cambio sutil de comportamiento en overlay (estado derivado mal) | Alta | Alto | Un colaborador por commit; tabla de verdad escrita antes; `docs/ui/overlay-1.0.7.md` como especificación; device smoke al cerrar C1 |
| Comentario eliminado que era el único sitio del "por qué" | Media | Medio | §3 lista blanca; si el porqué no está en `AGENTS.md`, se añade allí **antes** de borrar |
| Gate Python que depende de texto del código | Media | Medio | Ejecutar los 8 gates tras cada commit; nunca tocar `scripts/` en este programa |
| Conflicto de merge con trabajo de features en `feat/v1.0.8` | Media | Medio | Rama propia `refactor/1.0.8-slim` desde `feat/v1.0.8`; PR único al final |
| Rust roto sin poder compilar local | Alta | Alto | Cambios Rust solo en fase 4 y en commits pequeños; validación exclusiva por CI; nunca dos clusters Rust en un commit |
| Métrica que empuja a código ilegible | Media | Alto | Regla de reversión §6 fase 6; el suelo documentado es un resultado válido |
| Bucket T en rojo rompe el pipeline y no se puede construir el APK | Alta | Alto | El bucket T vive **fuera** de los source sets de Gradle; CI solo ejecuta K. El rojo se mide con `tests/pending/run.sh`, nunca con Gradle |
| La flota nueva pierde un caso límite que sí cubría la vieja | Media | Alto | T3 exige mapeo `viejo → nuevo` archivo por archivo antes de borrar; revisión cruzada de `docs/test-contract.md` |
| Test nuevo exige edición al promocionarse | Media | Medio | Solo se permite `git mv`; si no compila, se corrige el código o se reescribe el contrato §13 **antes** de promocionar |

**Rollback:** cada fase es un conjunto de commits independientes sobre
`refactor/1.0.8-slim`; revertir una fase = `git revert` de su rango. Nada se
publica ni se etiqueta, así que el rollback no afecta a usuarios.

---

## 10. Commits y PRs

- Rama: `refactor/1.0.8-slim` desde `feat/v1.0.8`.
- Formato: imperativo en inglés sin punto final (`refactor:`, `docs:`, `chore:`).
- Granularidad: **un archivo o un helper por commit**; la fase 1 puede agrupar
  por clúster.
- Cada commit: `check_jni_parity` + `check_translations` + `check_repo_hygiene`
  verdes como mínimo; los 8 gates antes de cada merge a la rama.
- Un solo PR al final, con tabla antes/después por archivo y el informe de suelo.
- `CHANGELOG.md`: una entrada al cerrar, sin cambios de comportamiento.

---

## 11. Fuera de alcance (explícito)

- `app/src/androidTest/**` (1 archivo que necesita device; se conserva tal cual).
- `res/values*/strings.xml` (8 locales = feature).
- `scripts/**` (gates legales/CI) y `.github/workflows/**`.
- `app/build.gradle.kts`, `Cargo.toml`, versiones fijadas, flags de compilación.
- Cualquier feature nueva, cualquier cambio de copy, cualquier cambio visual.
- Borrar features para ahorrar líneas (p. ej. `NeuroSymbolicHarness`): si el
  usuario quiere, es otro programa.

---

## 12. Flota de tests: la flota final, congelada

La fase T (§6) define el contenido. Esta sección fija las reglas que hacen que la
flota sirva como termómetro y no como decoración.

**La flota ES la flota final.** `app/src/test` contiene los tests escritos para el
estado final del código (bucket K) y `tests/pending` los que aún no puede pasar
(bucket T). Los 47 archivos heredados **no son la flota**: son material de
partida que se sustituye y desaparece por completo (T3). Ningún documento de
este programa describe el estado actual de los tests como si fuera el objetivo.

**Regla de oro:** un test escrito se considera **inmutable**. Permitido sobre un
test: `git mv` para promocionarlo. Prohibido: cambiar un `assert`, un valor
esperado, un nombre, un `@Test`, un helper, o añadir un `assumeTrue` para
saltarlo. La auditoría es un comando:

Las únicas dos operaciones legales sobre un test son **crearlo** (una vez) y
**moverlo** con `git mv` al promocionarlo. La auditoría cuenta commits por
archivo: más de uno después del baseline significa que alguien lo retocó.

```bash
for f in $(git ls-files 'app/src/test/*.java' 'tests/pending/*.java'); do
  n=$(git log --oneline 06c9f35..HEAD -- "$f" | wc -l)
  [ "$n" -gt 1 ] && echo "EDITED ${n}x $f"
done
# salida vacía = ninguna prueba congelada fue editada
```

**Orden de promoción:** de C1 a C9, igual que el código. Un archivo del bucket T
solo se promociona cuando está 100 % verde; mientras tenga un caso rojo, se queda
en `tests/pending/` con el resto de su archivo (nunca se parte un archivo).

**Medida por checkpoint (obligatoria en `progress.md`):**

| Métrica | Comando | Esperado |
|---|---|---|
| Producción | script §1.3 | desciende hacia ≤16 154 |
| K verde | `./gradlew testDebugUnitTest` (CI) | 100 %, siempre |
| T verde | `bash tests/pending/run.sh` | `PASS x/y`, `y` constante, `x` monótono |
| Tests editados | el bucle de arriba (commits por archivo ≤ 1) | vacío |
| Viejos restantes | contar los `*.java` en `app/src/test/java/dev/notune/transcribe` | baja hasta 0 viejos |

**Qué NO se puede hacer para "poner verde":** tocar el test, relajar el valor
esperado, envolver el fallo en `try/catch`, marcar `@Ignore`, o cambiar el runner
para que omita archivos. Si un caso es imposible de cumplir, el problema es el
contrato (§13) y se corrige **antes** de escribir ese test.

**El bucket T también es la especificación de la fase 5.** Los tests de
`OverlaySnoozeController`, `OverlayDelivery`, etc. describen las transiciones
permitidas; el código se escribe para cumplirlos, no al revés.

---

## 13. Contrato de API objetivo (costuras que la flota puede tocar)

Solo estas costuras son visibles para los tests. Todo lo demás es libre de
cambiar de forma.

**Sobreviven (no se renombran, no se mueven de paquete):**
`PostProcessor`, `PostProcessConfiguration`, `PromptProfiles`, `SettingsManager`
(solo sus métodos `static` de prompt/markers), `NeuroSymbolicHarness`,
`CorrectionLearner`, `SecureCredentialStore`, `CredentialOperations`,
`MarkerFileHelper`, `ModelImportHelper`, `FileAudioChunks`, `DictationSessionLimit`,
`DeviceMemoryPolicy`, `DeviceStorage`, `AudioRoutingPolicy`, `AudioDeviceManager`
(solo API pública), `AudioRecordBridge` (solo API pública),
`SourceLanguageResolver`, `SubtitleDisplayStabilizer`, `SubtitleContextWindow`,
`OnDeviceSubtitleTranslator` (solo API pública), `InputFieldHeuristic`,
`OverlayPillPolicy`, `OverlayScopePolicy`, `OverlayAnchorPolicy`,
`ThemePrefs`, `App`.

**Se crean en la fase 2/5 y son contrato desde ahora:**
`MarkerStore` (tabla de markers + lecturas tipadas), `NativeLibraries`,
`UiNotify`, `Notifications`, `TextFieldSelection` (selección/caret pura, extraída
de `FloatingDictationAccessibilityService`), `OverlaySnoozeController`,
`OverlayDelivery`, `OverlayTheming`, `OverlayWindowGeometry`, `OverlayGestures`,
`OverlayNotifications`, `OverlaySessionController`.

**Paquete de los tests:** siempre `dev.notune.transcribe`, también en el bucket T,
para que la promoción sea `git mv` sin editar imports.

**Prohibido en los tests:** reflexión, `Class.forName`, nombres de campos
privados, mocks de `View`/`WindowManager`/JNI, tiempo real, `Thread.sleep`.

---

## 14. Definition of Done

1. Total producción **≤ 16 154** líneas, o suelo ≥ 17 200 con informe aprobado.
2. Cero comentarios que repitan el código; §3 lista blanca intacta y ampliada
   donde falte `// SAFETY:`.
3. Inventario §4: cada smell cerrado o justificado por escrito.
4. **Flota nueva = única flota.** Los 47 archivos viejos borrados con su mapeo
   de reemplazo, bucket K 100 % verde, bucket T 100 % verde y **cero ediciones**
   a los tests durante todo el programa (verificable con el bucle de §12: un
   solo commit por archivo de test).
5. Los 8 gates Python + sus self-tests verdes; `check_jni_parity` = 37.
6. CI verde (debug y release validation) en el commit final.
7. Device smoke completo en arm64, registrado en `progress.md`.
8. `AGENTS.md` §7 actualizado, `CHANGELOG.md` con una entrada, `plan.md` y
   `progress.md` reflejando el estado real (incluidos los "no verificado").
