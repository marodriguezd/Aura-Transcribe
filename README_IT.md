# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#requisiti--compatibilità)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Il codice sorgente dell'applicazione è distribuito esclusivamente sotto la GNU General Public License v3.0 (GPL-3.0-only). Aura è un fork di un progetto a monte con licenza MIT: le parti derivate da quel progetto restano sotto licenza MIT, il cui testo e copyright sono conservati in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt). I componenti di terze parti mantengono i propri termini, e i modelli vocali che l'app scarica **non** sono GPL: Nemotron è distribuito sotto la OpenMDW License Agreement 1.1 (OpenMDW-1.1) e Parakeet sotto i propri termini Creative Commons. Vedi [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) e [MODEL_LICENSE.md](MODEL_LICENSE.md).

Aura Transcribe è un'applicazione di riconoscimento vocale e un servizio di input vocale per Android che funzionano sul dispositivo. Grazie a Rust, alle ottimizzazioni ARM NEON SIMD e ai kernel di inferenza GGML, riconosce la voce localmente sulla CPU del dispositivo, senza bisogno di una connessione di rete attiva.

L'applicazione opera su più punti di integrazione di Android: dettatura vocale nelle tastiere standard, un metodo di input (IME) dedicato, una bolla di dettatura flottante, sottotitoli in tempo reale per l'audio di sistema e trascrizione di file audio offline.

[English](README.md) · [Español](README_ES.md) · [Deutsch](README_DE.md) · [Français](README_FR.md) · **Italiano** · [中文](README_ZH.md)

## Download

Scarica l'APK dalla [pagina delle release](https://github.com/marodriguezd/Aura-Transcribe/releases) e installalo su un dispositivo Android arm64 (Android 8.0 o successivo; vedi [Requisiti & compatibilità](#requisiti--compatibilità)). Nessun modello vocale è incluso: al primo avvio l'app offre il pacchetto di modelli consigliato per il tuo telefono, lo scarica dal suo catalogo fissato e ne verifica il SHA-256 prima di installarlo. Da lì puoi dettare dalla tastiera vocale, dalla bolla flottante o dal popup, e tutto viene eseguito sul dispositivo. Le modifiche di ogni versione sono in [CHANGELOG.md](CHANGELOG.md).

## Schermate

| Home | Registrazione | Sottotitoli in tempo reale |
| --- | --- | --- |
| ![Schermata home](.screenshots/screenshot_home.png) | ![Schermata di registrazione](.screenshots/screenshot_recording.png) | ![Sottotitoli in tempo reale](.screenshots/screenshot_subtitles.png) |
| Modelli vocali | | |
| ![Schermata modelli vocali](.screenshots/screenshot_models.png) | | |

**Indice**

