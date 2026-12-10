# progress.md — 1.0.10: documentación al día y backlog técnico

> **Estado: `1.0.10` EN CURSO en `feat/v1.0.10` (creada desde `main` `9a5c5e7`, con `1.0.9` ya mergeado vía PR `#29`). Objetivo: actualizar la documentación y cerrar el backlog técnico opcional.**
> Reglas permanentes del repositorio: `AGENTS.md` (§4 y §7). El plan de `1.0.9` vive en `plan.md` como registro cerrado.
> Este archivo es el **único tracker** de `1.0.10`: todo cambio actualiza §1, §2 y §6 en el mismo commit.

---

## 0. Cómo reanudar (leer primero)

1. Lee `AGENTS.md` y este `progress.md` (§1 y `## 8. Siguiente acción exacta`).
2. Comprueba estado real antes de tocar nada: `git status -sb`, `git branch -a`, `gh run list -b feat/v1.0.10 -L 5`.
3. Reglas no negociables:
   - **IME completamente fuera de alcance:** no modifiques `RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml` ni `bg_dictation_card.xml`.
   - **Stack nativo:** Java 17 + XML + M3 (`?attr/color*`) + vistas `Canvas` (sin Kotlin ni Compose, `minSdk = 26`, 8 locales completas).
   - **Prohibido compilar en local:** nunca `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` o `cargo test` en Termux ARM64 (`AGENTS.md` §3).
   - **CI-first y `prompt.txt` gitignored:** actualiza `progress.md` en el mismo commit que el código; nunca hagas `git add prompt.txt`.

---

## 1. Estado global

| Campo | Valor |
|---|---|
| Fase actual | **Cierre: bump a `1.0.10` (`versionCode 61`) + `CHANGELOG.md` + `RELEASE_NOTES.md` en PR a `main`; pendiente CI verde, release en seco y fusión.** |
| Rama activa | `feat/version-1.0.10` (creada desde `main` `4e3091c`); la antigua `feat/v1.0.10` se fusionó en el PR `#30` y se borró |
| Versión en `app/build.gradle.kts` | `1.0.10` (`versionCode 61`); bump hecho en el commit de cierre |
| Baseline | `main` `4e3091c` (merge del PR `#31`; rediseño Wispr completo: Reference `#32`, Home `#34`, Dictionary + Style `#33`, Burbuja `#31`) |
| Estado de CI (GitHub Actions) | **PR de cierre pendiente de crear** (la CI de `main` `4e3091c` está verde: run `48341876220`, ambos jobs `success`, APK debug enviado a Telegram). |
| Motor ASR | `transcribe-cpp` `0.6.0` (actualizado desde `0.1.3`; misma familia que Handy `v0.10.3`) |
| Motor LLM local | `llama-cpp-2` / `llama-cpp-sys-2` `=0.1.161` (biblioteca propia `libaura_llm.so`, independiente de Handy) |
| Tag `v1.0.9` | **NO creado**: pendiente de publicación cuando el usuario lo pida |
| Dispositivo físico (`A059`) | Conectado en `127.0.0.1:5555` (Android 17) para el backlog de hardware |
| Trabajo actual | **Rama 2 del plan de auditoría en `feat/service-lifecycle-hardening`** (desde `main` `deb103d`): endurecimiento del ciclo de vida de los servicios — `onTimeout` y guarda de instancia destruida en `ModelDownloadService`, generación por sesión y aborto sin overlay en `LiveSubtitleService`, limpieza de callbacks en el servicio de accesibilidad; ver §2.W. Anterior: descarga de modelos dentro de la app en `feat/in-app-model-download` (desde `main` `e591be3`): decisión explícita de Miguel (10 dic 2026) — los modelos conocidos se descargan en la app con notificación de progreso, aunque la app se conecte cuando el usuario lo pide; el reconocimiento sigue 100% en el dispositivo. Catálogo puro nuevo `ModelDownloadCatalog` (URL con revisión fijada + SHA-256 + tamaño de los 9 modelos, de `MODEL_LICENSE.md`) y `ModelDownloadService` (FGS `dataSync` en el único proceso, una descarga a la vez, verificación SHA-256 antes de instalar en `filesDir()/models/` como una importación más, cancelación y estados finales honestos; sin reanudación); los packs y el diálogo de modelos descargan en la app, la fila de la organización sigue en el navegador y la importación manual sigue sin verificar (documentado); ver §2.T y `docs/ui/in-app-model-download.md`. **Ya en `main` la descarga; sobre ella va `feat/model-packs-asr-llm`**: packs de verdad (ASR + LLM compañero) con el diseño aprobado por Miguel (decisión D69): catálogo LLM con pines `LlmDownloadCatalog`, servicio generalizado a dos destinos y cola de pack con activación al completar, política pura `ModelPacks`, UI de packs y renombre del diálogo anterior a «Modelos recomendados», posprocesado descargando desde el catálogo; ver §2.U y `docs/ui/model-packs-asr-llm.md`. |

---

## 2. Checklist maestro `1.0.10`

### A. Documentación
- [x] Crear `feat/v1.0.10` desde `main` `9a5c5e7`
- [x] Reescribir `progress.md` como tracker de `1.0.10`
- [x] Actualizar `AGENTS.md` §7 (rama activa y baseline)
- [x] Revisar referencias obsoletas a `feat/v1.0.9` en la documentación (solo quedan en `plan.md`, registro histórico cerrado)

### B. StrictMode (backlog)
- [x] `MainActivity.maybeDownloadDebugModel`: `getFilesDir()` movido al hilo `model-probe`
- [x] `FloatingOverlayService`: lectura de `floating_bubble_pos` movida al executor `overlay-position` (`loadBubblePosition`/`returnToSavedSpot`) y `prewarmMicrophone` vía `withMicMode`
- [x] `MainActivity.startMicTest` y `setupMicModeControls`: usan `AudioDeviceManager.withMicMode` (caché en memoria)
- [x] Escritura de `AudioManager.setMode` vía Binder: documentar como fuera de alcance (ocurre en `system_server`, no es E/S de la app)

### C. Bordes de hardware en `A059` (backlog)
- [ ] Push-to-talk con Accesibilidad + voz real
- [ ] Snooze + restaurar por notificación
- [ ] Traducción ML Kit / batch en subtítulos
- [ ] Auriculares cableados / BT

### D. Motor ASR (`transcribe-cpp`)
- [x] Bump `Cargo.toml` de `0.1.3` a `0.6.0` y actualizar `Cargo.lock`
- [x] Adaptar `src/engine.rs` al cambio de API: `Model::capabilities()` ahora devuelve `Result<Capabilities>`
- [x] CI `48291507652` verde compilando `transcribe-cpp-sys 0.6.0` con NDK y smoke de carga en `A059`
- [ ] Revisar el catálogo de modelos (Cohere 2.0 / 2.0-nano, Qwen3-ASR 1.7B, Parakeet Unified EN, etc.) una vez validado el motor

### E. Burbuja minimalista (estilo Wispr Flow)
- [x] En reposo la píldora muestra solo la onda animada (sin icono de micro); `PASTE`/`WARNING`/`BUSY` conservan su icono
- [x] Onda idle con respiración suave (`WaveformEnvelope.idleTarget`) redibujada a ~20 fps para no gastar batería
- [x] Durante la grabación se mantienen las acciones: `[X]` izquierda, onda centro, `[✓]` derecha
- [x] Test puro nuevo (`theIdleWaveBreathesWithoutExceedingItsCeiling`), JUnit local 9/9

### F. Primer arranque y catálogo de modelos
- [x] Diálogo de bienvenida con dos recomendados (Parakeet V3 Q4_K_M 485 MB y Nemotron 3.5 Q4_K_M 496 MB) explicando streaming en vivo vs sin tiempo real
- [x] Descarga parametrizada por modelo elegido (nombre, URL pinneada, SHA-256, tamaño) en vez de Nemotron fijo
- [x] Avisos legales para ambos modelos (OpenMDW-1.1 + CC-BY-4.0), `licenses/CC-BY-4.0.txt` y gates `check_license_docs.py`/`verify_artifact_notices.py` actualizados
- [x] Strings en las 8 locales; enlaces del catálogo y `pack_pro_desc` alineados a Q4
- [x] CI `48302387156` verde
- [x] **BUG (A059):** el diálogo mostraba título, mensaje y "Cancelar" con **los dos ítems de modelo en blanco** (`uiautomator` no los exponía). Corregido con `dialog_model_choice.xml` (dos tarjetas clicables en vez de `setItems`) y validado en `A059`: ambas opciones se leen y son accesibles

