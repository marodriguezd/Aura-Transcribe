# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#anforderungen--kompatibilität)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Der Quellcode der Anwendung steht ausschließlich unter der GNU General Public License v3.0 (GPL-3.0-only). Aura ist ein Fork eines MIT-lizenzierten Upstream-Projekts: Die aus dem Upstream übernommenen Teile bleiben unter der MIT-Lizenz, deren Text und Copyright in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt) erhalten sind. Komponenten von Dritten behalten ihre eigenen Bedingungen, und die Sprachmodelle, die die App herunterlädt, sind **nicht** GPL: Nemotron wird unter der OpenMDW License Agreement 1.1 (OpenMDW-1.1) vertrieben und Parakeet unter eigenen Creative-Commons-Bedingungen. Siehe [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) und [MODEL_LICENSE.md](MODEL_LICENSE.md).

Aura Transcribe ist eine Sprache-zu-Text-Anwendung und ein Spracheingabedienst für Android, die vollständig auf dem Gerät läuft. Mit Rust, ARM-NEON-SIMD-Optimierungen und GGML-Inferenzkernen erkennt sie Sprache lokal auf der CPU des Geräts, ohne dass eine aktive Netzwerkverbindung erforderlich ist.

Die Anwendung funktioniert an mehreren Integrationspunkten von Android: Spracheingabe über Standardtastaturen, eine eigene Eingabemethode (IME), eine schwebende Diktierblase, Live-Untertitel für den Systemton und die Offline-Transkription von Audiodateien.

[English](README.md) · [Español](README_ES.md) · **Deutsch** · [Français](README_FR.md) · [Italiano](README_IT.md) · [中文](README_ZH.md)

## Herunterladen