- [Funzionalità principali](#funzionalità-principali)
- [Privacy e comportamento di elaborazione](#privacy-e-comportamento-di-elaborazione)
- [Requisiti & compatibilità](#requisiti--compatibilità)
- [Uso di base](#uso-di-base)
- [Interoperabilità delle tastiere](#interoperabilità-delle-tastiere)
- [Compilare dai sorgenti](#compilare-dai-sorgenti)
- [Integrazione continua e pubblicazione delle release](#integrazione-continua-e-pubblicazione-delle-release)
- [Note sulla consegna dei modelli](#note-sulla-consegna-dei-modelli)
- [Limitazioni note](#limitazioni-note)
- [Attribuzione](#attribuzione)

---

## Funzionalità principali

- **Riconoscimento vocale sul dispositivo:** la trascrizione viene eseguita al 100 % in locale su modelli GGUF quantizzati. Nessun modello è incluso: l'app scarica quello che scegli da un catalogo fissato di nove — [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) per la dettatura in streaming in tempo reale, Parakeet V3, Whisper, Qwen3-ASR, Cohere e altri — verificando il SHA-256 di ogni file prima di installarlo. Le registrazioni audio non lasciano mai il tuo dispositivo; l'unica eccezione, da attivare esplicitamente, è la trascrizione cloud dei file audio (vedi *Privacy e comportamento di elaborazione*).
- **Dettatura vocale a livello di sistema:** risponde a `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` di Android per fornire un pannello di dettatura a scomparsa dal basso nelle tastiere compatibili (come Microsoft SwiftKey) e nei campi vocali dei browser.
- **Metodo di input (IME) dedicato:** include una tastiera vocale autonoma per dettare con un tocco in qualsiasi app tramite il normale cambio di metodo di input.
- **Servizio di riconoscimento vocale:** implementa l'API del servizio `SpeechRecognizer` di sistema per integrazioni con tastiere e app di terze parti.
- **Bolla di dettatura flottante:** fornisce un microfono flottante trascinabile (`SYSTEM_ALERT_WINDOW`) per dettare da qualsiasi schermata. Se attivato, un servizio di accessibilità opzionale (`FloatingDictationAccessibilityService`) inserisce il testo trascritto direttamente nel campo attivo dell'applicazione in primo piano. Se l'accesso di accessibilità non viene concesso, il testo viene copiato negli appunti.
- **Sottotitoli in tempo reale:** sottotitola i flussi audio interni del dispositivo (podcast, riproduzione multimediale, videochiamate) in locale tramite l'API MediaProjection di sistema, con traduzione opzionale dei sottotitoli finalizzati. La traduzione viene eseguita sul dispositivo con Google ML Kit (un SDK proprietario di Google; vedi THIRD_PARTY_NOTICES.md): il pacchetto lingua della coppia scelta viene scaricato tramite Google Play Services la prima volta che serve e poi funziona offline; senza di esso, i sottotitoli restano semplicemente nella lingua originale.
- **Trascrizione di file audio:** trascrive i file audio preregistrati direttamente sul dispositivo, con un motore cloud opzionale con chiave propria (OpenAI, Groq, Gemini o un endpoint personalizzato compatibile con OpenAI) che in caso di errore torna alla trascrizione sul dispositivo.
- **Instradamento audio multi-dispositivo:** rileva e instrada dinamicamente l'audio da microfoni interni, interfacce audio USB e cuffie Bluetooth (SCO e BLE Audio), con cambio automatico e controlli manuali.
- **Copertura linguistica:**
  - **Interfaccia utente:** disponibile in 6 lingue (inglese come base, spagnolo, tedesco, francese, italiano e cinese semplificato).
  - **Riconoscimento vocale:** il modello di streaming Nemotron supporta nativamente 40 locali linguistiche con rilevamento automatico in streaming; 33 locali regionali sono selezionabili direttamente dal selettore della lingua. I modelli GGUF aggiuntivi importati dall'utente (ad es. Whisper) possono supportare fino a 99 lingue.
- **Post-elaborazione del testo opzionale:** formattazione e pulizia configurabili tramite un modello linguistico scaricato eseguito sul dispositivo o fornitori di API esterni compatibili con OpenAI (OpenAI, Groq, Gemini, Anthropic, DeepSeek, Cerebras, OpenRouter, Mistral, Together, Ollama o un endpoint personalizzato), guidati da un prompt integrato e dai tuoi prompt con nome, che puoi creare ed eliminare.

---

## Privacy e comportamento di elaborazione

- **Il riconoscimento vocale è 100 % locale:** tutta l'inferenza del modello acustico, l'elaborazione audio e la trascrizione vengono eseguite interamente sul tuo dispositivo per impostazione predefinita. L'input del microfono non viene mai caricato su server remoti; i file audio vengono caricati solo se attivi esplicitamente il motore opzionale di trascrizione cloud descritto sotto.
- **Post-elaborazione del testo remota opzionale:** la post-elaborazione con IA è **disattivata per impostazione predefinita**. Se scegli di attivare un fornitore di API esterno (come Groq o OpenAI), viene trasmesso solo il **testo** riconosciuto (mai l'audio) al tuo endpoint configurato (HTTPS per i fornitori remoti; HTTP in chiaro consentito solo verso il loopback localhost/127.0.0.1 per un server Ollama locale). Le chiavi API sono conservate localmente nell'archiviazione privata dell'applicazione.
- **Trascrizione cloud opzionale dei file audio:** la superficie di trascrizione dei file può usare opzionalmente un fornitore vocale cloud con la tua chiave API (OpenAI, Groq, Gemini o un endpoint personalizzato compatibile con OpenAI). È **disattivata per impostazione predefinita** — il modello sul dispositivo è il motore predefinito — e, quando è attiva, l'audio dei file che trascrivi viene inviato al fornitore che hai configurato. Qualsiasi errore torna alla trascrizione sul dispositivo, e la schermata dei risultati lo indica. Le superfici di dettatura in tempo reale non usano mai il motore cloud.
- **Modalità offline:** con la post-elaborazione disattivata, nessun testo viene inviato sulla rete.
- **Telemetria e registrazione nelle build di release:** nelle build di release la registrazione del testo di trascrizione grezzo e dei dettagli di errore sensibili viene rimossa.

---

## Requisiti & compatibilità

### Dispositivi Android supportati
- **Sistema operativo:** da Android 8.0 (API 26) ad Android 17 (API 37).
- **ABI di destinazione:** solo `arm64-v8a`, allineata a pagine di memoria da 16 KB.
- **Requisiti del processore:** CPU ARMv8.2-A con estensioni vettoriali `dotprod` e `fp16`. I dispositivi con processori ARM a 32 bit o architetture x86/x86_64 non sono supportati.

### Toolchain di compilazione
- **JDK:** 17 (LTS)
- **Android SDK:** piattaforma `android-37` (Android 17)
- **Android NDK:** `28.2.13676358`
- **Toolchain Rust:** Rust stable (edizione 2021) con target `aarch64-linux-android`
- **cargo-ndk:** `4.1.2` (la versione fissata dalla CI; `cargo install cargo-ndk --version 4.1.2`)
- **CMake & Ninja:** richiesti per le dipendenze di compilazione native

La compilazione incrociata è supportata su host `linux-x86_64`, `linux-aarch64`, `darwin-x86_64`, `darwin-arm64` (Apple Silicon) e Windows.

---

## Uso di base

### 1. Popup di dettatura vocale
1. Apri Aura Transcribe e concedi l'autorizzazione per il microfono.
2. In qualsiasi applicazione, tocca il tasto del microfono su una tastiera compatibile o in un campo di ricerca vocale.
3. Il dialogo a scomparsa dal basso trascriverà la voce in tempo reale e inserirà il testo finale al termine.

### 2. Tastiera vocale dedicata (IME)
1. Attiva Aura Transcribe in **Impostazioni Android → Sistema → Lingue e immissione → Tastiere su schermo**.
2. Passa ad Aura Transcribe con il tasto globo/cambio della tua tastiera attiva.
3. Tocca la superficie di registrazione per parlare; il testo trascritto viene inserito direttamente nel campo di testo attivo.

### 3. Bolla di dettatura flottante
1. Avvia la bolla dalla schermata home e concedi l'autorizzazione di sovrapposizione di sistema (`SYSTEM_ALERT_WINDOW`).
2. Tocca la bolla flottante del microfono per avviare e interrompere la dettatura.
3. Per attivare l'inserimento diretto del testo nei campi attivi di altre app, attiva il servizio di accessibilità opzionale in **Impostazioni Android → Accessibilità**. L'applicazione mostra un'informativa prima di condurti alle impostazioni di sistema. Se è disattivato, il testo trascritto viene invece copiato negli appunti.

### 4. Sottotitoli in tempo reale
1. Tocca **Avvia sottotitoli in tempo reale** nella schermata home.
2. Approva la normale richiesta MediaProjection di Android (*«Avviare la registrazione o la trasmissione?»*) per iniziare a sottotitolare l'audio interno del dispositivo.

---

## Interoperabilità delle tastiere

| Applicazione tastiera | Modalità di compatibilità | Note |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | Popup tramite intent vocale | Apre direttamente il pannello dal basso. *(Disattiva «Dettatura vocale multimodale» nelle impostazioni di input avanzato di SwiftKey)* |
| **AnySoftKeyboard** | Popup tramite intent vocale | Il tasto del microfono apre il pannello dal basso. |
| **HeliBoard / FlorisBoard** | Cambio di IME | Il tasto del microfono passa direttamente alla tastiera vocale di Aura Transcribe. |
| **FUTO Keyboard** | Cambio di IME | Passa ad Aura Transcribe con il tasto globo/cambio input. |
| **Fossify / OpenBoard** | Cambio di IME | Passa alla tastiera vocale di Aura Transcribe. |
| **Gboard** | Cambio di IME di sistema | Il pulsante del microfono di Gboard è vincolato ai servizi vocali di Google; passa ad Aura Transcribe con il selettore di tastiera di sistema. |

---

## Compilare dai sorgenti

### 1. Clonare il repository
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. Nessun modello da scaricare
Né l'APK né l'AAB contengono il modello vocale, quindi una compilazione non richiede
alcun download di modelli ed entrambi gli artefatti restano piccoli. Al primo avvio
l'app importa un `.gguf` dal suo elenco di modelli (oppure ne scarica uno); vedi
[Note sulla consegna dei modelli](#note-sulla-consegna-dei-modelli).

### 3. Compilare le librerie native Rust
Compila il `cdylib` nativo e i binding JNI per `arm64-v8a`:
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*(Nota: `./gradlew assembleDebug` lo invocherà automaticamente se manca la libreria `.so`.)*

### 4. Assemblare l'APK di debug
```bash
./gradlew assembleDebug
```
L'APK prodotto viene generato in `app/build/outputs/apk/debug/app-debug.apk`.

### 5. Eseguire le porte di verifica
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

`verifyNativeBuildDecision` e `verifyNativeAlignmentGate` esercitano le regole di
selezione dei task nativi e di allineamento su input sintetici, quindi non richiedono
né una compilazione nativa né l'Android SDK.

### 6. Compilare gli artefatti di release
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> Senza un `release.keystore` autorizzato (insieme a `STORE_PASS`, `KEY_ALIAS` e
> `KEY_PASS`), `assembleRelease` riesce ma produce un `app-release-unsigned.apk`
> **non firmato**, che non è una release distribuibile. Se un keystore è presente ma
> manca una delle tre credenziali, la compilazione fallisce immediatamente invece di
> ricorrere a una chiave di debug o predefinita.

---

## Integrazione continua e pubblicazione delle release

| Workflow | Trigger | Produce | Pubblica |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | Push su `main`/`feat/**`, qualsiasi pull request, manuale | APK di debug firmato con la chiave di debug del repository | Un artefatto del workflow a ogni esecuzione; l'APK viene inviato al bot Telegram solo nei push e nelle esecuzioni manuali — le pull request ricevono le porte e l'artefatto, mai una notifica |
| [`android_release.yml`](.github/workflows/android_release.yml) | Tag `v*`, avvio manuale (`validation_only: true` come predefinito) | **APK e AAB** di release firmati | Un GitHub Release con entrambi i file sui tag `v*` (a meno che `validation_only` sia vero), e solo dopo che tutte le porte sono state superate |

### Consegna dei modelli

Nessun artefatto contiene il modello vocale: l'app scarica i modelli dall'interno
dell'app dal suo catalogo fissato di nove, e l'elenco dei modelli importa anche
qualsiasi altro `.gguf` portato dall'utente. La motivazione completa e i termini che
viaggiano dentro entrambi gli artefatti sono nelle
[Note sulla consegna dei modelli](#note-sulla-consegna-dei-modelli).

### Controlli che la CI impone automaticamente

A ogni push su `main`/`feat/**` e a ogni pull request, il workflow di debug esegue
`cargo fmt --all -- --check`, `cargo test --workspace`, le porte e gli auto-test in
Python puro (`check_license_docs.py`, `check_release_workflow.py`,
`report_cargo_licenses.py`, `check_translations.py`, `send_telegram.py`,
`verify_artifact_notices.py`, `check_jni_parity.py`,
`check_release_notes.py`, `verify_signing_identity.py`, `check_repo_hygiene.py`),
`:app:testDebugUnitTest`, `:app:verifyNativeAlignmentGate`,
`:app:verifyNativeBuildDecision`,
`:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:lintDebug` e
`:app:checkNativeAlignment`. Ogni passo che passa per `tee` imposta
`set -e -o pipefail`, in modo che un filtro non possa trasformare una porta rossa in verde.

Il workflow di release esegue prima le stesse porte di validazione e poi, in `build-release`:

- estrae `versionName` da `app/build.gradle.kts` e verifica ogni riferimento a tag `v*` rispetto a `v${VERSION_NAME}` prima di installare le toolchain pesanti;
- si rifiuta di eseguirsi se manca uno qualsiasi dei quattro segreti di firma (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) e verifica il keystore decodificato rispetto all'impronta del certificato fissata (`keystore/release-cert.sha256`) prima della compilazione;
- esegue `:app:lintDebug`, compila `assembleRelease` e `bundleRelease` in invocazioni separate ed esegue `:app:checkNativeAlignment`;
- verifica l'APK impacchettato con `zipalign -c -P 16 -v 4` (il requisito di 16 KB di Android 17), `apksigner verify --print-certs`, rifiuto della chiave di debug, `verify_signing_identity.py` e `verify_artifact_notices.py --kind apk`;
- verifica l'AAB impacchettato con `jarsigner -verify -certs` (ispezionando lo stdout perché `jarsigner -verify` restituisce `0` sui bundle non firmati), `keytool -printcert -jarfile`, rifiuto della chiave di debug, `verify_signing_identity.py` e `verify_artifact_notices.py --kind aab`.

Il caricamento degli artefatti e `Create Release` vengono eseguiti solo quando vale `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` e tutte le porte sopra sono state superate.

### Controlli che vengono eseguiti su un dispositivo, non nella CI

I test di strumentazione (`:app:assembleDebugAndroidTest`) e la validazione a runtime
su telefoni, tablet, pieghevoli o cuffie Bluetooth reali richiedono un dispositivo
arm64 reale. Sui runner di GitHub Actions non è disponibile alcun dispositivo o
emulatore arm64, quindi i test di strumentazione vengono compilati nella CI invece di
essere eseguiti lì, e ogni release viene esercitata su un telefono fisico prima di
lasciare lo stato di pre-release.

Il percorso di firma del workflow di release viene esercitato a ogni tag `v*`: gli
artefatti pubblicati vengono compilati e firmati nella CI con il keystore persistente
del progetto e verificati rispetto all'impronta del certificato fissata. Una
compilazione locale non ha accesso a quelle credenziali, quindi ciò che viene
verificato in locale è il comportamento in caso di errore: senza credenziali il
risultato è non firmato e non pubblicabile, e un artefatto firmato con la chiave di
debug del repository viene rifiutato.

---

## Note sulla consegna dei modelli

Il modello vocale è un asset di dati con licenza separata, quindi non viene mai impacchettato:

- né l'**APK di release** né l'**AAB di release** contengono un GGUF, e non esiste
  nemmeno un asset pack di Play Asset Delivery;
- al primo avvio l'app offre i download verificati consigliati per il dispositivo
  (Nemotron 3.5 o Parakeet V3), e la schermata dei modelli scarica dall'interno
  dell'app ciascuno dei nove modelli del catalogo — ognuno fissato per revisione e
  verificato tramite SHA-256 —, così un diverso compromesso tra precisione e
  dimensione non richiede una nuova compilazione dell'app;
- l'elenco dei modelli importa anche qualsiasi altro `.gguf` portato dall'utente.

`MODEL_LICENSE.md`, `MODEL_NOTICE.md` e `licenses/OpenMDW-1.1.txt` viaggiano comunque
in entrambi gli artefatti (`assets/…` nell'APK, `base/assets/…` nell'AAB), e
`scripts/check_license_docs.py` fallisce se viene reintrodotto un modello incluso.

---

## Limitazioni note

- **Restrizione di architettura hardware:** l'applicazione funziona solo su hardware ARM a 64 bit (`arm64-v8a`) con supporto ARMv8.2 dotprod/fp16. Non funziona su emulatori o dispositivi x86 o x86_64.
- **Inserimento tramite accessibilità:** l'inserimento diretto del testo tramite la bolla flottante si basa sul framework di accessibilità di Android. I campi di testo non standard o basati sul web che non espongono nodi di accessibilità modificabili possono richiedere l'incollaggio manuale dagli appunti.

---

## Attribuzione

### Progetto a monte

Questo repository è un fork indipendente di [Offline Voice Input](https://github.com/notune/android_transcribe_app) (`notune/android_transcribe_app`), creato originariamente da Noah Mühl e basato sulla release a monte [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28).

Gli ampliamenti e le modifiche architetturali successivi in questo fork — tra cui l'instradamento audio multi-dispositivo, la bolla di dettatura flottante, la post-elaborazione remota opzionale del testo e le integrazioni su più superfici — sono stati sviluppati in modo indipendente e non sono associati all'autore originale del progetto a monte.

Il codice proprio di questo fork — e l'opera combinata — è distribuito esclusivamente sotto la GNU General Public License v3.0 (GPL-3.0-only). Le parti derivate dal progetto a monte restano sotto licenza MIT, conservata alla lettera in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt).

### Adattamenti da Handy

Due fasi della catena di dettatura sono adattamenti di [Handy](https://github.com/cjpais/Handy) (Handy Computer, licenza MIT): la correzione deterministica per prossimità delle parole personalizzate (`crates/aura-core/src/proximity.rs`, adattata da `apply_custom_words` di Handy, inclusa la sua ponderazione Soundex) e la pulizia deterministica di intercalari e ripetizioni (`crates/aura-core/src/cleanup.rs`, adattata da `audio_toolkit/text.rs` di Handy). Il testo della licenza MIT di Handy è incluso in [licenses/handy-MIT.txt](licenses/handy-MIT.txt) e in ogni APK/AAB in `assets/licenses/handy-MIT.txt`. Vedi il §1 di [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Crediti di terze parti

- **Architettura del modello vocale:** [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) di NVIDIA, quantizzato in GGUF (Q4_K_M) da [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) (termini del modello: OpenMDW-1.1; vedi [MODEL_LICENSE.md](MODEL_LICENSE.md)). Il catalogo offre anche [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) e altri sette modelli scaricabili, ciascuno con i propri termini (vedi [MODEL_LICENSE.md](MODEL_LICENSE.md)).
- **Kernel di inferenza:** [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) e [ggml](https://github.com/ggerganov/ggml) di CJ Pais e Georgi Gerganov.
- **Acquisizione audio:** [cpal](https://github.com/RustAudio/cpal) (Cross-Platform Audio Library).