### H. Barra inferior de navegación
- [x] Sustituir las 5 pestañas superiores por una barra inferior M3 con 4 destinos (Inicio / Diccionario / Estilo / Ajustes), un `ScrollView` por destino
- [x] Mover la sección de estilo (contextos + tarjeta + preset cards) de `PostProcessSettingsActivity` al destino Estilo, con aplicación inmediata al tocar una preset
- [x] Agrupar el resto de tarjetas en Ajustes con encabezados de sección en texto plano
- [x] `MainDestinations` + test JUnit nuevo; `SettingsTabs` eliminado; strings `nav_*` en 8 locales; iconos `ic_home`/`ic_style`
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bottom-nav.md`)

### I. Cápsula de dictado en tres piezas
- [x] Sustituir la cápsula única por tres piezas separadas con huecos y sombra: círculo [X] tonal (`colorSurfaceContainer`), píldora central con la onda, círculo [✓] primario (`colorPrimary`), cada pieza con 6 dp de elevación y 8 dp de margen de sombra en la ventana
- [x] Spinner de procesado en su propio círculo a la derecha, en el hueco exacto de la [✓] (`OverlayPillPolicy.rightCircle`); la cápsula mantiene su simetría
- [x] Geometría rehecha con cuidado: la ventana ya no envuelve la fila al milímetro; el anclaje en reposo y las posiciones guardadas usan el ancho de ventana (72 dp en reposo); `OverlayWindowGeometry.threePieceRowWidth` + `windowWidthForRow`
- [x] Burbuja en reposo sin tocar (56×48, solo onda); tarjeta expandida y modos expandido/compacto sin tocar; 6 tests JUnit nuevos
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-three-piece.md` §6)

### J. Burbuja cápsula-primero y marca Aura en reposo
- [x] Al grabar, la superficie es la cápsula de tres piezas: la tarjeta solo aparece si el usuario expande la cápsula o si el texto final necesita revisión (portapapeles sin accesibilidad o entrega fallida); el procesado ya no abre la tarjeta (spinner en el círculo derecho, [X] cancela)
- [x] Defecto nuevo sin migración: el marcador `floating_bubble_mode` solo lo escribe el botón de modo, así que un `expanded` guardado es siempre elección explícita y se respeta; la ausencia (instalaciones que nunca tocaron el botón) pasa a significar cápsula-primero
- [x] En reposo, la burbuja muestra la marca de Aura: `ic_aura_mark.xml`, una «A» estilizada construida con barras de voz verticales (no es la onda ni copia la «W» de Wispr); la onda en vivo queda solo donde es funcional (grabando y procesando)
- [x] El aviso de accesibilidad en reposo pasa a insignia pequeña en la esquina (`floating_resting_badge`); el aviso completo sigue en la tarjeta al tocar la burbuja y en la descripción de accesibilidad; precedencia de glifos en estados activos sin tocar
- [x] Reposo casi cuadrado: 56×56 dp con superficie propia de esquinas redondeadas (`bg_resting_pill`); ventana de reposo 72×72 y `pillWindowHeightPx()` para las reservas de altura de la cápsula activa
- [x] Tests JUnit nuevos/actualizados (`OverlayBubbleModeTest`, `OverlayPillPolicyTest`); `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-capsule-first.md` §6)

### K. Una sola apariencia de reposo
- [x] Causa raíz: el cuadrado de reposo solo llegaba vía `enterRestingState` (temporizador de 2,5 s) o el atajo de posición guardada en un borde; arranque, `leaveRestingState`, fin de sesión, arrastre, retorno al sitio guardado, ancla al caret, retorno del snooze/scope y `reapplyTheme` dejaban la píldora inactiva con la fila de cápsula (`bg_dictation_pill` + onda), idéntica a la burbuja vieja, y `updatePillGlyph` decidía el glifo por el flag `mIsResting`
- [x] Regla pura nueva `OverlayPillPolicy.restingSurface(grabando, resultado en vuelo, tarjeta abierta)`: la inactividad decide la superficie; `updatePillGlyph` deriva superficie, glifo e insignia de ella y repinta al momento si la superficie pintada no coincide (tracker `mSurfaceResting`, reseteado en cada (re)inflado)
- [x] Pintores únicos `paintRestingSurface()` / `paintCapsuleSurface()` (los cuerpos visuales de los antiguos `apply*Appearance`); el fondo de la pieza central solo se fija en dos sitios
- [x] Re-derivación inmediata en todos los retornos: fin de snap, `returnToSavedSpot`, `anchorToCaret`, `leaveSnooze` y `OverlayScopeController.show`; la confirmación de entrega (✓) cae sobre el cuadrado; el estado de pegar pendiente conserva su glifo sobre la superficie y geometría nuevas
- [x] Tests JUnit nuevos en `OverlayPillPolicyTest` (la superficie de reposo es la única superficie inactiva posible); `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-single-appearance.md` §7)

### L. Tocar la burbuja arranca en la cápsula
- [x] Causa raíz (A059, build de la PR #44): el reposo ya era perfecto, pero al tocar la burbuja salía la tarjeta en estado «Listo» sin grabar: el toque solo arrancaba sesión como `RESTING_TAP` (píldora acoplada en reposo al bajar el dedo); la píldora visible pero no acoplada —el caso común tras tocar un campo, porque foco/teclado llaman a `leaveRestingState` y el flag de reposo solo llega con el temporizador de 2,5 s— clasificaba `PILL_TAP` y `onPillTap` hacía `togglePanel()` (abrir la tarjeta); el marcador de Miguel ya era `compact` (el botón ofrecía «Tarjeta expandida», el modo al que cambia)
- [x] Todo toque sobre la píldora inactiva arranca el dictado al momento en la cápsula de tres piezas: `onRestingPillTap` ya no abre la tarjeta en modo expandido y la rama inactiva de `onPillTap` llama a `startRecordingSession()` en vez de `togglePanel()`; la expansión a mitad de sesión (toque sobre la cápsula grabando) y `handlePendingResult` (resultado en vuelo / pegar pendiente) quedan intactos
- [x] `OverlayBubbleMode.opensCardAtSessionStart` pasa a `false` en ambos modos: un `expanded` guardado ya no resucita la tarjeta al arrancar una sesión; el marcador, su parseo y el botón de modo se conservan (la preferencia solo gobierna la etiqueta del botón y su aplicación inmediata a mitad de sesión)
- [x] La tarjeta «Listo» queda coherente sin tocar layouts: `expandPanel`/`resetIdleChrome` conservan el estado, pero la tarjeta solo aparece donde ya estaba justificada (expandir a mitad de sesión, resultado en vuelo, revisión del texto final, reintento de pegado fallido) y su fila de grabación sigue arrancando sesión con la tarjeta abierta
- [x] Push-to-talk, rechazo de campos de contraseña/digitales (vive en la heurística de accesibilidad y la entrega, no tocadas) y flujo sin accesibilidad (cápsula + tarjeta de revisión al portapapeles) sin cambios; tests JUnit de `OverlayBubbleModeTest` actualizados al nuevo contrato; `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-tap-to-capsule.md` §6)

### M. Alcance Wispr: la burbuja solo sobre un campo de texto
- [x] Pedido de Miguel (10 dic 2026, imitando a Wispr Flow): la burbuja solo sale cuando hay un recuadro de texto escribible seleccionado, en stand by; tras el check, si el texto se pega solo, stand by normal; si se copia, stand by + icono de copiar, sin tarjeta
- [x] Causa de que saliera en todas partes: el alcance ya existía (`floating_text_field_scope`, defecto activado, eventos de foco de accesibilidad), pero sin accesibilidad `OverlayScopePolicy.shouldShow` devolvía «mostrar siempre» — y el móvil de Miguel no tiene la accesibilidad activada
- [x] Regla pura rehecha con señales explícitas: sesión activa y transcripción en espera siempre ganan; con accesibilidad, foco conocido (campo o teclado); sin accesibilidad y señal de teclado (insets del propio overlay, API 30+), la burbuja sigue al teclado (`handleImeVisibility` re-deriva el alcance al abrir/cerrar solo en esa rama, con el `HIDE_DELAY_MS` de siempre al cerrar); sin ninguna señal (API 26–29 sin accesibilidad), fallback honesto de mostrar siempre, documentado
- [x] Matices documentados: una sesión en curso nunca se oculta ni se interrumpe por un cambio de foco; el pegado pendiente mantiene la burbuja alcanzable (al enfocar un campo aparece con su insignia y tocarla pega); «Mostrar la burbuja» de Inicio y `ACTION_START` arrancan el servicio y cierran el snooze pero no anulan el alcance (sin campo no se materializa; `ACTION_SHOW` de la notificación sí fuerza y el siguiente evento de foco/teclado reaplica la regla); el snooze sigue ganando al alcance y salir de él reaplica la regla; campos de contraseña/digitales rechazados como siempre; el ajuste del alcance conserva su semántica y su defecto
- [x] Flujo tras el check: `OverlayBubbleMode.opensCardOnFinalText` solo abre la tarjeta en `FAILED` (error que necesita explicación e Insert); `COPIED` toma la vía `PILL_PASTE` ya existente — sin tarjeta, temporizador y alcance reaplicados, anuncio TalkBack de pegado — y si la tarjeta ya estaba abierta, su camino no cambia
- [x] Indicador de copiar: la marca ya no se sustituye en reposo (`restingGlyph()` es siempre la marca); nueva insignia `floating_paste_badge` (disco primario de 18 dp con `ic_content_paste` en `colorOnPrimary`, esquina superior izquierda —«a la izquierda un icono de copiar»—) gobernada por `showsRestingPasteBadge`, conviviendo con el punto de error en la esquina opuesta (en el flujo sin accesibilidad se dan las dos a la vez); TalkBack vía la regla pura nueva `restingAnnouncement` (pegado > sin accesibilidad > genérico), sin strings nuevas
- [x] Tests JUnit actualizados/nuevos (`OverlayScopePolicyTest` reescrito con las señales explícitas, `OverlayPillPolicyTest`, `OverlayBubbleModeTest`); `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-wispr-flow.md` §6)

