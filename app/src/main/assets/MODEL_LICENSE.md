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
  Nemotron GGUF and CC-BY-4.0 for the Parakeet GGUF. No MIT terms are asserted
  over either GGUF, and neither model license is asserted over the application
  code.
- **Third-party libraries** (AndroidX, Material, OkHttp, Google Play Services,
  ML Kit, `transcribe-cpp`, `ggml`, `cpal`, libc++ and the Rust crate graph)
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
