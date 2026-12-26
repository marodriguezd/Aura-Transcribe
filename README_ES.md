# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#requisitos-y-compatibilidad)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

El código fuente de la aplicación se distribuye bajo la GNU General Public License v3.0 únicamente (GPL-3.0-only). Aura es un fork de un proyecto original con licencia MIT: las partes derivadas de ese proyecto permanecen bajo la licencia MIT, cuyo texto y copyright se conservan en [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt). Los componentes de terceros mantienen sus propios términos, y los modelos de voz que descarga la app **no** son GPL: Nemotron se distribuye bajo la OpenMDW License Agreement 1.1 (OpenMDW-1.1) y Parakeet bajo sus propios términos Creative Commons. Consulta [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) y [MODEL_LICENSE.md](MODEL_LICENSE.md).

Aura Transcribe es una aplicación de voz a texto y un servicio de entrada de voz para Android que funciona en el propio dispositivo. Con Rust, optimizaciones ARM NEON SIMD y núcleos de inferencia GGML, reconoce la voz localmente en la CPU del dispositivo, sin necesidad de conexión de red activa.

La aplicación funciona en varios puntos de integración de Android: dictado por voz en teclados estándar, un método de entrada (IME) propio, una burbuja flotante de dictado, subtítulos en directo para el audio del sistema y transcripción de archivos de audio sin conexión.

[English](README.md) · **Español** · [Deutsch](README_DE.md) · [Français](README_FR.md) · [Italiano](README_IT.md) · [中文](README_ZH.md)

## Descarga