### N. Packs recomendados por superficie y etiquetas en la lista de modelos
- [x] Pedido de Miguel (10 dic 2026, grabación en `A059`): la pantalla «Modelos de voz» es mejorable; quiere los packs recomendados adaptados a lo ya establecido (recomendado para la burbuja y recomendado para el IME), el estándar puesto por defecto y poder cambiar después desde la misma pantalla con la misma claridad que en el primer arranque
- [x] Antes: los packs eran filas estáticas de diálogo (`{titleRes, descRes, actionUrl}`) — dos atajos de navegador con las URLs de Canary y Whisper Turbo duplicadas a mano desde `MODEL_LINKS` y un tercero («Pro Integrado (Recomendado)») que ni siquiera era un modelo: abría los ajustes de posprocesado; sin notas ni etiquetas, y ninguno de los dos picks por superficie aparecía
- [x] Regla pura nueva `ModelSurfaceRecommendation` (+ test JUnit): burbuja = Parakeet V3, teclado/IME = Nemotron (los roles que ya dicen las etiquetas del selector del primer arranque); `keyForFileName` conservador (solo esos dos modelos, por tokens del nombre de archivo, insensible a mayúsculas y a la cuantización: el Q5_K_M importado de Miguel resuelve a Nemotron); `badgesFor` compone superficie + recomendado del dispositivo (`ModelRecommendation` sin tocar)
- [x] Diálogo de packs reorientado: entradas claveadas por modelo y resueltas contra `MODEL_LINKS` (nombre, tamaño y URL de una sola fuente; URLs y pines intactos), orden burbuja → teclado → Canary → Whisper Turbo → posprocesado; las entradas de modelo muestran la línea de nota de la PR #39 (el estándar del móvil queda marcado «Recomendado»); el atajo de posprocesado se retitula con honestidad en las 8 locales y va el último; títulos emoji de pack eliminados
- [x] Lista de «Modelo activo» con línea de etiquetas (`txt_model_badge` en `item_model.xml`, estilo de la insignia del primer arranque): la fila integrada y los `.gguf` reconocidos muestran «Mejor para…» (+ «· Recomendado» si es el pick del móvil); los importados no reconocidos quedan sin etiqueta y sin nota (la razón de la PR #39 se mantiene: sin verificación de hash no se inventa identidad)
- [x] Strings nuevas en las 8 locales (`pack_bubble_desc`, `pack_keyboard_desc`, `model_badge_bubble`, `model_badge_keyboard`); `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/model-packs-per-surface.md` §7)

### O. Pantalla de Estilo estilo Wispr
- [x] Diagnóstico (grabación de Miguel en `A059`, 10 dic 2026): dos mecanismos para la misma elección — el desplegable «Cambiar estilo» de la tarjeta de contexto (escribía la regla del contexto) y las tarjetas de preajustes de abajo (ponían el perfil global y marcaban ese, no el resuelto del contexto) —, con la tarjeta repitiendo además nombre, descripción y ejemplo del estilo resuelto
- [x] Una sola superficie de elección por contexto: las tarjetas de estilo (nombre + descripción + el mismo ejemplo en ese tono, prompts propios incluidos); la seleccionada es la que el contexto resuelve (`StyleContexts.resolveProfileId`, sin tocar) y se marca con trazo primario de 2 dp y check primario en vez del radio discreto
- [x] Tocar una tarjeta escribe la regla del contexto visto al momento (`StyleContexts.putRule`, la escritura directa del antiguo desplegable) con su toast «Estilo guardado para…»; tocar la tarjeta ya vigente para ese contexto no hace nada; un contexto que solo resuelve por el fallback global gana así su regla propia
- [x] Desplegable eliminado (vista, listener, `rebuildStyleDropdown` y la string `pp_style_change` retirada de las 8 locales); la tarjeta de contexto queda como cabecera breve: a qué aplica el contexto, qué contexto está activo y el botón «Usar este estilo», sin duplicar controles ni contenido
- [x] Contratos intactos: resolución por app → contexto activo → global sin tocar (`SettingsManager.resolvePromptId`, marcadores `pp_style_contexts`/`pp_active_style_context`), navegar por contextos no activa ninguno, aplicación inmediata sin botón de guardar, lo personalizado sigue elegible; cambio deliberado documentado: la tarjeta ya no pone el perfil global, que se sigue eligiendo en el editor de prompts de Posprocesado
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/style-screen-wispr.md` §6)

### P. Ganancia de la onda de la cápsula
- [x] Pedido de Miguel (10 dic 2026, probando la build en `A059` y dictando con la propia Aura): el gráfico de ondas de la burbuja se ve muy sutil, «un pelín más exagerado», con más ganancia; su captura muestra una fila de puntos casi planos mientras habla
- [x] Diagnóstico: el nivel llega bien — el motor envía `clamp(rms * 6, 0, 1)` cada ≥50 ms vía `onAudioLevel` y tiene dinámica real —, pero `WaveformEnvelope.target` lo mapeaba lineal a la altura: la voz normal (0,15–0,45) ocupaba ~6–12 dp de los 22 dp de la píldora (56×24 dp) y las barras laterales (peso 0,45) quedaban en ~5 dp, casi cuadradas = puntos
- [x] Nueva etapa pura `WaveformEnvelope.shape(level)`: ganancia de visualización ×1,75 + saturación suave `1 − exp(−2,2 × nivel × 1,75)` — monótona, 0 exacto en silencio, siempre < 1: voz normal al 44–82 % de la altura, picos a ~0,98 sin pinzar ni clipping constante; seguidor (ataque 45/s, caída 12/s), pesos y modulación orgánica sin tocar
- [x] Geometría de apoyo en `WaveformView`: `GAP_RATIO` 0,85 → 0,65 (barras de ~3,5 a ~3,8 dp en la píldora, huecos de ~2,5 dp) para que se lea como onda y no como puntos; 9 barras, tamaño de píldora y fracción de altura (0,92) intactos
- [x] Alcance verificado: `WaveformView` solo existe en el overlay (burbuja + cabecera de la tarjeta); el IME/popup/test de micro usan `MicLevelView`, otra vista — sin parámetro nuevo ni cambios en superficies congeladas; motor, JNI y `FloatingOverlayService` (reenvía el nivel verbatim) sin tocar; el reposo (`idleTarget`, 0,16) no pasa por `shape` y sigue sutil a propósito
- [x] Tests JUnit: 5 casos nuevos del contrato de `shape` (cero en silencio, expansión de voz baja, monotonía sin pinzar, compresión del extremo alto, target de voz > mapa lineal) y `theTargetNeverExceedsTheInputLevel` sustituido por `theTargetStaysWithinTheUnitRange` (el contrato lineal queda roto a propósito por la ganancia)
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/waveform-gain.md` §6)

