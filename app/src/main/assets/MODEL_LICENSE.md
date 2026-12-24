# Model License and Notices of Origin

This document records the license terms of the speech-recognition model the app
downloads or the user imports, the provenance of its GGUF conversion, and where
each obligation is satisfied in the distributed application.

**Artifact:** `nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf` (495,831,520 bytes)
**SHA-256:** `41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd`
**Base model:** [nvidia/nemotron-3.5-asr-streaming-0.6b](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) by NVIDIA Corporation
**GGUF conversion:** [handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf), pinned at revision `53ce288f69326b415aeef030cfcb02a08a8096dd`
**Model license:** OpenMDW License Agreement, version 1.1 (OpenMDW-1.1)
**License text:** https://openmdw.ai/license/1-1/
**Verbatim upstream agreement:** [`licenses/OpenMDW-1.1.txt`](licenses/OpenMDW-1.1.txt), 2,619 bytes, SHA-256 `2ab44b68365473c112f5092211a38f231cb23e50de68b75a13369adbd76a74df` — an unmodified copy of the `LICENSE` file published with the GGUF at the pinned revision
**Upstream `LICENSE`:** https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/LICENSE
**Upstream `NOTICE`:** https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/NOTICE

---

## Scope: what this license covers, and what it does not

- **Application source code** (Java, Rust, Gradle scripts, resources) is licensed
  under the [MIT License](LICENSE). This file does not change that.
