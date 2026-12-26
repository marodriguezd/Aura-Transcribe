# Aura Transcribe

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-blue.svg)](https://developer.android.com)
[![Architecture](https://img.shields.io/badge/ABI-arm64--v8a-orange.svg)](#prérequis--compatibilité)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Le code source de l'application est distribué sous la GNU General Public License v3.0 uniquement (GPL-3.0-only). Aura est un fork d'un projet amont sous licence MIT : les parties dérivées de ce projet restent sous licence MIT, dont le texte et le copyright sont conservés dans [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt). Les composants tiers conservent leurs propres conditions, et les modèles vocaux que l'application télécharge ne sont **pas** GPL : Nemotron est distribué sous la OpenMDW License Agreement 1.1 (OpenMDW-1.1) et Parakeet sous ses propres conditions Creative Commons. Voir [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) et [MODEL_LICENSE.md](MODEL_LICENSE.md).

Aura Transcribe est une application de reconnaissance vocale et un service de saisie vocale pour Android qui fonctionnent sur l'appareil. Grâce à Rust, aux optimisations ARM NEON SIMD et aux noyaux d'inférence GGML, elle reconnaît la parole localement sur le processeur de l'appareil, sans connexion réseau active.

L'application fonctionne sur plusieurs points d'intégration d'Android : dictée vocale dans les claviers standard, un éditeur de méthode de saisie (IME) dédié, une bulle de dictée flottante, des sous-titres en direct pour l'audio du système et la transcription de fichiers audio hors ligne.

[English](README.md) · [Español](README_ES.md) · [Deutsch](README_DE.md) · **Français** · [Italiano](README_IT.md) · [中文](README_ZH.md)

## Téléchargement

Récupérez l'APK depuis la [page des releases](https://github.com/marodriguezd/Aura-Transcribe/releases) et installez-le sur un appareil Android arm64 (Android 8.0 ou plus récent ; voir [Prérequis & compatibilité](#prérequis--compatibilité)). Aucun modèle vocal n'est inclus : au premier lancement, l'application propose le pack de modèles recommandé pour votre téléphone, le télécharge depuis son catalogue épinglé et vérifie son SHA-256 avant de l'installer. Vous pouvez ensuite dicter depuis le clavier vocal, la bulle flottante ou la fenêtre surgissante, et tout s'exécute sur l'appareil. Les changements de chaque version figurent dans [CHANGELOG.md](CHANGELOG.md).

## Captures d'écran

| Accueil | Enregistrement | Sous-titres en direct |
| --- | --- | --- |
| ![Écran d'accueil](.screenshots/screenshot_home.png) | ![Écran d'enregistrement](.screenshots/screenshot_recording.png) | ![Sous-titres en direct](.screenshots/screenshot_subtitles.png) |
| Modèles vocaux | | |
| ![Écran des modèles vocaux](.screenshots/screenshot_models.png) | | |

**Sommaire**

- [Fonctionnalités principales](#fonctionnalités-principales)
- [Confidentialité et comportement de traitement](#confidentialité-et-comportement-de-traitement)
- [Prérequis & compatibilité](#prérequis--compatibilité)
- [Utilisation de base](#utilisation-de-base)
- [Interopérabilité des claviers](#interopérabilité-des-claviers)
- [Compiler depuis les sources](#compiler-depuis-les-sources)
- [Intégration continue et publication des versions](#intégration-continue-et-publication-des-versions)
- [Notes sur la livraison des modèles](#notes-sur-la-livraison-des-modèles)
- [Limitations connues](#limitations-connues)
- [Attribution](#attribution)

---

## Fonctionnalités principales

- **Reconnaissance vocale sur l'appareil :** la transcription s'exécute à 100 % en local sur des modèles GGUF quantifiés. Aucun modèle n'est inclus : l'application télécharge celui que vous choisissez dans un catalogue épinglé de neuf modèles — [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) pour la dictée en streaming en direct, Parakeet V3, Whisper, Qwen3-ASR, Cohere et d'autres — en vérifiant le SHA-256 de chaque fichier avant de l'installer. Les enregistrements audio ne quittent jamais votre appareil ; la seule exception, à activer explicitement, est la transcription cloud des fichiers audio (voir *Confidentialité et comportement de traitement*).
- **Saisie vocale à l'échelle du système :** répond à `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` d'Android pour fournir un panneau de dictée en bas d'écran dans les claviers compatibles (comme Microsoft SwiftKey) et dans les champs vocaux des navigateurs.
- **Éditeur de méthode de saisie (IME) dédié :** inclut un clavier vocal autonome pour dicter d'une seule touche dans toutes les applications via le changement de méthode de saisie standard.
- **Service de reconnaissance vocale :** implémente l'API du service `SpeechRecognizer` du système pour les intégrations avec des claviers et des applications tiers.
- **Bulle de dictée flottante :** fournit un microphone flottant déplaçable (`SYSTEM_ALERT_WINDOW`) pour dicter depuis n'importe quel écran. Lorsqu'il est activé, un service d'accessibilité optionnel (`FloatingDictationAccessibilityService`) insère le texte transcrit directement dans le champ focalisé de l'application active. Si l'accès d'accessibilité n'est pas accordé, le texte est copié dans le presse-papiers.
- **Sous-titres en direct en temps réel :** sous-titre les flux audio internes de l'appareil (podcasts, lecture multimédia, appels vidéo) en local via l'API MediaProjection du système, avec traduction optionnelle des sous-titres finalisés. La traduction s'exécute sur l'appareil avec Google ML Kit (un SDK propriétaire de Google ; voir THIRD_PARTY_NOTICES.md) : le pack de langue de la paire choisie se télécharge via Google Play Services la première fois qu'il est nécessaire et fonctionne ensuite hors ligne ; sans lui, les sous-titres restent simplement dans la langue d'origine.
- **Transcription de fichiers audio :** transcrit les fichiers audio préenregistrés directement sur l'appareil, avec un moteur cloud optionnel utilisant votre propre clé (OpenAI, Groq, Gemini ou un point de terminaison personnalisé compatible OpenAI) qui revient à la transcription sur l'appareil en cas d'échec.
- **Routage audio multi-appareils :** détecte et route dynamiquement l'audio des microphones internes, des interfaces audio USB et des casques Bluetooth (SCO et BLE Audio), avec basculement automatique et réglages manuels.
- **Couverture linguistique :**
  - **Interface utilisateur :** disponible en 6 langues (anglais comme base, espagnol, allemand, français, italien et chinois simplifié).
  - **Reconnaissance vocale :** le modèle de streaming Nemotron prend en charge nativement 40 locales linguistiques avec détection automatique en streaming ; 33 locales régionales sont directement sélectionnables dans le sélecteur de langue. Les modèles GGUF supplémentaires importés par l'utilisateur (p. ex. Whisper) peuvent prendre en charge jusqu'à 99 langues.
- **Post-traitement de texte optionnel :** mise en forme et nettoyage configurables à l'aide d'un modèle de langage téléchargé exécuté sur l'appareil ou de fournisseurs d'API externes compatibles OpenAI (OpenAI, Groq, Gemini, Anthropic, DeepSeek, Cerebras, OpenRouter, Mistral, Together, Ollama ou un point de terminaison personnalisé), pilotés par un prompt intégré et par vos propres prompts nommés, que vous pouvez créer et supprimer.

---

## Confidentialité et comportement de traitement

- **La reconnaissance vocale est 100 % locale :** toute l'inférence du modèle acoustique, le traitement audio et la transcription s'exécutent entièrement sur votre appareil par défaut. L'entrée du microphone n'est jamais envoyée vers des serveurs distants ; les fichiers audio ne sont envoyés que si vous activez explicitement le moteur optionnel de transcription cloud décrit ci-dessous.
- **Post-traitement de texte distant optionnel :** le post-traitement par IA est **désactivé par défaut**. Si vous choisissez d'activer un fournisseur d'API externe (comme Groq ou OpenAI), seul le **texte** reconnu (jamais l'audio) est transmis à votre point de terminaison configuré (HTTPS pour les fournisseurs distants ; HTTP en clair autorisé uniquement vers le loopback localhost/127.0.0.1 pour un serveur Ollama local). Les clés d'API sont stockées localement dans le stockage privé de l'application.
- **Transcription cloud optionnelle des fichiers audio :** la surface de transcription de fichiers peut utiliser, en option, un fournisseur vocal cloud avec votre propre clé d'API (OpenAI, Groq, Gemini ou un point de terminaison personnalisé compatible OpenAI). Elle est **désactivée par défaut** — le modèle sur l'appareil est le moteur par défaut — et, lorsqu'elle est activée, l'audio des fichiers que vous transcrivez est envoyé au fournisseur que vous avez configuré. Tout échec revient à la transcription sur l'appareil, et l'écran de résultat le signale. Les surfaces de dictée en direct n'utilisent jamais le moteur cloud.
- **Mode hors ligne :** lorsque le post-traitement est désactivé, aucun texte n'est envoyé sur le réseau.
- **Télémétrie et journalisation des builds de release :** dans les builds de release, la journalisation du texte de transcription brut et des détails d'erreur sensibles est supprimée.

---

## Prérequis & compatibilité

### Appareils Android pris en charge
- **Système d'exploitation :** Android 8.0 (API 26) à Android 17 (API 37).
- **ABI cible :** `arm64-v8a` **uniquement**, alignée sur des pages mémoire de 16 Ko.
- **Exigences du processeur :** processeur ARMv8.2-A avec les extensions vectorielles `dotprod` et `fp16`. Les appareils avec processeurs ARM 32 bits ou architectures x86/x86_64 ne sont pas pris en charge.

### Chaîne d'outils de compilation
- **JDK :** 17 (LTS)
- **Android SDK :** plateforme `android-37` (Android 17)
- **Android NDK :** `28.2.13676358`
- **Chaîne d'outils Rust :** Rust stable (édition 2021) avec la cible `aarch64-linux-android`
- **cargo-ndk :** `4.1.2` (la version épinglée par la CI ; `cargo install cargo-ndk --version 4.1.2`)
- **CMake & Ninja :** requis pour les dépendances de compilation natives

La compilation croisée est prise en charge sur les hôtes `linux-x86_64`, `linux-aarch64`, `darwin-x86_64`, `darwin-arm64` (Apple Silicon) et Windows.

---

## Utilisation de base

### 1. Fenêtre surgissante de dictée vocale
1. Ouvrez Aura Transcribe et accordez l'autorisation du microphone.
2. Dans n'importe quelle application, touchez la touche microphone d'un clavier compatible ou d'un champ de recherche vocale.
3. Le dialogue en bas d'écran transcrira la parole en temps réel et insérera le texte final à la fin.

### 2. Clavier vocal dédié (IME)
1. Activez Aura Transcribe dans **Paramètres Android → Système → Langues et saisie → Claviers à l'écran**.
2. Basculez vers Aura Transcribe avec la touche globe/changement de votre clavier actif.
3. Touchez la surface d'enregistrement pour parler ; le texte transcrit est saisi directement dans le champ de texte actif.

### 3. Bulle de dictée flottante
1. Démarrez la bulle depuis l'écran d'accueil et accordez l'autorisation de superposition du système (`SYSTEM_ALERT_WINDOW`).
2. Touchez la bulle flottante du microphone pour démarrer et arrêter la dictée.
3. Pour activer l'insertion directe de texte dans les champs actifs d'autres applications, activez le service d'accessibilité optionnel dans **Paramètres Android → Accessibilité**. L'application affiche un avis explicatif avant de vous conduire aux paramètres du système. S'il est désactivé, le texte transcrit est copié dans le presse-papiers.

### 4. Sous-titres en direct
1. Touchez **Démarrer les sous-titres en direct** sur l'écran d'accueil.
2. Approuvez l'invite MediaProjection standard d'Android (*« Commencer l'enregistrement ou la diffusion ? »*) pour commencer à sous-titrer l'audio interne de l'appareil.

---

## Interopérabilité des claviers

| Application de clavier | Mode de compatibilité | Notes |
| :--- | :--- | :--- |
| **Microsoft SwiftKey** | Fenêtre surgissante par intent vocal | Ouvre directement le panneau du bas. *(Désactivez « Saisie vocale multimodale » dans les paramètres de saisie enrichie de SwiftKey)* |
| **AnySoftKeyboard** | Fenêtre surgissante par intent vocal | La touche microphone ouvre le panneau du bas. |
| **HeliBoard / FlorisBoard** | Changement d'IME | La touche microphone bascule directement vers le clavier vocal d'Aura Transcribe. |
| **FUTO Keyboard** | Changement d'IME | Basculez vers Aura Transcribe avec la touche globe/changement de saisie. |
| **Fossify / OpenBoard** | Changement d'IME | Bascule vers le clavier vocal d'Aura Transcribe. |
| **Gboard** | Changement d'IME du système | Le bouton microphone de Gboard est verrouillé sur les services vocaux de Google ; basculez vers Aura Transcribe avec le sélecteur de clavier du système. |

---

## Compiler depuis les sources

### 1. Cloner le dépôt
```bash
git clone https://github.com/marodriguezd/Aura-Transcribe.git
cd Aura-Transcribe
```

### 2. Aucun modèle à télécharger
Ni l'APK ni l'AAB ne contiennent le modèle vocal : une compilation n'a donc besoin
d'aucun téléchargement de modèle et les deux artefacts restent petits. Au premier
lancement, l'application importe un `.gguf` depuis sa liste de modèles (ou en
télécharge un) ; voir [Notes sur la livraison des modèles](#notes-sur-la-livraison-des-modèles).

### 3. Compiler les bibliothèques natives Rust
Compilez le `cdylib` natif et les liaisons JNI pour `arm64-v8a` :
```bash
cargo ndk -t arm64-v8a -o app/src/main/jniLibs build --release
```
*(Remarque : `./gradlew assembleDebug` l'invoquera automatiquement si la bibliothèque `.so` est absente.)*

### 4. Assembler l'APK de debug
```bash
./gradlew assembleDebug
```
L'APK produit est généré dans `app/build/outputs/apk/debug/app-debug.apk`.

### 5. Exécuter les portes de vérification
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

`verifyNativeBuildDecision` et `verifyNativeAlignmentGate` exercent les règles de
sélection des tâches natives et d'alignement sur des entrées synthétiques : ils n'ont
donc besoin ni d'une compilation native ni du SDK Android.

### 6. Compiler les artefacts de release
```bash
# Signed release APK
./gradlew assembleRelease

# Signed release App Bundle
./gradlew bundleRelease
```

> [!WARNING]
> Sans un `release.keystore` autorisé (ainsi que `STORE_PASS`, `KEY_ALIAS` et
> `KEY_PASS`), `assembleRelease` réussit mais produit un
> `app-release-unsigned.apk` **non signé**, qui n'est pas une release distribuable.
> Si un keystore est présent mais que l'un des trois identifiants manque, la
> compilation échoue immédiatement au lieu de retomber sur une clé de debug ou par
> défaut.

---

## Intégration continue et publication des versions

| Workflow | Déclencheur | Produit | Publie |
|---|---|---|---|
| [`debug_telegram.yml`](.github/workflows/debug_telegram.yml) | Push sur `main`/`feat/**`, toute pull request, manuel | APK de debug signé avec la clé de debug du dépôt | Un artefact de workflow à chaque exécution ; l'APK n'est envoyé au bot Telegram que lors des pushes et des exécutions manuelles — les pull requests reçoivent les portes et l'artefact, jamais de notification |
| [`android_release.yml`](.github/workflows/android_release.yml) | Tag `v*`, lancement manuel (`validation_only: true` par défaut) | **APK et AAB** de release signés | Un GitHub Release avec les deux fichiers sur les tags `v*` (sauf si `validation_only` est vrai), et seulement après le passage de toutes les portes |

### Livraison des modèles

Aucun artefact ne contient le modèle vocal : l'application télécharge les modèles
dans l'application depuis son catalogue épinglé de neuf modèles, et la liste des
modèles importe aussi tout autre `.gguf` apporté par l'utilisateur. La justification
complète et les conditions qui voyagent dans les deux artefacts figurent dans les
[Notes sur la livraison des modèles](#notes-sur-la-livraison-des-modèles).

### Contrôles que la CI impose automatiquement

À chaque push sur `main`/`feat/**` et à chaque pull request, le workflow de debug
exécute `cargo fmt --all -- --check`, `cargo test --workspace`, les portes et
auto-tests en Python pur (`check_license_docs.py`, `check_release_workflow.py`,
`report_cargo_licenses.py`, `check_translations.py`, `send_telegram.py`,
`verify_artifact_notices.py`, `check_jni_parity.py`,
`check_release_notes.py`, `verify_signing_identity.py`, `check_repo_hygiene.py`),
`:app:testDebugUnitTest`, `:app:verifyNativeAlignmentGate`,
`:app:verifyNativeBuildDecision`,
`:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:app:lintDebug` et
`:app:checkNativeAlignment`. Chaque étape qui passe par `tee` définit
`set -e -o pipefail`, afin qu'un filtre ne puisse pas transformer une porte rouge en verte.

Le workflow de release exécute d'abord les mêmes portes de validation, puis, dans `build-release` :

- extrait `versionName` de `app/build.gradle.kts` et vérifie toute référence de tag `v*` par rapport à `v${VERSION_NAME}` avant d'installer les chaînes d'outils lourdes ;
- refuse de s'exécuter si l'un des quatre secrets de signature (`KEYSTORE_BASE64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`) est absent, et vérifie le keystore décodé par rapport à l'empreinte de certificat épinglée (`keystore/release-cert.sha256`) avant la compilation ;
- exécute `:app:lintDebug`, compile `assembleRelease` et `bundleRelease` dans des invocations séparées et exécute `:app:checkNativeAlignment` ;
- vérifie l'APK empaqueté avec `zipalign -c -P 16 -v 4` (l'exigence de 16 Ko d'Android 17), `apksigner verify --print-certs`, le rejet de la clé de debug, `verify_signing_identity.py` et `verify_artifact_notices.py --kind apk` ;
- vérifie l'AAB empaqueté avec `jarsigner -verify -certs` (en inspectant la sortie standard, car `jarsigner -verify` renvoie `0` sur les bundles non signés), `keytool -printcert -jarfile`, le rejet de la clé de debug, `verify_signing_identity.py` et `verify_artifact_notices.py --kind aab`.

L'envoi des artefacts et `Create Release` ne s'exécutent que lorsque `startsWith(github.ref, 'refs/tags/v') && (github.event_name == 'push' || inputs.validation_only == false)` est vrai et que toutes les portes ci-dessus sont passées.

### Contrôles qui s'exécutent sur un appareil, pas en CI

Les tests d'instrumentation (`:app:assembleDebugAndroidTest`) et la validation à
l'exécution sur de vrais téléphones, tablettes, appareils pliables ou casques
Bluetooth exigent un appareil arm64 réel. Aucun appareil ni émulateur arm64 n'est
disponible sur les runners GitHub Actions : les tests d'instrumentation y sont donc
compilés plutôt qu'exécutés, et chaque release est éprouvée sur un téléphone physique
avant de quitter le statut de pré-release.

Le chemin de signature du workflow de release est exercé à chaque tag `v*` : les
artefacts publiés sont compilés et signés en CI avec le keystore persistant du projet
et vérifiés par rapport à l'empreinte de certificat épinglée. Une compilation locale
n'a pas accès à ces identifiants : ce qui est vérifié en local est donc le comportement
en cas d'échec — sans identifiants, le résultat est non signé et non publiable, et un
artefact signé avec la clé de debug du dépôt est rejeté.

---

## Notes sur la livraison des modèles

Le modèle vocal est un actif de données sous licence distincte : il n'est donc jamais empaqueté :

- ni l'**APK de release** ni l'**AAB de release** ne contiennent de GGUF, et il n'y a
  pas non plus de pack d'actifs Play Asset Delivery ;
- au premier lancement, l'application propose les téléchargements vérifiés recommandés
  pour l'appareil (Nemotron 3.5 ou Parakeet V3), et l'écran des modèles télécharge dans
  l'application chacun des neuf modèles du catalogue — chacun épinglé par révision et
  vérifié par SHA-256 —, de sorte qu'un autre compromis précision/taille ne demande
  pas une nouvelle compilation de l'application ;
- la liste des modèles importe aussi tout autre `.gguf` apporté par l'utilisateur.

`MODEL_LICENSE.md`, `MODEL_NOTICE.md` et `licenses/OpenMDW-1.1.txt` voyagent toujours
dans les deux artefacts (`assets/…` dans l'APK, `base/assets/…` dans l'AAB), et
`scripts/check_license_docs.py` échoue si un modèle empaqueté est réintroduit.

---

## Limitations connues

- **Restriction d'architecture matérielle :** l'application ne fonctionne que sur du matériel ARM 64 bits (`arm64-v8a`) avec prise en charge ARMv8.2 dotprod/fp16. Elle ne fonctionne pas sur les émulateurs ni les appareils x86 ou x86_64.
- **Insertion par accessibilité :** l'insertion directe de texte via la bulle flottante repose sur le framework d'accessibilité d'Android. Les champs de texte non standard ou basés sur le web qui n'exposent pas de nœuds d'accessibilité modifiables peuvent exiger un collage manuel depuis le presse-papiers.

---

## Attribution

### Projet amont

Ce dépôt est un fork indépendant de [Offline Voice Input](https://github.com/notune/android_transcribe_app) (`notune/android_transcribe_app`), créé à l'origine par Noah Mühl et basé sur la release amont [v0.1.18](https://github.com/notune/android_transcribe_app/commit/d95e3a7e5555fa7309975751dc790e2c96387a28).

Les ajouts et changements architecturaux ultérieurs de ce fork — notamment le routage audio multi-appareils, la bulle de dictée flottante, le post-traitement de texte distant optionnel et les intégrations multi-surfaces — ont été développés indépendamment et ne sont pas associés à l'auteur du projet amont d'origine.

Le code propre à ce fork — et l'œuvre combinée — est distribué sous la GNU General Public License v3.0 uniquement (GPL-3.0-only). Les parties dérivées du projet amont restent sous licence MIT, conservée mot pour mot dans [licenses/UPSTREAM-MIT.txt](licenses/UPSTREAM-MIT.txt).

### Adaptations de Handy

Deux étapes de la chaîne de dictée sont des adaptations de [Handy](https://github.com/cjpais/Handy) (Handy Computer, licence MIT) : la correction déterministe de proximité des mots personnalisés (`crates/aura-core/src/proximity.rs`, adaptée de l'`apply_custom_words` de Handy, y compris sa pondération Soundex) et le nettoyage déterministe des mots de remplissage et des répétitions (`crates/aura-core/src/cleanup.rs`, adapté de l'`audio_toolkit/text.rs` de Handy). Le texte de la licence MIT de Handy est fourni dans [licenses/handy-MIT.txt](licenses/handy-MIT.txt) et dans chaque APK/AAB sous `assets/licenses/handy-MIT.txt`. Voir le §1 de [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Crédits tiers

- **Architecture du modèle vocal :** [Nemotron 3.5 ASR Streaming 0.6B](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) de NVIDIA, quantifié en GGUF (Q4_K_M) par [handy-computer](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) (conditions du modèle : OpenMDW-1.1 ; voir [MODEL_LICENSE.md](MODEL_LICENSE.md)). Le catalogue propose aussi [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) et sept autres modèles téléchargeables, chacun sous ses propres conditions (voir [MODEL_LICENSE.md](MODEL_LICENSE.md)).
- **Noyaux d'inférence :** [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) et [ggml](https://github.com/ggerganov/ggml) de CJ Pais et Georgi Gerganov.
- **Capture audio :** [cpal](https://github.com/RustAudio/cpal) (Cross-Platform Audio Library).