### Q. Glifos de la cápsula centrados en sus círculos
- [x] Reporte de Miguel (10 dic 2026, `A059`, cápsula sobre un chat): «la X y el check no quedan bien centrados en sus circulitos»; medido sobre su captura: discos de 65 px (= 32 dp, escala ≈2,03 px/dp) centrados en sus botones (hueco disco→píldora de 35 px ≈ 16 dp = inset 8 + hueco 8 a ambos lados), tinta de la [X] de 22×23 px y de la [✓] de 24×18 px (los tamaños que predicen sus cajas de 20 y 18 dp) pero con el centro desplazado (+15,5, +16) px y (+16, +16) px ≈ (+8, +8) dp: el contenido quedaba centrado en (32, 32) dp del objetivo de 48 dp en vez de en (24, 24) dp
- [x] Causa localizada: los glifos eran `ImageView` de 48×48 dp dimensionadas por `padding` (14 dp la X, 15 dp la ✓) y sin `layout_gravity` — la única construcción «glifo en un círculo» del repo hecha así; los vectores están centrados en su viewBox (la X exacta en (12, 12); la ✓ con su centro de caja en (12,21, 12,30), residual de +0,17/+0,25 dp a caja de 20 dp, subpíxel) y el servicio solo les aplica tinta en tiempo de ejecución, sin moverlos
- [x] Arreglo solo en `overlay_floating_dictation.xml`: [X] y [✓] pasan a `ImageView` de 20×20 dp con `layout_gravity="center"` y sin padding (caja unificada: antes 20 frente a 18 dp), y el glifo de la insignia de pegar a 10×10 dp centrado por gravedad (misma construcción, mismo tamaño); es el patrón ya probado del objetivo de descarte (26 dp centrado) y del micrófono de la fila de grabación (22 dp centrado)
- [x] Spinner de procesado revisado con el mismo criterio: ya era vista de tamaño exacto (24 dp) centrada por gravedad y sin padding, su centro ya coincide con el del disco; sin cambios
- [x] Sin tocar: tamaños de círculo (48 dp de objetivo, discos de 32 dp), huecos de 8 dp, elevación de 6 dp ni la geometría de ventana de la PR #42; ningún drawable editado (`ic_close` se comparte con otras 6 superficies); iconos de la tarjeta expandida fuera de alcance (botones sin círculo, sin reporte); sin strings nuevas ni cambios de comportamiento
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/capsule-icon-centering.md` §6)

### R. La burbuja siempre por encima del teclado
- [x] Reporte de Miguel (10 dic 2026, `A059`, apps de chat con el teclado abierto): «muchas veces la burbuja se oculta debajo del teclado y debería estar siempre por arriba»; al ocultarse el teclado, que la burbuja se quede donde está le gusta
- [x] Causa: la evitación del IME era solo reactiva (`handleImeVisibility` al cambiar la altura, API 30+) y los caminos de colocación no consultaban el teclado: posición guardada al arrancar pintada tal cual (`applySavedBubblePosition`, con carrera frente al callback de insets — de ahí el «muchas veces»), vuelta al sitio guardado sin clamp, arrastre sin ningún clamp (`updateDrag` escribía `initialY + dy` crudo) y snap con un `clampY` que ignoraba el IME, ancla al cursor solo con el inset de navegación, y `clampPillToScreen` solo X al arrancar la sesión; además, una restauración `mPreImeY` podía quedar rancia si el teclado se cerraba tras la tarjeta abierta
- [x] Regla (geometría pura nueva en `OverlayWindowGeometry`): `clampYAboveKeyboard` — el borde inferior de la burbuja queda ≥ margen habitual (16 dp) sobre el borde superior del teclado; sin teclado es exactamente `clampY`, y un teclado altísimo deja la burbuja en el suelo de la barra de estado — y `effectiveBottomInset` (navegación o teclado+margen, el mayor) para la política de ancla
- [x] Aplicada en todos los caminos: arrastre en vivo con `mLastImeHeight` (sin consultas por evento de movimiento; el objetivo de ocultar lee el dedo crudo, así que el snooze por arrastre sigue funcionando), snap y settle de rotación, posición guardada y vuelta al sitio como desplazamiento (`displacedYForKeyboard`: se pinta sobre el teclado y la restauración de siempre la devuelve al cerrar, sin reescribir el marcador `floating_bubble_pos`), ancla con inset efectivo, y arranque de sesión en `clampPillToScreen`; `knownImeHeight()` (máx. entre lo reportado y las métricas vivas) cura la desincronización de la pérdida de foco; endurecimiento: cerrar el teclado tras la tarjeta descarta el `mPreImeY` pendiente
- [x] Límites honestos: API 26–29 sin accesibilidad no hay señal de teclado (los insets del overlay son API 30+) y se mantiene el comportamiento actual; con accesibilidad, la altura estimada del camino de foco alimenta el mismo `mLastImeHeight`; el alcance por campo de la PR #46 no cambia (esto es posicionamiento, no visibilidad); la tarjeta ya tenía su regla (`keepPanelAboveBottom`)
- [x] Tests JUnit nuevos en `OverlayWindowGeometryTest` (equivalencia sin teclado, levantamiento con el margen exacto, burbuja no cubierta intacta, suelo de barra de estado, pantalla corta, inset efectivo); `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/bubble-above-keyboard.md` §7)

### S. Coherencia del modelo «de serie» frente al primer arranque
- [x] Pedido de Miguel (10 dic 2026, captura en `A059`): si el primer arranque hace elegir entre Parakeet y Nemotron, no tiene sentido que Modelos de voz presente uno «como que ya tienes uno de serie» («Incluido en la app · Recomendado» sobre su Parakeet seleccionado, sin ningún fichero Nemotron en su lista)
- [x] Realidad verificada en código: ningún modelo va incluido (sin GGUF en el APK desde 1.0.7, `ModelAvailability.hasBundledModel` siempre `false`); el selector del primer arranque ya lo dice («No model is included»), descarga el elegido (SHA-256 verificado) a `filesDir()/models/` y escribe `active_model` con su nombre — la elección del usuario manda y es una fila de fichero normal
- [x] La fila «de serie» era un resto pre-1.0.7: fila sintética siempre presente, marcada con `active_model` vacío, y detrás no hay modelo: el motor cae a `assets::extract_builtin_model`, sin assets que extraer, y devuelve error; el encabezado `models_desc` («El modelo integrado funciona al instante», en Modelos y en la tarjeta de Inicio) repetía la misma afirmación falsa
- [x] Fila fantasma eliminada de `ModelsActivity.refreshList`: solo filas de ficheros reales, con las insignias por superficie/dispositivo de la PR #47 (el Nemotron descargado las lleva vía `keyForFileName`); marcador vacío = ninguna fila marcada; `selectModel(null)` se conserva para el borrado del fichero activo
- [x] `models_desc` reescrita con la verdad en las 8 locales («Ningún modelo viene incluido en la app: el activo es un archivo en este teléfono — el que elegiste en el primer arranque, o cualquier modelo GGUF de transcribe.cpp que hayas descargado…»); strings `models_builtin` y `models_builtin_sub` retiradas de las 8 locales
- [x] Sin tocar: selector del primer arranque, lógica de activación y marcadores, `ModelAvailability`, motor/JNI/IME, URLs/pines; el fallback de assets en Rust queda como está (muerto en este build; retirarlo sería cambio de motor)
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/model-default-coherence.md` §5)

