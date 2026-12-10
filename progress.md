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
| Trabajo actual | Descarga de modelos dentro de la app en `feat/in-app-model-download` (desde `main` `e591be3`): decisión explícita de Miguel (10 dic 2026) — los modelos conocidos se descargan en la app con notificación de progreso, aunque la app se conecte cuando el usuario lo pide; el reconocimiento sigue 100% en el dispositivo. Catálogo puro nuevo `ModelDownloadCatalog` (URL con revisión fijada + SHA-256 + tamaño de los 9 modelos, de `MODEL_LICENSE.md`) y `ModelDownloadService` (FGS `dataSync` en el único proceso, una descarga a la vez, verificación SHA-256 antes de instalar en `filesDir()/models/` como una importación más, cancelación y estados finales honestos; sin reanudación); los packs y el diálogo de modelos descargan en la app, la fila de la organización sigue en el navegador y la importación manual sigue sin verificar (documentado); ver §2.P y `docs/ui/in-app-model-download.md`. |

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

### P. Descarga de modelos dentro de la app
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
| 2026-12-10 | Descarga de modelos dentro de la app (`feat/in-app-model-download`, desde `main` `e591be3`) | Decisión de Miguel: descarga en la app con notificación, aunque la app se conecte a petición del usuario; antes solo el primer arranque descargaba en la app y el resto salía al navegador, con importación manual sin verificar; ahora: `ModelDownloadCatalog` puro + test JUnit (9 modelos con URL fijada, tamaño y SHA-256 de `MODEL_LICENSE.md`), `ModelDownloadService` FGS `dataSync` en el único proceso (una a la vez, espacio por tamaño del modelo, `.part` + verificación SHA-256 + renombrado al destino de la importación, cancelación, sin reanudación), notificación de progreso con Cancelar y estados finales honestos, progreso en la pantalla de Modelos de voz sin que salir la mate; packs y diálogo descargan en la app, la organización sigue en el navegador; 13 strings nuevas y textos corregidos en 8 locales; `MODEL_LICENSE.md`/`THIRD_PARTY_NOTICES.md` corregidos en raíz y assets | **PASS** local (`check_*.py` 6/6 + `test_*.py` 10/10); PR y CI pendientes; comprobación visual en `A059` pendiente (ver `docs/ui/in-app-model-download.md` §7). |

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