Laden Sie die APK von der [Releases-Seite](https://github.com/marodriguezd/Aura-Transcribe/releases) herunter und installieren Sie sie auf einem arm64-Android-Gerät (Android 8.0 oder neuer; siehe [Anforderungen & Kompatibilität](#anforderungen--kompatibilität)). Es ist kein Sprachmodell enthalten: Beim ersten Start bietet die App das für Ihr Telefon empfohlene Modellpaket an, lädt es aus ihrem festgelegten Katalog herunter und prüft vor der Installation seine SHA-256. Von dort aus können Sie über die Sprachtastatur, die schwebende Blase oder das Popup diktieren, und alles läuft auf dem Gerät. Was sich in jeder Version geändert hat, steht in [CHANGELOG.md](CHANGELOG.md).

## Screenshots

| Start | Aufnahme | Live-Untertitel |
| --- | --- | --- |
| ![Startbildschirm](.screenshots/screenshot_home.png) | ![Aufnahmebildschirm](.screenshots/screenshot_recording.png) | ![Live-Untertitel](.screenshots/screenshot_subtitles.png) |
| Sprachmodelle | | |
| ![Sprachmodelle-Bildschirm](.screenshots/screenshot_models.png) | | |

**Inhalt**

- [Hauptfunktionen](#hauptfunktionen)
- [Datenschutz und Verarbeitungsverhalten](#datenschutz-und-verarbeitungsverhalten)
- [Anforderungen & Kompatibilität](#anforderungen--kompatibilität)
- [Grundlegende Verwendung](#grundlegende-verwendung)
- [Tastatur-Interoperabilität](#tastatur-interoperabilität)
- [Aus dem Quellcode bauen](#aus-dem-quellcode-bauen)
- [Continuous Integration und Release-Veröffentlichung](#continuous-integration-und-release-veröffentlichung)
- [Hinweise zur Modellbereitstellung](#hinweise-zur-modellbereitstellung)
- [Bekannte Einschränkungen](#bekannte-einschränkungen)
- [Quellenangaben](#quellenangaben)

---

## Hauptfunktionen

- **Spracherkennung auf dem Gerät:** Die Transkription läuft zu 100 % lokal auf quantisierten GGUF-Modellen. Es ist kein Modell enthalten: Die App lädt das von Ihnen gewählte aus einem festgelegten Katalog mit neun Modellen herunter — [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) für Live-Diktate im Streaming, Parakeet V3, Whisper, Qwen3-ASR, Cohere und weitere — und prüft vor der Installation die SHA-256 jeder Datei. Audioaufnahmen verlassen Ihr Gerät nie; die einzige Ausnahme, die Sie selbst aktivieren müssen, ist die Cloud-Transkription von Audiodateien (siehe *Datenschutz und Verarbeitungsverhalten*).
- **Systemweite Spracheingabe:** Antwortet auf Androids `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` und stellt damit ein Diktierpanel als Bottom Sheet in kompatiblen Tastaturen (etwa Microsoft SwiftKey) und in Spracheingabefeldern von Browsern bereit.
- **Eigene Eingabemethode (IME):** Enthält eine eigenständige Sprachtastatur, um mit einem Tippen in jeder App über den üblichen Wechsel der Eingabemethode zu diktieren.
- **Spracherkennungsdienst:** Implementiert die `SpeechRecognizer`-Dienst-API des Systems für Integrationen mit Tastaturen und Apps von Dritten.
- **Schwebende Diktierblase:** Stellt ein ziehbares Mikrofon-Overlay (`SYSTEM_ALERT_WINDOW`) bereit, um von jedem Bildschirm aus zu diktieren. Wenn aktiviert, fügt ein optionaler Bedienungshilfendienst (`FloatingDictationAccessibilityService`) den transkribierten Text direkt in das fokussierte Feld der aktiven Anwendung ein. Wird der Bedienungshilfenzugriff nicht gewährt, wird der Text stattdessen in die Zwischenablage kopiert.
- **Live-Untertitel in Echtzeit:** Untertitelt interne Audiostreams des Geräts (Podcasts, Medienwiedergabe, Videoanrufe) lokal über die MediaProjection-API des Systems, mit optionaler Übersetzung der fertigen Untertitel. Die Übersetzung läuft auf dem Gerät mit Google ML Kit (ein proprietäres Google-SDK; siehe THIRD_PARTY_NOTICES.md): Das Sprachpaket für das gewählte Paar wird beim ersten Bedarf über Google Play Services heruntergeladen und funktioniert danach offline; ohne es bleiben die Untertitel einfach in der Originalsprache.
- **Transkription von Audiodateien:** Transkribiert zuvor aufgenommene Audiodateien direkt auf dem Gerät, mit einer optionalen Cloud-Engine mit eigenem Schlüssel (OpenAI, Groq, Gemini oder ein eigener OpenAI-kompatibler Endpunkt), die bei jedem Fehler auf die Transkription auf dem Gerät zurückfällt.
- **Audio-Routing über mehrere Geräte:** Erkennt und leitet Audio von internen Mikrofonen, USB-Audioschnittstellen und Bluetooth-Headsets (SCO und BLE Audio) dynamisch, mit automatischem Wechsel und manuellen Übersteuerungen.
- **Sprachabdeckung:**
  - **Benutzeroberfläche:** Verfügbar in 6 Sprachen (Englisch als Basis, Spanisch, Deutsch, Französisch, Italienisch und vereinfachtes Chinesisch).
  - **Spracherkennung:** Das Nemotron-Streaming-Modell unterstützt nativ 40 Sprach-Locales mit automatischer Erkennung im Streaming; 33 regionale Locales lassen sich direkt in der Sprachauswahl wählen. Zusätzlich vom Nutzer importierte GGUF-Modelle (z. B. Whisper) können bis zu 99 Sprachen unterstützen.
- **Optionale Textnachbearbeitung:** Konfigurierbares Formatieren und Bereinigen mit einem heruntergeladenen Sprachmodell auf dem Gerät oder externen OpenAI-kompatiblen API-Anbietern (OpenAI, Groq, Gemini, Anthropic, DeepSeek, Cerebras, OpenRouter, Mistral, Together, Ollama oder ein eigener Endpunkt), gesteuert über einen eingebauten Prompt und Ihre eigenen benannten Prompts, die Sie erstellen und löschen können.

---

## Datenschutz und Verarbeitungsverhalten

- **Spracherkennung ist zu 100 % lokal:** Die gesamte Inferenz des akustischen Modells, die Audioverarbeitung und die Transkription laufen standardmäßig vollständig auf Ihrem Gerät. Mikrofoneingaben werden niemals auf entfernte Server hochgeladen; Audiodateien werden nur hochgeladen, wenn Sie die unten beschriebene optionale Cloud-Transkription ausdrücklich aktivieren.
- **Optionale entfernte Textnachbearbeitung:** Die KI-Nachbearbeitung ist **standardmäßig deaktiviert**. Wenn Sie einen externen API-Anbieter aktivieren (etwa Groq oder OpenAI), wird nur der erkannte **Text** (niemals Audio) an Ihren konfigurierten Endpunkt übertragen (HTTPS für entfernte Anbieter; HTTP im Klartext ist nur zum Loopback localhost/127.0.0.1 für einen lokalen Ollama-Server erlaubt). API-Schlüssel werden lokal im privaten Speicher der Anwendung abgelegt.
- **Optionale Cloud-Transkription von Audiodateien:** Die Oberfläche zur Dateitranskription kann optional einen Cloud-Sprachanbieter mit Ihrem eigenen API-Schlüssel nutzen (OpenAI, Groq, Gemini oder ein eigener OpenAI-kompatibler Endpunkt). Sie ist **standardmäßig aus** — das Modell auf dem Gerät ist die Standard-Engine — und wenn sie aktiviert ist, wird das Audio der von Ihnen transkribierten Dateien an den konfigurierten Anbieter gesendet. Jeder Fehler fällt auf die Transkription auf dem Gerät zurück, und der Ergebnisbildschirm weist darauf hin. Oberflächen für Live-Diktate nutzen die Cloud-Engine nie.
- **Offline-Modus:** Bei deaktivierter Nachbearbeitung wird kein Text über das Netzwerk gesendet.
- **Telemetrie und Protokollierung in Releases:** In Release-Builds wird die Protokollierung von rohem Transkriptionstext und sensiblen Fehlerdetails entfernt.

---

## Anforderungen & Kompatibilität

### Unterstützte Android-Geräte
- **Betriebssystem:** Android 8.0 (API 26) bis Android 17 (API 37).
- **Ziel-ABI:** ausschließlich `arm64-v8a`, ausgerichtet auf 16-KB-Speicherseiten.
- **Prozessoranforderungen:** ARMv8.2-A-CPU mit den Vektorerweiterungen `dotprod` und `fp16`. Geräte mit 32-Bit-ARM-Prozessoren oder x86/x86_64-Architekturen werden nicht unterstützt.

### Build-Toolchain
- **JDK:** 17 (LTS)
- **Android SDK:** Plattform `android-37` (Android 17)
- **Android NDK:** `28.2.13676358`
- **Rust-Toolchain:** Rust stable (Edition 2021) mit dem Ziel `aarch64-linux-android`
- **cargo-ndk:** `4.1.2` (die von der CI festgelegte Version; `cargo install cargo-ndk --version 4.1.2`)
- **CMake & Ninja:** Für native Build-Abhängigkeiten erforderlich

Cross-Kompilierung wird auf den Hosts `linux-x86_64`, `linux-aarch64`, `darwin-x86_64`, `darwin-arm64` (Apple Silicon) und Windows unterstützt.

---

## Grundlegende Verwendung

### 1. Popup zur Spracheingabe
1. Öffnen Sie Aura Transcribe und erteilen Sie die Mikrofonberechtigung.
2. Tippen Sie in einer beliebigen Anwendung auf die Mikrofontaste einer kompatiblen Tastatur oder in einem Spracheingabefeld.
3. Das Bottom-Sheet-Panel transkribiert die Sprache in Echtzeit und fügt den fertigen Text am Ende ein.

### 2. Eigene Sprachtastatur (IME)
1. Aktivieren Sie Aura Transcribe in **Android-Einstellungen → System → Sprachen & Eingabe → Bildschirmtastaturen**.
2. Wechseln Sie mit der Globus-/Wechseltaste Ihrer aktiven Tastatur zu Aura Transcribe.
3. Tippen Sie auf die Aufnahmefläche und sprechen Sie; der transkribierte Text wird direkt in das aktive Textfeld übernommen.

### 3. Schwebende Diktierblase
1. Starten Sie die Blase vom Startbildschirm und erteilen Sie die Systemberechtigung zum Überlagern (`SYSTEM_ALERT_WINDOW`).
2. Tippen Sie auf die schwebende Mikrofonblase, um das Diktat zu starten und zu stoppen.
3. Um das direkte Einfügen von Text in aktive Eingaben anderer Apps zu aktivieren, schalten Sie den optionalen Bedienungshilfendienst unter **Android-Einstellungen → Bedienungshilfen** ein. Die Anwendung zeigt eine erläuternde Offenlegung, bevor sie zu den Systemeinstellungen führt. Ist er deaktiviert, wird der transkribierte Text stattdessen in die Zwischenablage kopiert.

### 4. Live-Untertitel
1. Tippen Sie auf dem Startbildschirm auf **Live-Untertitel starten**.
2. Bestätigen Sie die übliche MediaProjection-Abfrage von Android (*„Aufnahme oder Übertragung starten?“*), um mit der Untertitelung des internen Geräteaudios zu beginnen.

---

## Tastatur-Interoperabilität

| Tastatur-Anwendung | Kompatibilitätsmodus | Hinweise |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | Spracheingabe-Popup | Öffnet das Bottom-Sheet-Panel direkt. *(Deaktivieren Sie „Multimodale Spracheingabe“ in den Rich-Input-Einstellungen von SwiftKey)* |
| **AnySoftKeyboard** | Spracheingabe-Popup | Die Mikrofontaste öffnet das Bottom-Sheet-Panel. |
| **HeliBoard / FlorisBoard** | IME-Wechsel | Die Mikrofontaste wechselt direkt zur Sprachtastatur von Aura Transcribe. |
| **FUTO Keyboard** | IME-Wechsel | Wechseln Sie über die Globus-/Eingabewechseltaste zu Aura Transcribe. |
| **Fossify / OpenBoard** | IME-Wechsel | Wechselt zur Sprachtastatur von Aura Transcribe. |
| **Gboard** | System-IME-Wechsel | Die Mikrofontaste von Gboard ist an die Google-Sprachdienste gebunden; wechseln Sie über den System-Tastaturwechsler zu Aura Transcribe. |

---

## Aus dem Quellcode bauen

### 1. Repository klonen
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. Kein Modell herunterzuladen
Weder die APK noch die AAB enthält das Sprachmodell, daher braucht ein Build keinen
Modell-Download, und beide Artefakte bleiben klein. Die App importiert beim ersten
Start ein `.gguf` aus ihrer Modellliste (oder lädt eines herunter); siehe
[Hinweise zur Modellbereitstellung](#hinweise-zur-modellbereitstellung).

### 3. Native Rust-Bibliotheken bauen
Kompilieren Sie die native `cdylib` und die JNI-Bindings für `arm64-v8a`:
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*(Hinweis: `./gradlew assembleDebug` ruft dies automatisch auf, wenn die `.so`-Bibliothek fehlt.)*

### 4. Debug-APK assemblieren
```bash
./gradlew assembleDebug
```
Die fertige APK wird unter `app/build/outputs/apk/debug/app-debug.apk` erzeugt.

### 5. Verifikations-Gates ausführen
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

`verifyNativeBuildDecision` und `verifyNativeAlignmentGate` üben die Regeln zur
Auswahl nativer Tasks und zur Ausrichtung an synthetischen Eingaben, daher brauchen
sie weder einen nativen Build noch das Android SDK.

### 6. Release-Artefakte bauen
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> Ohne einen autorisierten `release.keystore` (sowie `STORE_PASS`, `KEY_ALIAS` und
> `KEY_PASS`) gelingt `assembleRelease`, erzeugt aber eine **unsignierte**
> `app-release-unsigned.apk`, die kein verteilbares Release ist. Ist ein Keystore
> vorhanden, aber eine der drei Zugangsdaten fehlt, schlägt der Build sofort fehl,
> statt auf einen Debug- oder Standardschlüssel zurückzufallen.

---

## Continuous Integration und Release-Veröffentlichung

| Workflow | Auslöser | Erzeugt | Veröffentlicht |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | Push auf `main`/`feat/**`, jeder Pull Request, manuell | Debug-APK, signiert mit dem Debug-Schlüssel des Repositorys | Ein Workflow-Artefakt bei jedem Lauf; die APK wird nur bei Pushes und manuellen Läufen an den Telegram-Bot gesendet — Pull Requests erhalten die Gates und das Artefakt, nie eine Benachrichtigung |
| [`android_release.yml`](.github/workflows/android_release.yml) | Tag `v*`, manueller Dispatch (`validation_only: true` als Standard) | Signierte **APK und AAB** des Releases | Ein GitHub Release mit beiden Dateien bei `v*`-Tags (außer wenn `validation_only` wahr ist), und erst, nachdem jedes Gate bestanden ist |

### Modellbereitstellung

Kein Artefakt enthält das Sprachmodell: Die App lädt Modelle in der App aus ihrem
festgelegten Katalog mit neun Modellen herunter, und die Modellliste importiert auch
jedes andere `.gguf`, das der Nutzer mitbringt. Die vollständige Begründung und die
Bedingungen, die in beiden Artefakten mitreisen, stehen in den
[Hinweisen zur Modellbereitstellung](#hinweise-zur-modellbereitstellung).

### Prüfungen, die die CI automatisch durchsetzt

Bei jedem Push auf `main`/`feat/**` und bei jedem Pull Request führt der Debug-Workflow
`cargo fmt --all -- --check`, `cargo test --workspace`, die reinen Python-Gates und
Selbsttests (`check_license_docs.py`, `check_release_workflow.py`,
`report_cargo_licenses.py`, `check_translations.py`, `send_telegram.py`,
`verify_artifact_notices.py`, `check_jni_parity.py`,
`check_release_notes.py`, `verify_signing_identity.py`, `check_repo_hygiene.py`),
`:app:testDebugUnitTest`, `:app:verifyNativeAlignmentGate`,
`:app:verifyNativeBuildDecision`,
`:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:lintDebug` und
`:app:checkNativeAlignment` aus. Jeder Schritt, der durch `tee` leitet, setzt
`set -e -o pipefail`, damit ein Filter ein rotes Gate nicht grün färben kann.

Der Release-Workflow führt zuerst dieselben Validierungs-Gates aus und dann in `build-release`:

- extrahiert `versionName` aus `app/build.gradle.kts` und prüft jede `v*`-Tag-Referenz vor der Installation schwerer Toolchains gegen `v${VERSION_NAME}`;
- verweigert den Lauf, wenn eines der vier Signatur-Geheimnisse (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) fehlt, und prüft den dekodierten Keystore vor dem Build gegen den festgelegten Zertifikatsfingerabdruck (`keystore/release-cert.sha256`);
- führt `:app:lintDebug` aus, baut `assembleRelease` und `bundleRelease` in getrennten Aufrufen und führt `:app:checkNativeAlignment` aus;
- prüft die verpackte APK mit `zipalign -c -P 16 -v 4` (die 16-KB-Anforderung von Android 17), `apksigner verify --print-certs`, Ablehnung des Debug-Schlüssels, `verify_signing_identity.py` und `verify_artifact_notices.py --kind apk`;
- prüft das verpackte AAB mit `jarsigner -verify -certs` (unter Auswertung der Standardausgabe, weil `jarsigner -verify` bei unsignierten Bundles `0` zurückgibt), `keytool -printcert -jarfile`, Ablehnung des Debug-Schlüssels, `verify_signing_identity.py` und `verify_artifact_notices.py --kind aab`.

Artefakt-Upload und `Create Release` laufen nur, wenn `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` gilt und jedes Gate oben bestanden ist.

### Prüfungen, die auf einem Gerät laufen, nicht in der CI

Instrumentierungstests (`:app:assembleDebugAndroidTest`) und die Laufzeitvalidierung auf
echten Telefonen, Tablets, Foldables oder Bluetooth-Headsets erfordern ein echtes
arm64-Gerät. Auf GitHub-Actions-Runnern ist kein arm64-Gerät oder -Emulator verfügbar,
daher werden Instrumentierungstests in der CI kompiliert statt ausgeführt, und jedes
Release wird auf einem physischen Telefon erprobt, bevor es den Pre-Release-Status
verlässt.

Der Signaturpfad des Release-Workflows wird bei jedem `v*`-Tag durchlaufen: Die
veröffentlichten Artefakte werden in der CI mit dem persistenten Keystore des Projekts
gebaut und signiert und gegen den festgelegten Zertifikatsfingerabdruck geprüft. Ein
lokaler Build hat keinen Zugriff auf diese Zugangsdaten, daher wird lokal das
Fehlerverhalten geprüft: Ohne Zugangsdaten ist das Ergebnis unsigniert und nicht
veröffentlichbar, und ein mit dem Debug-Schlüssel des Repositorys signiertes Artefakt
wird abgelehnt.

---

## Hinweise zur Modellbereitstellung

Das Sprachmodell ist ein Daten-Asset mit eigener Lizenz und wird daher nie mitverpackt:

- weder die **Release-APK** noch die **Release-AAB** enthält ein GGUF, und es gibt
  auch kein Play-Asset-Delivery-Asset-Pack;
- beim ersten Start bietet die App die für das Gerät empfohlenen, geprüften Downloads
  an (Nemotron 3.5 oder Parakeet V3), und der Modellbildschirm lädt jedes der neun
  Katalogmodelle in der App herunter — jedes per Revision festgelegt und per SHA-256
  geprüft —, sodass ein anderer Kompromiss zwischen Genauigkeit und Größe keinen
  neuen Build der App braucht;
- die Modellliste importiert auch jedes andere `.gguf`, das der Nutzer mitbringt.

`MODEL_LICENSE.md`, `MODEL_NOTICE.md` und `licenses/OpenMDW-1.1.txt` reisen weiterhin
in beiden Artefakten mit (`assets/…` in der APK, `base/assets/…` in der AAB), und
`scripts/check_license_docs.py` schlägt fehl, wenn ein gebündeltes Modell wieder
eingeführt wird.

---

## Bekannte Einschränkungen

- **Einschränkung der Hardware-Architektur:** Die Anwendung läuft nur auf 64-Bit-ARM-Hardware (`arm64-v8a`) mit ARMv8.2-dotprod/fp16-Unterstützung. Sie läuft nicht auf x86- oder x86_64-Emulatoren oder -Geräten.
- **Einfügen per Bedienungshilfe:** Das direkte Einfügen von Text über die schwebende Blase stützt sich auf das Bedienungshilfen-Framework von Android. Nicht standardisierte oder webbasierte Textfelder, die keine editierbaren Bedienungshilfen-Knoten bereitstellen, erfordern möglicherweise das manuelle Einfügen aus der Zwischenablage.

---

## Quellenangaben

### Upstream-Projekt

Dieses Repository ist ein unabhängiger Fork von [Offline Voice Input](https://github.com/notune/android_transcribe_app) (`notune/android_transcribe_app`), ursprünglich erstellt von Noah Mühl und basierend auf dem Upstream-Release [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28).

Spätere Ergänzungen und Architekturänderungen in diesem Fork — darunter Audio-Routing über mehrere Geräte, die schwebende Diktierblase, die optionale entfernte Textnachbearbeitung und die Integrationen über mehrere Oberflächen — wurden unabhängig entwickelt und stehen in keiner Verbindung zum ursprünglichen Upstream-Autor.

Der eigene Code dieses Forks — und das kombinierte Werk — wird ausschließlich unter der GNU General Public License v3.0 (GPL-3.0-only) vertrieben. Die aus dem Upstream übernommenen Teile bleiben unter der MIT-Lizenz, die wörtlich in [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt) erhalten ist.

### Portierungen aus Handy

Zwei Stufen der Diktier-Pipeline sind Portierungen aus [Handy](https://github.com/cjpais/Handy) (Handy Computer, MIT-Lizenz): die deterministische Näherungskorrektur für benutzerdefinierte Wörter (`crates/aura-core/src/proximity.rs`, portiert aus Handys `apply_custom_words`, einschließlich seiner Soundex-Gewichtung) und die deterministische Bereinigung von Füllwörtern und Wiederholungen (`crates/aura-core/src/cleanup.rs`, portiert aus Handys `audio_toolkit/text.rs`). Handys MIT-Lizenztext liegt in [licenses/handy-MIT.txt](licenses/handy-MIT.txt) und in jeder APK/AAB unter `assets/licenses/handy-MIT.txt` bei. Siehe [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) §1.

### Credits von Dritten

- **Architektur des Sprachmodells:** [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) von NVIDIA, quantisiert zu GGUF (Q4_K_M) von [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) (Modellbedingungen: OpenMDW-1.1; siehe [MODEL_LICENSE.md](MODEL_LICENSE.md)). Der Katalog bietet außerdem [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) und sieben weitere herunterladbare Modelle, jedes unter eigenen Bedingungen (siehe [MODEL_LICENSE.md](MODEL_LICENSE.md)).
- **Inferenzkerne:** [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) und [ggml](https://github.com/ggerganov/ggml) von CJ Pais und Georgi Gerganov.
- **Audioaufnahme:** [cpal](https://github.com/RustAudio/cpal) (Cross-Platform Audio Library).