Descarga el APK desde la [página de releases](https://github.com/marodriguezd/Aura-Transcribe/releases) e instálalo en un dispositivo Android arm64 (Android 8.0 o posterior; consulta [Requisitos y compatibilidad](#requisitos-y-compatibilidad)). No se incluye ningún modelo de voz: al arrancar por primera vez, la app ofrece el pack de modelos recomendado para tu teléfono, lo descarga de su catálogo fijado y verifica su SHA-256 antes de instalarlo. A partir de ahí puedes dictar desde el teclado de voz, la burbuja flotante o la ventana emergente, y todo se ejecuta en el dispositivo. Los cambios de cada versión están en [CHANGELOG.md](CHANGELOG.md).

## Capturas de pantalla

| Inicio | Grabación | Subtítulos en directo |
| --- | --- | --- |
| ![Pantalla de inicio](.screenshots/screenshot_home.png) | ![Pantalla de grabación](.screenshots/screenshot_recording.png) | ![Subtítulos en directo](.screenshots/screenshot_subtitles.png) |
| Modelos de voz | | |
| ![Pantalla de modelos de voz](.screenshots/screenshot_models.png) | | |

**Contenido**

- [Funciones principales](#funciones-principales)
- [Privacidad y comportamiento de procesamiento](#privacidad-y-comportamiento-de-procesamiento)
- [Requisitos y compatibilidad](#requisitos-y-compatibilidad)
- [Uso básico](#uso-básico)
- [Interoperabilidad de teclados](#interoperabilidad-de-teclados)
- [Compilar desde el código fuente](#compilar-desde-el-código-fuente)
- [Integración continua y publicación de releases](#integración-continua-y-publicación-de-releases)
- [Notas sobre la entrega de modelos](#notas-sobre-la-entrega-de-modelos)
- [Limitaciones conocidas](#limitaciones-conocidas)
- [Atribución](#atribución)

---

## Funciones principales

- **Reconocimiento de voz en el dispositivo:** la transcripción se ejecuta 100 % en local con modelos GGUF cuantizados. No se incluye ningún modelo: la app descarga el que elijas de un catálogo fijado de nueve — [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) para el dictado en directo en streaming, Parakeet V3, Whisper, Qwen3-ASR, Cohere y otros — verificando el SHA-256 de cada archivo antes de instalarlo. Las grabaciones de audio nunca salen de tu dispositivo; la única excepción, siempre opcional, es la transcripción en la nube de archivos de audio (consulta *Privacidad y comportamiento de procesamiento*).
- **Dictado por voz en todo el sistema:** responde a `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` de Android para ofrecer un panel de dictado inferior en teclados compatibles (como Microsoft SwiftKey) y en los campos de voz de los navegadores.
- **Método de entrada (IME) propio:** incluye un teclado de voz independiente para dictar con un toque en cualquier app mediante el cambio de método de entrada estándar.
- **Servicio de reconocimiento de voz:** implementa la API del servicio `SpeechRecognizer` del sistema para integraciones con teclados y apps de terceros.
- **Burbuja flotante de dictado:** ofrece un micrófono flotante arrastrable (`SYSTEM_ALERT_WINDOW`) para dictar desde cualquier pantalla. Si se activa, un servicio de accesibilidad opcional (`FloatingDictationAccessibilityService`) inserta el texto transcrito directamente en el campo enfocado de la aplicación activa. Si no se concede el acceso de accesibilidad, el texto se copia al portapapeles.
- **Subtítulos en directo en tiempo real:** subtitula los flujos de audio internos del dispositivo (pódcasts, reproducción multimedia, videollamadas) en local mediante la API MediaProjection del sistema, con traducción opcional de los subtítulos finalizados. La traducción se ejecuta en el dispositivo con Google ML Kit (un SDK propietario de Google; consulta THIRD_PARTY_NOTICES.md): el paquete de idioma del par elegido se descarga a través de Google Play Services la primera vez que se necesita y después funciona sin conexión; sin él, los subtítulos se quedan simplemente en el idioma original.
- **Transcripción de archivos de audio:** transcribe archivos de audio pregrabados directamente en el dispositivo, con un motor en la nube opcional con tu propia clave (OpenAI, Groq, Gemini o un endpoint personalizado compatible con OpenAI) que vuelve a la transcripción en el dispositivo ante cualquier fallo.
- **Enrutado de audio multidispositivo:** detecta y enruta dinámicamente el audio de micrófonos internos, interfaces de audio USB y auriculares Bluetooth (SCO y BLE Audio), con cambio automático y controles manuales.
- **Cobertura de idiomas:**
  - **Interfaz de usuario:** disponible en 6 idiomas (inglés como base, español, alemán, francés, italiano y chino simplificado).
  - **Reconocimiento de voz:** el modelo de streaming Nemotron admite 40 configuraciones de idioma de forma nativa con detección automática en streaming; 33 variantes regionales se pueden seleccionar directamente en el selector de idioma. Los modelos GGUF adicionales importados por el usuario (p. ej., Whisper) pueden admitir hasta 99 idiomas.
- **Posprocesamiento de texto opcional:** formato y limpieza configurables mediante un modelo de lenguaje descargado que se ejecuta en el dispositivo o proveedores externos de API compatibles con OpenAI (OpenAI, Groq, Gemini, Anthropic, DeepSeek, Cerebras, OpenRouter, Mistral, Together, Ollama o un endpoint personalizado), guiados por un prompt integrado y por tus propios prompts con nombre, que puedes crear y borrar.

---

## Privacidad y comportamiento de procesamiento

- **El reconocimiento de voz es 100 % local:** toda la inferencia del modelo acústico, el procesamiento de audio y la transcripción se ejecutan por completo en tu dispositivo de forma predeterminada. La entrada del micrófono nunca se sube a servidores remotos; los archivos de audio solo se suben si activas explícitamente el motor opcional de transcripción en la nube descrito más abajo.
- **Posprocesamiento de texto remoto opcional:** el posprocesamiento con IA está **desactivado por defecto**. Si decides activar un proveedor de API externo (como Groq u OpenAI), solo se transmite el **texto** reconocido (nunca el audio) a tu endpoint configurado (HTTPS para proveedores remotos; HTTP en claro solo se permite hacia el loopback localhost/127.0.0.1 para un servidor Ollama local). Las claves de API se guardan localmente en el almacenamiento privado de la aplicación.
- **Transcripción en la nube opcional de archivos de audio:** la superficie de transcripción de archivos puede usar opcionalmente un proveedor de voz en la nube con tu propia clave de API (OpenAI, Groq, Gemini o un endpoint personalizado compatible con OpenAI). Está **desactivada por defecto** — el modelo en el dispositivo es el motor predeterminado — y, cuando se activa, el audio de los archivos que transcribas se envía al proveedor que hayas configurado. Cualquier fallo vuelve a la transcripción en el dispositivo, y la pantalla de resultados lo indica. Las superficies de dictado en directo nunca usan el motor en la nube.
- **Modo sin conexión:** con el posprocesamiento desactivado, no se envía ningún texto por la red.
- **Telemetría y registro en las builds de release:** en las builds de release se elimina el registro del texto de transcripción en bruto y de los detalles de error sensibles.

---

## Requisitos y compatibilidad

### Dispositivos Android compatibles
- **Sistema operativo:** Android 8.0 (API 26) a Android 17 (API 37).
- **ABI objetivo:** `arm64-v8a` **únicamente**, alineada para páginas de memoria de 16 KB.
- **Requisitos del procesador:** CPU ARMv8.2-A con extensiones vectoriales `dotprod` y `fp16`. No se admiten dispositivos con procesadores ARM de 32 bits ni arquitecturas x86/x86_64.

### Cadena de herramientas de compilación
- **JDK:** 17 (LTS)
- **Android SDK:** plataforma `android-37` (Android 17)
- **Android NDK:** `28.2.13676358`
- **Rust:** Rust estable (edición 2021) con el target `aarch64-linux-android`
- **cargo-ndk:** `4.1.2` (la versión que fija CI; `cargo install cargo-ndk --version 4.1.2`)
- **CMake y Ninja:** necesarios para las dependencias de compilación nativas

La compilación cruzada se admite en hosts `linux-x86_64`, `linux-aarch64`, `darwin-x86_64`, `darwin-arm64` (Apple Silicon) y Windows.

---

## Uso básico

### 1. Ventana emergente de dictado por voz
1. Abre Aura Transcribe y concede el permiso de micrófono.
2. En cualquier aplicación, toca la tecla del micrófono de un teclado compatible o de un campo de búsqueda por voz.
3. El diálogo inferior transcribirá la voz en tiempo real e insertará el texto final al terminar.

### 2. Teclado de voz propio (IME)
1. Activa Aura Transcribe en **Ajustes de Android → Sistema → Idiomas e introducción de texto → Teclados en pantalla**.
2. Cambia a Aura Transcribe con la tecla de globo/cambio de tu teclado activo.
3. Toca la superficie de grabación para hablar; el texto transcrito se introduce directamente en el campo de texto activo.

### 3. Burbuja flotante de dictado
1. Inicia la burbuja desde la pantalla de inicio y concede el permiso de superposición del sistema (`SYSTEM_ALERT_WINDOW`).
2. Toca la burbuja flotante del micrófono para iniciar y detener el dictado.
3. Para activar la inserción directa de texto en campos de otras apps, activa el servicio de accesibilidad opcional en **Ajustes de Android → Accesibilidad**. La aplicación muestra un aviso explicativo antes de llevarte a los ajustes del sistema. Si está desactivado, el texto transcrito se copia al portapapeles.

### 4. Subtítulos en directo
1. Toca **Iniciar subtítulos en directo** en la pantalla de inicio.
2. Acepta el aviso estándar de MediaProjection de Android (*«¿Empezar a grabar o transmitir?»*) para empezar a subtitular el audio interno del dispositivo.

---

## Interoperabilidad de teclados

| Aplicación de teclado | Modo de compatibilidad | Notas |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | Ventana emergente por intent de voz | Abre directamente el panel inferior. *(Desactiva «Dictado por voz multimodal» en los ajustes de entrada enriquecida de SwiftKey)* |
| **AnySoftKeyboard** | Ventana emergente por intent de voz | La tecla del micrófono abre el panel inferior. |
| **HeliBoard / FlorisBoard** | Cambio de IME | La tecla del micrófono cambia directamente al teclado de voz de Aura Transcribe. |
| **FUTO Keyboard** | Cambio de IME | Cambia a Aura Transcribe con la tecla de globo/cambio de entrada. |
| **Fossify / OpenBoard** | Cambio de IME | Cambia al teclado de voz de Aura Transcribe. |
| **Gboard** | Cambio de IME del sistema | El botón de micrófono de Gboard está bloqueado a los servicios de voz de Google; cambia a Aura Transcribe con el selector de teclado del sistema. |

---

## Compilar desde el código fuente

### 1. Clonar el repositorio
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. Sin modelo que descargar
Ni el APK ni el AAB contienen el modelo de voz, así que una compilación no necesita
descargar ningún modelo y ambos artefactos se mantienen pequeños. La app importa un
`.gguf` de su lista de modelos (o descarga uno) en el primer arranque; consulta
[Notas sobre la entrega de modelos](#notas-sobre-la-entrega-de-modelos).

### 3. Compilar las bibliotecas nativas de Rust
Compila el `cdylib` nativo y los bindings JNI para `arm64-v8a`:
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*(Nota: `./gradlew assembleDebug` lo invocará automáticamente si falta la biblioteca `.so`.)*

### 4. Ensamblar el APK de debug
```bash
./gradlew assembleDebug
```
El APK resultante se genera en `app/build/outputs/apk/debug/app-debug.apk`.

### 5. Ejecutar las puertas de verificación
```bash
./gradlew :app:testDebugUnitTest           # JVM unit tests (does not build the native library)
./gradlew :app:lintDebug                   # Android Lint checks
./gradlew :app:checkNativeAlignment        # 16 KB page alignment of every shipped .so
./gradlew :app:verifyNativeAlignmentGate   # Native-alignment gate on synthetic inputs
./gradlew :app:verifyNativeBuildDecision   # Native task selection on synthetic task lists

python3 scripts/check_license_docs.py          # License metadata and packaged notice parity
python3 scripts/check_release_workflow.py      # Release workflow publishing guards
python3 scripts/check_release_notes.py         # Release notes word count and version check
python3 scripts/check_jni_parity.py            # Java native declarations <-> Rust JNI exports
python3 scripts/check_repo_hygiene.py          # Repository hygiene and secret scan
python3 scripts/check_translations.py          # Translation parity across the 6 locales
cargo fmt --all -- --check                     # Rust formatting
```

`verifyNativeBuildDecision` y `verifyNativeAlignmentGate` ejercitan las reglas de
selección de tareas nativas y de alineación con entradas sintéticas, así que no
necesitan compilación nativa ni el Android SDK.

### 6. Compilar los artefactos de release
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> Sin un `release.keystore` autorizado (junto con `STORE_PASS`, `KEY_ALIAS` y
> `KEY_PASS`), `assembleRelease` termina bien pero produce un
> `app-release-unsigned.apk` **sin firmar**, que no es una release distribuible. Si
> hay un keystore pero falta cualquiera de las tres credenciales, la compilación
> falla de inmediato en lugar de recurrir a una clave de debug o predeterminada.

---

## Integración continua y publicación de releases

| Workflow | Disparador | Produce | Publica |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | Push a `main`/`feat/**`, cualquier pull request, manual | APK de debug firmado con la clave de debug del repositorio | Un artefacto del workflow en cada ejecución; el APK se envía al bot de Telegram solo en pushes y ejecuciones manuales — las pull requests reciben las puertas y el artefacto, nunca una notificación |
| [`android_release.yml`](.github/workflows/android_release.yml) | Etiqueta `v*`, lanzamiento manual (`validation_only: true` por defecto) | **APK y AAB** de release firmados | Una GitHub Release con ambos archivos en las etiquetas `v*` (salvo que `validation_only` sea true), y solo después de que pasen todas las puertas |

### Entrega de modelos

Ningún artefacto contiene el modelo de voz: la app descarga los modelos dentro de
la propia app desde su catálogo fijado de nueve, y la lista de modelos también
importa cualquier otro `.gguf` que traiga el usuario. La explicación completa y los
términos que viajan dentro de ambos artefactos están en
[Notas sobre la entrega de modelos](#notas-sobre-la-entrega-de-modelos).

### Comprobaciones que CI impone automáticamente

En cada push a `main`/`feat/**` y en cada pull request, el workflow de debug ejecuta
`cargo fmt --all -- --check`, `cargo test --workspace`, las puertas y autocomprobaciones
en Python puro (`check_license_docs.py`, `check_release_workflow.py`,
`report_cargo_licenses.py`, `check_translations.py`, `send_telegram.py`,
`verify_artifact_notices.py`, `check_jni_parity.py`,
`check_release_notes.py`, `verify_signing_identity.py`, `check_repo_hygiene.py`),
`:app:testDebugUnitTest`, `:app:verifyNativeAlignmentGate`,
`:app:verifyNativeBuildDecision`,
`:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:lintDebug` y
`:app:checkNativeAlignment`. Cada paso que pasa por `tee` establece
`set -e -o pipefail`, para que un filtro no pueda convertir una puerta roja en verde.

El workflow de release ejecuta primero las mismas puertas de validación y después, en `build-release`:

- extrae `versionName` de `app/build.gradle.kts` y comprueba cualquier referencia de etiqueta `v*` contra `v${VERSION_NAME}` antes de instalar las cadenas de herramientas pesadas;
- se niega a ejecutarse si falta cualquiera de los cuatro secretos de firma (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) y verifica el keystore decodificado contra la huella de certificado fijada (`keystore/release-cert.sha256`) antes de compilar;
- ejecuta `:app:lintDebug`, compila `assembleRelease` y `bundleRelease` en invocaciones separadas y ejecuta `:app:checkNativeAlignment`;
- verifica el APK empaquetado con `zipalign -c -P 16 -v 4` (el requisito de 16 KB de Android 17), `apksigner verify --print-certs`, rechazo de la clave de debug, `verify_signing_identity.py` y `verify_artifact_notices.py --kind apk`;
- verifica el AAB empaquetado con `jarsigner -verify -certs` (inspeccionando la salida estándar porque `jarsigner -verify` devuelve `0` en paquetes sin firmar), `keytool -printcert -jarfile`, rechazo de la clave de debug, `verify_signing_identity.py` y `verify_artifact_notices.py --kind aab`.

La subida de artefactos y `Create Release` solo se ejecutan cuando se cumple `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` y han pasado todas las puertas anteriores.

### Comprobaciones que se ejecutan en un dispositivo, no en CI

Las pruebas de instrumentación (`:app:assembleDebugAndroidTest`) y la validación en
tiempo de ejecución en teléfonos, tabletas, plegables o auriculares Bluetooth reales
requieren un dispositivo arm64 real. En los runners de GitHub Actions no hay ningún
dispositivo ni emulador arm64, así que las pruebas de instrumentación se compilan en
CI en lugar de ejecutarse allí, y cada release se ejercita en un teléfono físico
antes de dejar el estado de pre-release.

La ruta de firma del workflow de release se ejercita en cada etiqueta `v*`: los
artefactos publicados se compilan y firman en CI con el keystore persistente del
proyecto y se verifican contra la huella de certificado fijada. Una compilación
local no tiene acceso a esas credenciales, así que lo que se verifica en local es el
comportamiento ante el fallo: sin credenciales, el resultado queda sin firmar y no es
publicable, y un artefacto firmado con la clave de debug del repositorio se rechaza.

---

## Notas sobre la entrega de modelos

El modelo de voz es un activo de datos con licencia separada, así que nunca se empaqueta:

- ni el **APK de release** ni el **AAB de release** contienen un GGUF, y tampoco hay
  ningún paquete de recursos de Play Asset Delivery;
- en el primer arranque, la app ofrece las descargas verificadas recomendadas para el
  dispositivo (Nemotron 3.5 o Parakeet V3), y la pantalla de modelos descarga dentro de
  la app cualquiera de los nueve modelos del catálogo — cada uno fijado por revisión y
  verificado por SHA-256 —, así que otro equilibrio entre precisión y tamaño no
  necesita una nueva compilación de la app;
- la lista de modelos también importa cualquier otro `.gguf` que traiga el usuario.

`MODEL_LICENSE.md`, `MODEL_NOTICE.md` y `licenses/OpenMDW-1.1.txt` siguen viajando
en ambos artefactos (`assets/…` en el APK, `base/assets/…` en el AAB), y
`scripts/check_license_docs.py` falla si se reintroduce un modelo empaquetado.

---

## Limitaciones conocidas

- **Restricción de arquitectura de hardware:** la aplicación solo funciona en hardware ARM de 64 bits (`arm64-v8a`) con soporte ARMv8.2 dotprod/fp16. No funciona en emuladores ni dispositivos x86 o x86_64.
- **Inserción mediante accesibilidad:** la inserción directa de texto con la burbuja flotante se apoya en el framework de accesibilidad de Android. Los campos de texto no estándar o basados en web que no exponen nodos de accesibilidad editables pueden requerir pegar manualmente desde el portapapeles.

---

## Atribución

### Proyecto original

Este repositorio es un fork independiente de [Offline Voice Input](https://github.com/notune/android_transcribe_app) (`notune/android_transcribe_app`), creado originalmente por Noah Mühl y basado en la release [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28) del proyecto original.

Las incorporaciones y los cambios arquitectónicos posteriores de este fork — entre ellos el enrutado de audio multidispositivo, la burbuja flotante de dictado, el posprocesamiento de texto remoto opcional y las integraciones en varias superficies — se desarrollaron de forma independiente y no están asociados con el autor del proyecto original.

El código propio de este fork — y la obra combinada — se distribuye bajo la GNU General Public License v3.0 únicamente (GPL-3.0-only). Las partes derivadas del proyecto original permanecen bajo la licencia MIT, conservada literalmente en [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt).

### Adaptaciones de Handy

Dos etapas de la cadena de dictado son adaptaciones de [Handy](https://github.com/cjpais/Handy) (Handy Computer, licencia MIT): la corrección determinista por proximidad de palabras personalizadas (`crates/aura-core/src/proximity.rs`, adaptada de `apply_custom_words` de Handy, incluida su ponderación Soundex) y la limpieza determinista de muletillas y repeticiones (`crates/aura-core/src/cleanup.rs`, adaptada de `audio_toolkit/text.rs` de Handy). El texto de la licencia MIT de Handy viaja en [licenses/handy-MIT.txt](licenses/handy-MIT.txt) y dentro de cada APK/AAB en `assets/licenses/handy-MIT.txt`. Consulta el §1 de [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Créditos de terceros

- **Arquitectura del modelo de voz:** [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) de NVIDIA, cuantizado a GGUF (Q4_K_M) por [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) (términos del modelo: OpenMDW-1.1; consulta [MODEL_LICENSE.md](MODEL_LICENSE.md)). El catálogo también ofrece [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) y otros siete modelos descargables, cada uno bajo sus propios términos (consulta [MODEL_LICENSE.md](MODEL_LICENSE.md)).
- **Núcleos de inferencia:** [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) y [ggml](https://github.com/ggerganov/ggml) de CJ Pais y Georgi Gerganov.
- **Captura de audio:** [cpal](https://github.com/RustAudio/cpal) (Cross-Platform Audio Library).