### T. Descarga de modelos dentro de la app
- [x] Pedido de Miguel (10 dic 2026, probando la build en `A059`): «la parte de la descarga del modelo debería ser más visual, que te salga la notificación, que esté todo bien integrado»; ante la disyuntiva (la app se presenta como sin conexión para el reconocimiento), eligió explícitamente la descarga dentro de la app con su notificación (decisión D68)
- [x] Antes: solo el primer arranque descargaba en la app (hilo de `MainActivity`, 2 modelos, con notificación y verificación SHA-256); el resto salía al navegador (`ACTION_VIEW` en el diálogo de modelos y en los packs) y la importación manual copiaba **sin verificar hash**; la pantalla afirmaba «la app permanece totalmente sin conexión; las descargas se hacen en tu navegador» en las 8 locales
- [x] Catálogo puro nuevo `ModelDownloadCatalog` (+ test JUnit): los 9 modelos con URL de revisión fijada, nombre de archivo, tamaño exacto y SHA-256 fijado (valores verificados contra la API de HF y registrados en `MODEL_LICENSE.md`; los dos del primer arranque coinciden con los pines de `MainActivity` y un test lo fija); `ModelsActivity.ModelLink` pierde su campo `url` — una sola fuente para lo que se descarga y su hash
- [x] `ModelDownloadService`: FGS `dataSync` (+ permiso `FOREGROUND_SERVICE_DATA_SYNC`) en el único proceso; una descarga a la vez (la segunda se rechaza con aviso y un modelo ya presente no se redescarga); espacio libre contra el tamaño del propio modelo; descarga a `.part` reutilizando `ModelImportHelper.copyToTemp`, verificación `FileSha256` contra el pin y renombrado a `filesDir()/models/` (el mismo destino y registro que la importación manual, con sus etiquetas de la PR #47); hash erróneo = archivo descartado y aviso honesto; cancelación desde la notificación, desde la pantalla y al destruir el servicio; sin reanudación (de cero, y se dice)
- [x] Notificación de progreso (porcentaje + modelo, acción Cancelar) y estados finales (completada / error / cancelada; el fallo de checksum con texto propio) también como notificaciones; progreso en la pantalla de Modelos de voz (área propia con Cancelar) observando el estado del servicio — salir de la pantalla no mata la descarga; permiso `POST_NOTIFICATIONS` pedido como en el primer arranque y su denegación no detiene la descarga
- [x] Puntos de entrada: packs y diálogo «Dónde conseguir modelos» descargan en la app para los 9 del catálogo; la fila de la página de la organización sigue abriendo el navegador (para lo demás) y la importación manual se queda como estaba; el primer arranque no se toca (ya descargaba en la app)
- [x] Textos honestos en las 8 locales: `models_desc` ya no afirma que las descargas se hacen en el navegador (el reconocimiento es 100% local; la app solo se conecta para descargar un modelo cuando se le pide), `models_links_title` pierde «(abrir en el navegador)», 13 strings `model_download_*` nuevas; `MODEL_LICENSE.md` y `THIRD_PARTY_NOTICES.md` (raíz + copias empaquetadas idénticas) corrigen el «la app nunca descarga» y dicen que la importación manual no se verifica
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI
- [ ] Comprobación visual en `A059` (ver `docs/ui/in-app-model-download.md` §7)

### U. Packs de verdad: ASR + LLM compañero
- [x] Idea original de Miguel (10 dic 2026) y diseño aprobado con las recomendaciones aceptadas (decisión D69): un pack = modelo de voz + LLM pequeño compañero para el posprocesado local; compañero por defecto Qwen3-1.7B; el Pack Ligero SÍ lleva LLM (Qwen3-0.6B); S1-mini fuera (ni en packs ni suelto); EuroLLM/Salamandra/Llama fuera de esta oleada. Rama `feat/model-packs-asr-llm`, construida apilada sobre la rama de descargas y rebasada sobre `main` tras fusionarse aquella
- [x] Catálogo LLM puro `LlmDownloadCatalog` (+ test JUnit): Qwen3-0.6B (`unsloth/Qwen3-0.6B-GGUF`), Qwen3-1.7B (`unsloth/Qwen3-1.7B-GGUF`), Qwen3-4B (`Qwen/Qwen3-4B-GGUF`) y SmolLM3-3B (`ggml-org/SmolLM3-3B-GGUF`), todos Q4_K_M y Apache-2.0, con URL a revisión fijada, tamaño exacto y SHA-256 verificados contra la API de HF el 2026-12-10 y registrados en `MODEL_LICENSE.md` + `THIRD_PARTY_NOTICES.md` (raíz y copias empaquetadas byte a byte). Sustituye a `LocalModelSettings.RECOMMENDED_LOCAL_MODELS`: los enlaces al navegador desaparecen
- [x] `ModelDownloadService` generalizado con `Kind {ASR, LLM}`: dos destinos (`filesDir()/models/` y `filesDir()/llm_models/`), misma verificación SHA-256, misma notificación y misma regla de no re-descargar lo presente con el tamaño exacto; un pack es una cola de hasta dos trabajos (ASR→LLM) y solo al completar activa las dos piezas (`active_model` + `pp_local_model` + proveedor local); fallo o cancelación no activan nada; la descarga suelta de ASR conserva su comportamiento
- [x] Política pura `ModelPacks` (+ test JUnit): Ligero = Canary 180M Flash + Qwen3-0.6B (615.153.024 B, BASELINE); Estándar (recomendado) = Nemotron 3.5 + Qwen3-1.7B (1.603.240.992 B, MID) con degradación honesta del compañero a 0.6B en BASELINE, dicha antes de instalar; Calidad = Parakeet V3 + SmolLM3-3B (2.400.730.816 B, HIGH) con el aviso de que el compañero no cubre alemán en su tarjeta. Estado por pieza instalada/falta/presente-no-verificada (criterio conservador: nombre sin tamaño exacto cuenta como falta); encaje de la pareja apoyado en `DeviceMemoryPolicy` sin cambiar su contrato para el LLM suelto; «Recomendado para tu móvil» por tier (BASELINE→Ligero, MID/HIGH→Estándar)
- [x] UI: el botón/diálogo «Packs recomendados» muestra los packs de verdad (tarjeta por pack con las dos piezas nombradas, tamaño total, tier y estado —«Instalado», «Solo falta el modelo de limpieza · …», «Instalar pack», «Para móviles con …»— y un toque que descarga en secuencia lo que falte; tocar un pack instalado lo activa sin descargar); el diálogo de la PR #47 se renombra a «Modelos recomendados» en las 8 locales (botón nuevo `btn_recommended_models`) sin tocar su contenido ni sus etiquetas; ninguna tarjeta promete lo que el tier no puede ejecutar
- [x] Posprocesado conectado al catálogo: la sección de modelo local de `PostProcessSettingsActivity` descarga los compañeros en la app desde `LlmDownloadCatalog` (progreso en el resumen + notificación compartida; un compañero ya instalado en forma verificada se selecciona al tocarlo); la importación manual queda intacta como vía avanzada; el posprocesado local sigue opcional y BYOK intacto
- [x] Textos en las 8 locales: renombre a «Modelos recomendados», 21 strings nuevas (`modelpack_*`, `pack_installed`, `pack_install_failed`, `pack_activated`, `models_recommended_models`, `pp_local_model_desc_smollm3_3b`) y descripción del canal de notificaciones generalizada a descargas de modelos
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI (la subida la hace el agente principal tras rebasar sobre `main`)
- [ ] Comprobación en `A059` (ver `docs/ui/model-packs-asr-llm.md` §7)

### V. Endurecimiento del motor Rust (rama 1 de la auditoría)
- [x] Auditoría completa del 10 dic 2026 (informe en `~/workspace/aura-audit-2026-12-10.md`): hallazgo alto nº1 y medios del área Rust; Miguel aprobó el plan de 13 ramas y esta es la primera
- [x] Carrera en `finalize` de `src/recog_service.rs`: la decisión streaming/batch y la toma del buffer de audio se hacen ahora bajo `stream_lock` (el mismo lock con el que el pump activa el streaming en `run_streaming_pump`), y la vía batch encola `StreamCmd::Cancel` antes de transcribir — el pump ya no puede activar el streaming tras la decisión ni retener el mutex del motor esperando un comando que la vía batch nunca enviaría (ese hueco podía colgar toda la ASR hasta reiniciar el proceso); decisión extraída a la regla pura `finalize_path`/`FinalizePath` con 2 tests de regresión nuevos
- [x] Test inestable de `crates/aura-llm` cerrado en su causa raíz: `CANCEL_FLAG` global + aserciones absolutas con los tests del módulo en paralelo; los 4 tests del módulo de `engine.rs` se serializan con un `TEST_LOCK` compartido, sin debilitar ninguna aserción ni marcar `#[ignore]`
- [x] `engine::reset()` ya no coexiste con un segundo motor: tras retirar la instancia global espera al mutex del motor (el trabajo en vuelo termina con su sesión) antes de soltarla, y el contrato queda documentado en `src/models.rs` (la recarga nunca corre dos modelos cargados a la vez)
- [x] `src/engine.rs`: `hint.take().unwrap()` de `retry_primary_language` sustituido por `if let Some(lang)` — era el único `unwrap` no-test de `src/` en ruta caliente cruzando JNI
- [x] `JvmGlobalRef::drop` (`src/jni_util.rs`): la referencia global solo se suelta si `attach_current_thread()` devolvió `Ok`; si el attach falla se olvida la referencia (fuga deliberada de una referencia en un camino ya patológico, preferible a tocar JNI desde un hilo no adjuntado)
- [x] Sin tocar: firmas JNI (paridad 37/37 verificada), superficies Java, archivos congelados del IME, pines de dependencias ni constantes de subtítulos
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI (la subida la hace el agente principal)
- [ ] Comprobación en `A059` (dictado por el servicio de reconocimiento del sistema y cambio de modelo con una transcripción en curso)

### W. Endurecimiento del ciclo de vida de los servicios (auditoría 2026-12-10)
- [x] Rama 2 del plan de la auditoría completa (informe en `~/workspace/aura-audit-2026-12-10.md`): solo capa de servicios Android; IME, JNI y Rust sin tocar; sin strings nuevas
- [x] `ModelDownloadService.onTimeout(int, int)`: al agotarse el presupuesto `dataSync` (6 h/24 h, API 35+) pide la cancelación y hace `stopSelf(startId)` en vez de dejar que el sistema lance `RemoteServiceException`; mismo patrón que los otros dos FGS
- [x] `ModelDownloadService`: bandera `destroyed` fijada en `onDestroy` y comprobada en `finish()` — un worker que sobrevive a su instancia (p. ej. hasheando un GGUF de 2,5 GB, donde la cancelación solo se comprueba tras el hash) ya no publica el estado final, ni notifica, ni hace `stopSelf()` sobre la instancia nueva; el destino de la notificación de contenido recibe el kind y el título del propio trabajo en vez de leer estado mutable compartido (campo `currentKind` eliminado)
- [x] `LiveSubtitleService`: generación por sesión en el bucle de audio (`SubtitleAudioLoop.shouldContinue`/`nextGeneration` puros + test JUnit nuevo): cada parada incrementa la generación y un hilo viejo bloqueado en `read()` sale en su siguiente iteración en vez de inyectar audio de la sesión anterior en la nueva; `setupOverlay()` devuelve `boolean` y la sesión aborta (`stopSubtitleSession()` + `stopSelf()`) si la vista no se adjunta — nada de capturar audio sin overlay visible ni botón de cierre en pantalla
- [x] `FloatingDictationAccessibilityService.onDestroy`: `removeCallbacks(mFocusVerifyRunnable)`, para que ninguna verificación de foco se dispare hasta ~150 ms después de destruido el servicio
- [x] Verificado ya correcto en `deb103d`, sin cambio (el informe de auditoría citaba líneas de otra revisión): `FloatingOverlayService` ya declara `android:exported="false"` en el manifiesto; no existe ninguna acción `START_LIVE_SUBTITLES` en el código; y no existe `restartFromSticky` — la promoción FGS tras la muerte del proceso pasa por `onCreate` → `startNativeForeground()`, que ya envuelve `startMicrophoneForeground()` en `catch (Throwable)` → `failStart` → `stopSelf()`
- [x] `check_*.py` + `test_*.py` locales
- [ ] PR y CI (la subida la hace el agente principal)
- [ ] Comprobación en `A059` pendiente

### G. Cierre
- [ ] Tests puros de la lógica nueva
- [ ] `cargo fmt --all -- --check` + `scripts/check_*.py` + `scripts/test_*.py`
- [x] Bump a `1.0.10` (`versionCode 61`) + `CHANGELOG.md` + `RELEASE_NOTES.md` (rama `feat/version-1.0.10`, desde `main` `4e3091c`)
- [ ] CI verde + release en seco + PR a `main`

---

## 3. Mapa de trabajo

| Área | Archivo(s) | Notas |
|---|---|---|
| StrictMode MainActivity | `app/src/main/java/dev/notune/transcribe/MainActivity.java` | `maybeDownloadDebugModel`, `startMicTest` |
| StrictMode overlay | `app/src/main/java/dev/notune/transcribe/FloatingOverlayService.java` | `savedSpot` / `loadBubblePosition` |
| StrictMode audio | `app/src/main/java/dev/notune/transcribe/AudioDeviceManager.java`, `SettingsManager.java` | Reutilizar la caché `mic_mode` de 1.0.9 |
| Overlay / píldora | `FloatingOverlayService.java`, `OverlayPillPolicy.java`, `OverlaySnoozeController.java` | Snooze y notificación |
| Subtítulos | `LiveSubtitleService.java`, `OnDeviceSubtitleTranslator.java` | Traducción ML Kit / batch |
| Docs | `progress.md`, `AGENTS.md`, `CHANGELOG.md`, `RELEASE_NOTES.md` | Mantener sincronizados |
| Motor ASR | `Cargo.toml`, `Cargo.lock`, `src/engine.rs` | `transcribe-cpp 0.6.0`; API `capabilities() -> Result` adaptada |

---

## 4. Histórico cerrado

- **`v1.0.9` (PR `#29`, merge `9a5c5e7`):** pulido UI/UX estilo Wispr Flow (onda orgánica, cápsula con acciones, tarjeta flotante propia, chrome unificado), StrictMode en `shouldShowHeadsetIcon`/`saveBubblePosition`, tests puros y bump a `1.0.9` (`versionCode 60`). CI verde (`48267880060`, `48275462075`, `48277636331`) y release firmado en seco (`48272735271`).
- **`v1.0.8` (PR `#28`, `5d9e963`):** base del programa; `versionCode 59`, CI verde (`48200398874`).

---

## 5. Registro de decisiones (`D64+`)

| # | Decisión | Estado / Razón |
|---|---|---|
| **D64** | **`1.0.10` = documentación + backlog técnico, sin nuevas features de producto.** | Petición explícita del usuario: centrarse en lo que quedó pendiente. |
| **D65** | **La escritura en disco de `AudioManager.setMode` no se persigue.** | Ocurre en `system_server` (`NtBoostAdjusterImpl`) vía Binder; no es E/S de la app. |
| **D66** | **El bump a `1.0.10` (`versionCode 61`) se hace al cerrar la rama.** | `check_release_notes.py` exige que `RELEASE_NOTES.md` y `app/build.gradle.kts` coincidan. |
| **D67** | **Actualizar `transcribe-cpp` `0.1.3 → 0.6.0` (pedido explícito del usuario).** | Handy `v0.10.3` usa `0.6.0`; el salto permite los GGUF nuevos. Validación solo por CI + smoke en `A059`. |
| **D68** | **Los modelos conocidos se descargan dentro de la app, con notificación de progreso (pedido explícito de Miguel, 10 dic 2026).** | Sustituye el flujo «descargar en el navegador e importar»: la app se conecta solo cuando el usuario pide una descarga; el reconocimiento sigue 100% en el dispositivo. Descarga verificada contra el SHA-256 fijado del catálogo antes de instalar; sin reanudación (una descarga cortada empieza de cero y se dice). |
| **D69** | **Pack = modelo de voz + LLM compañero, con catálogo LLM fijado y degradación honesta por tier (idea de Miguel, diseño aprobado el 10 dic 2026).** | Compañero por defecto Qwen3-1.7B; el Ligero lleva Qwen3-0.6B; en BASELINE el Estándar se ofrece con el compañero degradado a 0.6B y se dice antes de instalar; lo de la PR #47 pasa a llamarse «Modelos recomendados». S1-mini fuera de la oleada (solo inglés, gobernado por línea de control) y EuroLLM/Salamandra/Llama también. |

---

## 6. Registro de verificación

| Fecha | Commit / Run | Comprobación | Resultado |
|---|---|---|---|
| 2026-12-09 | `feat/v1.0.10` creada | `git checkout -b feat/v1.0.10 main` | **OK** (solo `main` y `feat/v1.0.10`). |
| 2026-12-09 | Backlog StrictMode (`bf11141`, run `48287523236`) | `cargo fmt --all -- --check` + `6/6` `check_*.py` + `10/10` `test_*.py` + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`). |
| 2026-12-09 | Motor ASR `transcribe-cpp 0.6.0` (`0bdb303`, run `48291507652`) | `cargo update -p transcribe-cpp --precise 0.6.0` + `cargo fmt --check` + `6/6` `check_*.py` + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`). |
| 2026-12-09 | Smoke motor `0.6.0` (`A059`, APK `74d5549f…34df85`) | Instalación verificada, arranque, carga del Nemotron existente y logcat | **PASS**: `engine: ... streaming: true`, sin crash; dictado real pendiente. |
| 2026-12-09 | Burbuja minimalista (`89e4450`, run `48298004270`) | `WaveformEnvelopeTest` (javac/JUnit local, 9/9) + CI completa | **PASS** local y **VERDE** en CI (ambos jobs `success`). |
| 2026-12-09 | Selector de modelos + licencias (`64d05db`, run `48302387156`) | `6/6` `check_*.py` + `10/10` `test_*.py` + CI completa | **VERDE** en CI; **FALLO en `A059`**: ítems del selector en blanco. |
| 2026-12-09 | Burbuja minimalista (`89e4450`, run `48298004270`) | CI completa | **VERDE** en CI; smoke visual pendiente. |
| 2026-12-09 | Selector en tarjetas (`c5c715d`, run `48310832590`) | CI completa + `uiautomator`/captura en `A059` | **PASS**: Parakeet V3 (485 MB) y Nemotron 3.5 (496 MB) visibles y accesibles; `active_model` restaurado. |
| 2026-12-09 | Bump a `1.0.10` (`versionCode 61`) + `CHANGELOG.md` + `RELEASE_NOTES.md` (211 palabras) en `feat/version-1.0.10` desde `main` `4e3091c` | `check_release_notes.py` PASS; `check_*.py` + `test_*.py` locales | **PASS** local; PR a `main` y CI pendientes. |
| 2026-12-09 | Picker con notas por idioma + recomendación según el móvil (`feat/model-picker-grades`, desde `main` `e5fe7b7`) | `ModelLanguageGrades` (notas A–F verificadas contra las model cards) + `ModelRecommendation` (tier RAM + núcleos de rendimiento) + 2 tests JUnit nuevos; `check_*.py` + `test_*.py` locales | **PASS** local; PR y CI pendientes; umbrales de recomendación por validar en `A059` y gama baja. |
| 2026-12-09 | Pulido M3 de la pantalla principal (`feat/m3-home-polish`, desde `main` `f750065`) | Tap en una pestaña desplaza suavemente a su primera tarjeta (antes `showSettingsTab` forzaba `scrollTo(0,0)` y las 3 tarjetas de inicio volvían siempre arriba); sin scroll en el arranque ni en rotación; número de estadísticas a `HeadlineMedium`; edge-to-edge ya cableado y verificado | **PASS** local (`check_*.py` + `test_*.py`); comprobación visual en `A059` pendiente (scroll, pestañas fijas, rotación, barra de gestos). |
| 2026-12-09 | Barra inferior de navegación (`feat/bottom-nav`, desde `main` `8835f86`) | Las 5 pestañas superiores (`TabLayout`) se sustituyen por una barra inferior M3 con 4 destinos (Inicio / Diccionario / Estilo / Ajustes), un `ScrollView` por destino que conserva su scroll; la sección de estilo (contextos + tarjeta + preset cards) se mueve de `PostProcessSettingsActivity` al destino Estilo, con aplicación inmediata de la preset tocada; Ajustes agrupa el resto de tarjetas con encabezados de sección en texto plano; 4 strings nuevas en 8 locales, iconos `ic_home`/`ic_style`; `SettingsTabs` eliminado, `MainDestinations` + test nuevo | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bottom-nav.md`). |
| 2026-12-09 | Cápsula de dictado en tres piezas (`feat/bubble-three-piece`, desde `main` `ea5a13c`) | La cápsula única pasa a tres piezas separadas con huecos y sombra: [X] tonal, píldora central con la onda, [✓] primaria, cada pieza con 6 dp de elevación y 8 dp de margen de sombra en la ventana; el spinner de procesado ocupa el círculo derecho en el hueco de la [✓]; la geometría de la ventana (anclaje en reposo, posiciones guardadas) usa el ancho de ventana; burbuja en reposo, tarjeta expandida y modos sin tocar; `OverlayPillPolicy.rightCircle` + geometría pura nueva, 6 tests JUnit nuevos | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-three-piece.md` §6). |
| 2026-12-09 | Burbuja cápsula-primero y marca Aura en reposo (`feat/bubble-capsule-first`, desde `main` `e2286f5`) | Al grabar manda la cápsula de tres piezas: el defecto pasa a compacto sin migración (el marcador solo lo escribe el botón de modo; un `expanded` guardado es elección explícita y se respeta), el procesado ya no abre la tarjeta y esta solo aparece al expandir o si el texto final necesita revisión (`opensCardOnFinalText`); en reposo, cuadrado 56×56 con la marca Aura (`ic_aura_mark`, una «A» de barras de voz), aviso de accesibilidad como insignia en la esquina y onda solo en estados activos; tests JUnit nuevos/actualizados en `OverlayBubbleModeTest` y `OverlayPillPolicyTest` | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-capsule-first.md` §6). |
| 2026-12-09 | Una sola apariencia de reposo (`feat/bubble-single-appearance`, desde `main` `07e2aef`) | Bug en `A059`: la burbuja alternaba entre la píldora vieja (56×48 con onda) y el cuadrado nuevo con la marca, porque el reposo solo llegaba con el temporizador de inactividad (2,5 s) y los demás caminos (arranque, `leaveRestingState`, fin de sesión, arrastre, ancla, snooze/scope, tema) pintaban la fila de cápsula en inactivo; unificación: `OverlayPillPolicy.restingSurface` decide por inactividad, `updatePillGlyph` es la única fuente de verdad (superficie+glifo+insignia) con pintores únicos `paintRestingSurface`/`paintCapsuleSurface` y re-derivación inmediata en todos los retornos; 3 tests JUnit nuevos en `OverlayPillPolicyTest` | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-single-appearance.md` §7). |
| 2026-12-10 | Tocar la burbuja arranca en la cápsula (`feat/bubble-tap-to-capsule`, desde `main` `4c5df72`) | Bug en `A059` (build PR #44): el reposo es correcto pero al tocar la burbuja salía la tarjeta «Listo» sin grabar — el toque solo arrancaba como `RESTING_TAP` (acoplada) y el resto era `PILL_TAP` → `togglePanel()`; arreglo: todo toque inactivo arranca en la cápsula de tres piezas (`onRestingPillTap` sin apertura por modo, rama inactiva de `onPillTap` a `startRecordingSession()`), `opensCardAtSessionStart` a `false` en ambos modos para que un `expanded` guardado no resucite la tarjeta al arrancar; expansión a mitad de sesión, push-to-talk, rechazo de campos y revisión del texto final intactos; `OverlayBubbleModeTest` actualizado | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-tap-to-capsule.md` §6). |
| 2026-12-10 | Alcance Wispr de la burbuja (`feat/bubble-wispr-flow`, desde `main` `f8d768f`) | Pedido de Miguel imitando a Wispr Flow: la burbuja solo sobre un campo escribible enfocado y, tras el check, texto copiado = stand by + icono de copiar sin tarjeta; el alcance existía pero sin accesibilidad mostraba siempre (el caso de Miguel): `OverlayScopePolicy.shouldShow` rehecho con señales explícitas (sin accesibilidad, el teclado visible vía insets del overlay en API 30+ es la señal; API 26–29 sin señal conserva el fallback), `handleImeVisibility` re-deriva el alcance solo en la rama sin accesibilidad, sesión y pegado pendiente siempre alcanzables; `opensCardOnFinalText` solo abre tarjeta en `FAILED` y `COPIED` va por `PILL_PASTE`; la marca ya no se sustituye en reposo: insignia de pegar nueva (`floating_paste_badge`, esquina superior izquierda) + `restingAnnouncement` para TalkBack, sin strings nuevas; tests JUnit de alcance/píldora/modo actualizados | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-wispr-flow.md` §6). |
| 2026-12-10 | Packs por superficie y etiquetas en la lista (`feat/model-packs-per-surface`, desde `main` `7e6ddc1`) | Pedido de Miguel (grabación `A059`): packs adaptados a burbuja/IME con el estándar por defecto y cambio posterior claro; antes los packs eran filas estáticas con 2 URLs duplicadas a mano y un atajo de posprocesado disfrazado de pack «Recomendado»; ahora: regla pura `ModelSurfaceRecommendation` + test JUnit nuevo (burbuja = Parakeet V3, teclado = Nemotron; `keyForFileName` conservador que resuelve el Q5_K_M de Miguel; `badgesFor` = superficie + pick del dispositivo), diálogo de packs resuelto contra `MODEL_LINKS` en orden por superficie con línea de nota, atajo de posprocesado retitulado en 8 locales, y línea de etiquetas en las filas de «Modelo activo» (`txt_model_badge`); sin tocar URLs/pines, `ModelRecommendation`, el selector del primer arranque, IME ni motor | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/model-packs-per-surface.md` §7). |
| 2026-12-10 | Pantalla de Estilo estilo Wispr (`feat/style-screen-wispr`, desde `main` `7e6ddc1`) | Pedido de Miguel (la «parte mejorable» de su grabación incluía Estilo): fuera la duplicidad — el desplegable «Cambiar estilo» (regla del contexto) y las preset cards (perfil global) listaban lo mismo con alcances distintos y la tarjeta repetía nombre/descripción/ejemplo —; ahora una sola superficie por contexto: las tarjetas con el ejemplo en cada tono, la resuelta con trazo primario 2 dp + check (`ic_check_circle` tintado), y tocar escribe la regla del contexto visto (`putRule`, mismos toasts); tarjeta de contexto adelgazada a cabecera (aplica/activo/«Usar este estilo»); `pp_style_change` retirada de las 8 locales; resolución, marcadores y `StyleContexts` sin tocar, sin tests nuevos (la selección deriva de `resolveProfileId`, ya cubierto) | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/style-screen-wispr.md` §6). |
| 2026-12-10 | Ganancia de la onda de la cápsula (`feat/waveform-gain`, desde `main` `e591be3`) | Pedido de Miguel (dictando con Aura en `A059`): las barras de audio de la burbuja se ven muy sutiles, casi puntos planos; diagnóstico: el nivel del motor (`clamp(rms*6, 0, 1)`, ~50 ms) tiene dinámica real pero `WaveformEnvelope.target` lo mapeaba lineal y la voz normal (0,15–0,45) apenas usaba el tercio bajo de la píldora 56×24 dp; arreglo solo de presentación: `WaveformEnvelope.shape()` (ganancia ×1,75 + saturación suave exponencial; voz normal al 44–82 %, picos ~0,98 sin pinzar) y `GAP_RATIO` 0,85→0,65 en `WaveformView` (solo overlay; el IME usa `MicLevelView`); motor/JNI/reposo sin tocar; 5 tests JUnit nuevos del contrato de la curva + 1 sustituido, constantes verificadas numéricamente contra las aserciones | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/waveform-gain.md` §6). |
| 2026-12-10 | Glifos de la cápsula centrados (`feat/capsule-icon-centering`, desde `main` `e591be3`) | Reporte de Miguel en `A059`: la [X] y la [✓] se ven corridas a la esquina inferior derecha de sus círculos; medición sobre su captura (discos de 65 px = 32 dp, ≈2,03 px/dp): discos centrados (huecos de 16 dp a ambos lados) y tamaños de tinta correctos (22×23 px la X, 24×18 px la ✓), pero centros desplazados (+8, +8) dp — el contenido quedaba centrado en (32, 32) dp del objetivo de 48 dp —; causa: `ImageView` de 48 dp dimensionadas por `padding` (14/15 dp, cajas de 20/18 dp), la única construcción así del repo; arreglo solo de layout: glifos a tamaño exacto (20/20 dp, insignia de pegar 10 dp) centrados por gravedad y sin padding, el patrón del objetivo de descarte y del micrófono de la tarjeta; spinner ya correcto con ese criterio; vectores sin editar (`ic_close` compartido), círculos/huecos/sombra y comportamiento intactos | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/capsule-icon-centering.md` §6). |
| 2026-12-10 | La burbuja siempre por encima del teclado (`feat/bubble-above-keyboard`, desde `main` `e591be3`) | Reporte de Miguel en `A059`: la burbuja quedaba tapada por el teclado «muchas veces»; causa: la evitación del IME era solo reactiva (al cambiar la altura) y ningún camino de colocación consultaba el teclado (guardada al arrancar con carrera de insets, vuelta al sitio, arrastre sin clamp, snap sin IME, ancla solo con inset de navegación, sesión solo X); ahora el teclado es una restricción de colocación: geometría pura nueva `clampYAboveKeyboard` + `effectiveBottomInset` aplicada al arrastre en vivo, al snap, a la posición guardada y su vuelta como desplazamiento restaurable (`mPreImeY`, sin reescribir el marcador), al ancla y al arranque de sesión; 7 tests JUnit nuevos en `OverlayWindowGeometryTest`; API 26–29 sin accesibilidad sin señal (comportamiento actual, documentado) | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/bubble-above-keyboard.md` §7). |
| 2026-12-10 | Coherencia del modelo «de serie» (`feat/model-default-coherence`, desde `main` `e591be3`) | Pedido de Miguel (captura `A059`): el primer arranque hace elegir Parakeet o Nemotron pero Modelos de voz presentaba un Nemotron «Incluido en la app · Recomendado» como de serie; verificado en código: ningún GGUF va en el APK (`hasBundledModel` siempre `false`), el selector ya dice «No model is included» y descarga el elegido a `filesDir()/models/` escribiendo `active_model`, y la fila sintética (marcada con el marcador vacío) apuntaba al fallback de assets del motor, que sin assets devuelve error; corrección de presentación: fila fantasma eliminada (solo ficheros reales, con las insignias de la PR #47), `models_desc` veraz en las 8 locales y strings `models_builtin`/`models_builtin_sub` retiradas; selector, activación, motor e IME sin tocar, sin tests nuevos (sin reglas puras tocadas) | **PASS** local (`check_*.py` + `test_*.py`); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/model-default-coherence.md` §5). |
| 2026-12-10 | Descarga de modelos dentro de la app (`feat/in-app-model-download`, desde `main` `e591be3`) | Decisión de Miguel: descarga en la app con notificación, aunque la app se conecte a petición del usuario; antes solo el primer arranque descargaba en la app y el resto salía al navegador, con importación manual sin verificar; ahora: `ModelDownloadCatalog` puro + test JUnit (9 modelos con URL fijada, tamaño y SHA-256 de `MODEL_LICENSE.md`), `ModelDownloadService` FGS `dataSync` en el único proceso (una a la vez, espacio por tamaño del modelo, `.part` + verificación SHA-256 + renombrado al destino de la importación, cancelación, sin reanudación), notificación de progreso con Cancelar y estados finales honestos, progreso en la pantalla de Modelos de voz sin que salir la mate; packs y diálogo descargan en la app, la organización sigue en el navegador; 13 strings nuevas y textos corregidos en 8 locales; `MODEL_LICENSE.md`/`THIRD_PARTY_NOTICES.md` corregidos en raíz y assets | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/in-app-model-download.md` §7). |
| 2026-12-10 | Descarga de modelos dentro de la app (`feat/in-app-model-download`, desde `main` `e591be3`) | Decisión de Miguel: descarga en la app con notificación, aunque la app se conecte a petición del usuario; antes solo el primer arranque descargaba en la app y el resto salía al navegador, con importación manual sin verificar; ahora: `ModelDownloadCatalog` puro + test JUnit (9 modelos con URL fijada, tamaño y SHA-256 de `MODEL_LICENSE.md`), `ModelDownloadService` FGS `dataSync` en el único proceso (una a la vez, espacio por tamaño del modelo, `.part` + verificación SHA-256 + renombrado al destino de la importación, cancelación, sin reanudación), notificación de progreso con Cancelar y estados finales honestos, progreso en la pantalla de Modelos de voz sin que salir la mate; packs y diálogo descargan en la app, la organización sigue en el navegador; 13 strings nuevas y textos corregidos en 8 locales; `MODEL_LICENSE.md`/`THIRD_PARTY_NOTICES.md` corregidos en raíz y assets | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/in-app-model-download.md` §7). |
| 2026-12-10 | Packs de verdad ASR + LLM compañero (`feat/model-packs-asr-llm`, rebasada sobre `main` `2d64b47`) | Diseño aprobado por Miguel (D69): `LlmDownloadCatalog` puro + test (4 compañeros Q4_K_M Apache-2.0 con revisión, tamaño y SHA-256 verificados contra la API de HF el 2026-12-10), `ModelPacks` puro + test (Ligero/Estándar/Calidad, degradación honesta en BASELINE, estado por pieza conservador, encaje vía `DeviceMemoryPolicy` sin tocar su contrato), `ModelDownloadService` generalizado a dos destinos con cola de pack y activación solo al completar, UI de packs con estados por pieza y renombre del diálogo anterior a «Modelos recomendados» en 8 locales, posprocesado descargando desde el catálogo con la importación manual intacta; 21 strings nuevas en 8 locales; licencias de los 4 LLM en `MODEL_LICENSE.md`/`THIRD_PARTY_NOTICES.md` raíz y assets | **PASS** local (`check_*.py` + `test_*.py`); subida, PR y CI pendientes (agente principal, tras rebasar sobre `main`); comprobación en `A059` pendiente (ver `docs/ui/model-packs-asr-llm.md` §7). |
| 2026-12-10 | Endurecimiento del motor Rust (`fix/rust-engine-hardening`, desde `main` `deb103d`) | Rama 1 del plan de auditoría aprobado por Miguel: carrera de `finalize` en `recog_service.rs` cerrada (decisión y toma de buffer bajo `stream_lock` + `Cancel` encolado en la vía batch; regla pura `finalize_path` con 2 tests nuevos), tests del módulo de `aura-llm` serializados con `TEST_LOCK` (causa raíz del flaky del `CANCEL_FLAG` global, sin debilitar aserciones), `engine::reset()` esperando al mutex del motor antes de soltar la instancia vieja (contrato documentado en `models.rs`), `unwrap` de `retry_primary_language` a `if let` y `JvmGlobalRef::drop` que solo suelta la referencia con el attach verificado | **PASS** local (`check_*.py` + `test_*.py`, paridad JNI 37/37); subida, PR y CI pendientes (agente principal); comprobación en `A059` pendiente (ver §2.V). |