- **The model weights are not MIT-licensed.** They are not relicensed by this
  repository and remain governed by their own terms: OpenMDW-1.1 for the
  Nemotron GGUF, CC-BY-4.0 for the Parakeet GGUF, and the terms recorded in
  [Other models linked from the model list](#other-models-linked-from-the-model-list)
  for each model that list links to. No MIT terms are asserted
  over either GGUF, and neither model license is asserted over the application
  code.
- **Third-party libraries** (AndroidX, Material, OkHttp,
  `transcribe-cpp`, `ggml`, `cpal`, libc++ and the Rust crate graph)
  keep their own licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

The GGUF is a separately licensed data asset that is downloaded or imported at
runtime and loaded as data by the native engine. It is not packaged into the
application (neither the APK nor the AAB carries a model file), it is not
compiled into the application's code, and the application code does not
incorporate model tensors.

## Redistribution conditions and where they are met

OpenMDW-1.1 states: *"If you distribute any portion of the Model Materials, you
shall retain in your distribution (1) a copy of this agreement, and (2) all
copyright notices and other notices of origin included in the Model Materials
that are applicable to your distribution."*

| Obligation | Where it is satisfied |
|---|---|
| (1) A copy of the agreement | This file **and** the verbatim upstream agreement: `assets/MODEL_LICENSE.md` + `assets/licenses/OpenMDW-1.1.txt` in the APK, `base/assets/MODEL_LICENSE.md` + `base/assets/licenses/OpenMDW-1.1.txt` in the AAB. |
| (2) Notices of origin | [`MODEL_NOTICE.md`](MODEL_NOTICE.md), which reproduces the upstream `NOTICE` verbatim, shipped at the same two locations. |

The copies are enforced mechanically rather than by convention:
`scripts/verify_artifact_notices.py` opens the produced APK or AAB and rejects
one whose model documents are missing, misplaced, duplicated or not
byte-identical to the sources. `scripts/check_license_docs.py` additionally
fails if the packaged copies drift from the repository root, and if a bundled
model is reintroduced into the build.

OpenMDW-1.1 imposes no conditions on the outputs produced by running the model,
so transcribed text is unaffected by this license.

## Parakeet TDT 0.6B v3 (CC-BY-4.0)

**Artifact:** `parakeet-tdt-0.6b-v3-Q4_K_M.gguf` (485,425,504 bytes)
**SHA-256:** `b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181`
**Base model:** [nvidia/parakeet-tdt-0.6b-v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) by NVIDIA Corporation
**GGUF conversion:** [handy-computer/parakeet-tdt-0.6b-v3-gguf](https://huggingface.co/handy-computer/parakeet-tdt-0.6b-v3-gguf), pinned at revision `d8d8c32cb2017c57e5307767343e97870f8a7f53`
**Model license:** Creative Commons Attribution 4.0 International (CC-BY-4.0)
**License text:** https://creativecommons.org/licenses/by/4.0/
**Verbatim license:** [`licenses/CC-BY-4.0.txt`](licenses/CC-BY-4.0.txt), 18,657 bytes, SHA-256 `9ba9550ad48438d0836ddab3da480b3b69ffa0aac7b7878b5a0039e7ab429411`

CC-BY-4.0 requires, when the model materials are shared: attribution to the
creator, a copy of the license, an indication of changes, and no additional
restrictions. Attribution and the indicated change (GGUF conversion and
`Q4_K_M` quantization) are recorded in [`MODEL_NOTICE.md`](MODEL_NOTICE.md);
the license text ships at the path above. The same no-bundling and
separately-licensed-data-asset scope described for Nemotron applies here.

---

## Other models linked from the model list

The model list (`ModelsActivity`) also offers seven further GGUF conversions,
which the app itself downloads: the download runs in-app from the same pinned
Hugging Face revision, and the file is verified against the SHA-256 recorded
below before it is installed. The user can still download the file in the
browser and import it manually instead; manual imports are not hash-verified.
Each link is pinned to a Hugging Face revision (see `ModelsActivity.java`),
and the revision, artifact SHA-256 and license below were verified against
the Hugging Face API on 2026-12-09 (the Cohere Transcribe 2 Nano record,
which replaced the 03-2026 entry in the 1.3.10 migration, on 2026-12-20). The
same no-bundling and separately-licensed-data-asset scope described for
Nemotron applies to each of them: the weights are not MIT-licensed and are not
relicensed by this repository.

### Parakeet TDT CTC 110M (CC-BY-4.0)

**Artifact:** `parakeet-tdt_ctc-110m-Q8_0.gguf` (135,373,280 bytes)
**SHA-256:** `7dd44c74a331d788a4e5f8b16913b3feb29ced22cf5613aad0e0f6cd30516296`
**Base model:** [nvidia/parakeet-tdt_ctc-110m](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) by NVIDIA Corporation
**GGUF conversion:** [handy-computer/parakeet-tdt_ctc-110m-gguf](https://huggingface.co/handy-computer/parakeet-tdt_ctc-110m-gguf), pinned at revision `1c3f0d5378fdd358905cc410a93ed9e64f52d170`
**Model license:** Creative Commons Attribution 4.0 International (CC-BY-4.0)
**License text:** https://creativecommons.org/licenses/by/4.0/

### Canary 180M Flash (CC-BY-4.0)

**Artifact:** `canary-180m-flash-Q4_K_M.gguf` (139,223,744 bytes)
**SHA-256:** `c8ae5758d7d4dc59c48d816474a33544e362ca52c635f96ee0b4b95e1b48f90c`
**Base model:** [nvidia/canary-180m-flash](https://huggingface.co/nvidia/canary-180m-flash) by NVIDIA Corporation
**GGUF conversion:** [epapanita/canary-180m-flash-gguf](https://huggingface.co/epapanita/canary-180m-flash-gguf), pinned at revision `df29a9b3faef9844a68571c8ba201787aa38bee8`
**Model license:** Creative Commons Attribution 4.0 International (CC-BY-4.0)
**License text:** https://creativecommons.org/licenses/by/4.0/

Note: the conversion repository carries no `LICENSE` file; the CC-BY-4.0
terms rest on the model card's license metadata only.

### SenseVoice Small (FunASR model license)

**Artifact:** `SenseVoiceSmall-Q8_0.gguf` (252,684,608 bytes)
**SHA-256:** `6c759ee4c9748c9b3f7a5a60ca74f0f7e685fb9d45d1378fce7cfd62f59adf29`
**Base model:** [FunAudioLLM/SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall)
**GGUF conversion:** [handy-computer/SenseVoiceSmall-gguf](https://huggingface.co/handy-computer/SenseVoiceSmall-gguf), pinned at revision `ff8f085a8fa2e5ccae0e849ef19ebc6dc18e608b`
**Model license:** FunASR model license (non-standard; `license: other`, `license_name: model-license`)
**License text:** https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE

Note: this is not a standard OSI license. Review its text before relying on
it for distribution; the link above is recorded here rather than reproduced.

### Whisper Small (Apache-2.0)

**Artifact:** `whisper-small-Q8_0.gguf` (269,751,136 bytes)
**SHA-256:** `9b9c8811bbcc82a7766f0fb0925614bdacb0923b2cc630daeac17108b655b860`
**Base model:** [openai/whisper-small](https://huggingface.co/openai/whisper-small) by OpenAI
**GGUF conversion:** [handy-computer/whisper-small-gguf](https://huggingface.co/handy-computer/whisper-small-gguf), pinned at revision `4afdc7942ecf1997f359deae48a63506b062eac4`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

### Whisper Large-v3-Turbo (MIT)

**Artifact:** `whisper-large-v3-turbo-Q8_0.gguf` (886,381,728 bytes)
**SHA-256:** `257aa7ec9121c22c167d5e2c49e3e76b4ba0e6e27ebc13074eba0a80f8190220`
**Base model:** [openai/whisper-large-v3-turbo](https://huggingface.co/openai/whisper-large-v3-turbo) by OpenAI
**GGUF conversion:** [handy-computer/whisper-large-v3-turbo-gguf](https://huggingface.co/handy-computer/whisper-large-v3-turbo-gguf), pinned at revision `18ada752005f5fddef499256f9a458d0b37a203a`
**Model license:** MIT License (as declared on the conversion repository's model card)
**License text:** https://opensource.org/licenses/MIT

Note: this MIT grant covers the Whisper model weights as declared by the
conversion repository; it is separate from the MIT license of the application
source code and says nothing about the other models in this file.

### Qwen3-ASR 0.6B (Apache-2.0)

**Artifact:** `Qwen3-ASR-0.6B-Q8_0.gguf` (850,423,456 bytes)
**SHA-256:** `f081b2d5e23bd669d92cc331d722a8a0681943b8e6f34b48996fd5c319b5acd8`
**Base model:** [Qwen/Qwen3-ASR-0.6B](https://huggingface.co/Qwen/Qwen3-ASR-0.6B) by Alibaba Group
**GGUF conversion:** [handy-computer/Qwen3-ASR-0.6B-gguf](https://huggingface.co/handy-computer/Qwen3-ASR-0.6B-gguf), pinned at revision `7e7c69a577fa2725dfedbe34b5e999336e30a19b`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

### Cohere Transcribe 2 Nano (Apache-2.0)

**Artifact:** `cohere-transcribe-2-nano-q4_k.gguf` (283,641,920 bytes)
**SHA-256:** `8371a9b6f043166d2775094de78bf070f949959abb5739be247c5300b8deb3b6`
**Base model:** [CohereLabs/cohere-transcribe-2.0-nano](https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano) by Cohere Labs
**GGUF conversion:** [cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF), pinned at revision `e6ea048e799a67d0d41085ccb48d72f34a6aaecb`
**Model license:** Apache License 2.0 (Apache-2.0), as declared on the conversion repository's model card
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

## Downloadable companion LLMs for local post-processing

Post-processing can also run fully on-device with a small GGUF language
model. The app offers four such companions (from the post-processing
settings and as the second piece of the model packs), which it downloads
in-app from the pinned Hugging Face revision below into
`filesDir()/llm_models/` and verifies against the recorded SHA-256
before installing; a manual import remains possible and is not
hash-verified. The revision, artifact SHA-256 and license below were
verified against the Hugging Face API on 2026-12-10. The same
no-bundling and separately-licensed-data-asset scope described above
applies to each of them: the weights are not MIT-licensed and are not
relicensed by this repository.

### Qwen3 0.6B (Apache-2.0)

**Artifact:** `Qwen3-0.6B-Q4_K_M.gguf` (396,705,472 bytes)
**SHA-256:** `ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a`
**Base model:** [Qwen/Qwen3-0.6B](https://huggingface.co/Qwen/Qwen3-0.6B) by Alibaba Group
**GGUF conversion:** [unsloth/Qwen3-0.6B-GGUF](https://huggingface.co/unsloth/Qwen3-0.6B-GGUF), pinned at revision `50968a4468ef4233ed78cd7c3de230dd1d61a56b`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

### Qwen3 1.7B (Apache-2.0)

**Artifact:** `Qwen3-1.7B-UD-IQ2_M.gguf` (708,715,072 bytes)
**SHA-256:** `0616ab2f6543a28e119bf3e7a24c5c7686b86b16fae69bea81b457c30506d358`
**Base model:** [Qwen/Qwen3-1.7B](https://huggingface.co/Qwen/Qwen3-1.7B) by Alibaba Group
**GGUF conversion:** [unsloth/Qwen3-1.7B-GGUF](https://huggingface.co/unsloth/Qwen3-1.7B-GGUF), pinned at revision `d7f544eead698dbd1f15126ef60b45a1e1933222`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

### Qwen3 4B (Apache-2.0)

**Artifact:** `Qwen3-4B-Q4_K_M.gguf` (2,497,280,256 bytes)
**SHA-256:** `7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5`
**Base model:** [Qwen/Qwen3-4B](https://huggingface.co/Qwen/Qwen3-4B) by Alibaba Group
**GGUF conversion:** [Qwen/Qwen3-4B-GGUF](https://huggingface.co/Qwen/Qwen3-4B-GGUF), pinned at revision `bc640142c66e1fdd12af0bd68f40445458f3869b`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

### SmolLM3 3B (Apache-2.0)

**Artifact:** `SmolLM3-Q4_K_M.gguf` (1,915,305,312 bytes)
**SHA-256:** `8334b850b7bd46238c16b0c550df2138f0889bf433809008cc17a8b05761863e`
**Base model:** [HuggingFaceTB/SmolLM3-3B](https://huggingface.co/HuggingFaceTB/SmolLM3-3B) by Hugging Face
**GGUF conversion:** [ggml-org/SmolLM3-3B-GGUF](https://huggingface.co/ggml-org/SmolLM3-3B-GGUF), pinned at revision `4965cb60b150737b68a0408c36aeefb65078f894`
**Model license:** Apache License 2.0 (Apache-2.0)
**License text:** https://www.apache.org/licenses/LICENSE-2.0
**Verbatim license:** [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt)

Note: the model's card lists EN, FR, ES, IT, PT, ZH, AR and RU — it does
not cover German, which the pack card states openly.

---

## Full text of OpenMDW License Agreement, version 1.1

By exercising rights granted to you under this agreement, you accept and agree to its terms.

As used in this agreement, “Model Materials” means the materials provided to you under this agreement, consisting of: (1) one or more machine learning models (including architecture and parameters); and (2) all related artifacts (including associated data, documentation and software) that are provided to you hereunder.

Subject to your compliance with this agreement, permission is hereby granted, free of charge, to deal in the Model Materials without restriction, including under all copyright, patent, database, and trade secret rights included or embodied therein.

If you distribute any portion of the Model Materials, you shall retain in your distribution (1) a copy of this agreement, and (2) all copyright notices and other notices of origin included in the Model Materials that are applicable to your distribution.

If you file, maintain, or voluntarily participate in a lawsuit against any person or entity asserting that the Model Materials directly or indirectly infringe any patent or copyright, then all rights and grants made to you hereunder are terminated, unless that lawsuit was in response to a corresponding lawsuit first brought against you.

This agreement does not impose any restrictions or obligations with respect to any use, modification, or sharing of any outputs generated by using the Model Materials.

THE MODEL MATERIALS ARE PROVIDED “AS IS”, WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, TITLE, NONINFRINGEMENT, ACCURACY, OR THE ABSENCE OF LATENT OR OTHER DEFECTS OR ERRORS, WHETHER OR NOT DISCOVERABLE, ALL TO THE GREATEST EXTENT PERMISSIBLE UNDER APPLICABLE LAW.

YOU ARE SOLELY RESPONSIBLE FOR (1) CLEARING RIGHTS OF OTHER PERSONS THAT MAY APPLY TO THE MODEL MATERIALS OR ANY USE THEREOF, INCLUDING WITHOUT LIMITATION ANY PERSON’S COPYRIGHTS OR OTHER RIGHTS INCLUDED OR EMBODIED IN THE MODEL MATERIALS; (2) OBTAINING ANY NECESSARY CONSENTS, PERMISSIONS OR OTHER RIGHTS REQUIRED FOR ANY USE OF THE MODEL MATERIALS; OR (3) PERFORMING ANY DUE DILIGENCE OR UNDERTAKING ANY OTHER INVESTIGATIONS INTO THE MODEL MATERIALS OR ANYTHING INCORPORATED OR EMBODIED THEREIN.

IN NO EVENT SHALL THE PROVIDERS OF THE MODEL MATERIALS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE MODEL MATERIALS, THE USE THEREOF OR OTHER DEALINGS THEREIN.

---

## Notes on this document

OpenMDW-1.1 is identified by NVIDIA in its model-card metadata as
`license_name: openmdw-1.1` with `license: other`. This repository does **not**
claim that OpenMDW-1.1 is an SPDX-listed or OSI-approved license; it is referred
to by its full name, and the software identifier `LicenseRef-OpenMDW-1.1` is used
only where a tag is required for tooling that cannot take a full name.

This document records verifiable licensing facts about the model that is
actually distributed. It is not a legal certification and does not replace a
review by counsel.