| 2026-12-10 | Endurecimiento del ciclo de vida de los servicios (`feat/service-lifecycle-hardening`, desde `main` `deb103d`) | Rama 2 de la auditoría: `onTimeout` + guarda `destroyed` en `finish()` de `ModelDownloadService` (y destino de notificación sin estado compartido), generación por sesión en el bucle de audio de `LiveSubtitleService` + aborto si el overlay no se adjunta, `removeCallbacks` en el servicio de accesibilidad; 1 test JUnit nuevo en `SubtitleAudioLoopTest`; puntos 4 y 5 del alcance verificados ya correctos en `deb103d` (ver §2.W) | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes (agente principal); comprobación en `A059` pendiente. |

---

## 7. Bloqueos e invariantes

- **Termux ARM64 sin KVM:** prohibido `./gradlew`, `cargo build`, `cargo check`, `cargo ndk` y `cargo test` en local (`AGENTS.md` §3).
- **Compatibilidad y seguridad:** sin `List.of()`/`Set.of()` (`minSdk = 26`), 37 JNI intactos, `volatile int sessionId`, `// SAFETY:` y `@SuppressLint`/`@SuppressWarnings` justificados, `strings.xml` sincronizados en las 8 locales si se añaden claves.
- **Hardware:** los bordes de §2.C requieren `A059` (`adb -s 127.0.0.1:5555`), sin cambiar volumen ni saltar permisos.

---

## 8. Siguiente acción exacta

1. Smoke en `A059` de la burbuja minimalista y del motor `0.6.0`.
3. Probar el backlog de hardware (§2.C) en `A059`.
4. Cerrar: bump a `1.0.10`, `CHANGELOG.md`, `RELEASE_NOTES.md`, release en seco y PR a `main`.
