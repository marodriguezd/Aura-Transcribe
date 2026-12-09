# Model NOTICE of Modifications

**Artifact:** `nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf`
**SHA-256:** `41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd`
**Base model:** [nvidia/nemotron-3.5-asr-streaming-0.6b](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) by NVIDIA Corporation
**GGUF distribution:** [handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf) at revision `53ce288f69326b415aeef030cfcb02a08a8096dd`

---

## Upstream `NOTICE`, reproduced verbatim

This is the complete `NOTICE` file published with the GGUF conversion
([source](https://huggingface.co/handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf/resolve/53ce288f69326b415aeef030cfcb02a08a8096dd/NOTICE)).
Line breaks are those of the original file; the text is otherwise unmodified.

```text
Modifications: handy-computer converted
https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b at commit
24b151a to GGUF for transcribe.cpp
(https://github.com/handy-computer/transcribe.cpp). Conversion repackages the
weights, renaming and re-laying-out tensors; the quantized files (Q8_0, Q6_K,
Q5_K_M, Q4_K_M) also store them at reduced numeric precision. The weights were
not retrained or fine-tuned.
```

## What this means for recipients

- The GGUF is a **converted, quantized repackaging** of the NVIDIA base model at
  upstream commit `24b151a`. Weights were neither retrained nor fine-tuned; only
  tensor layout and numeric precision changed.
- The conversion is attributed to `handy-computer` and to the
  `transcribe.cpp` toolchain, not to this repository. Aura Transcribe does not
  claim authorship of the model or of the conversion.
- This notice must travel with the model. It ships in the app's own assets at
  `assets/MODEL_NOTICE.md` (APK) and `base/assets/MODEL_NOTICE.md` (AAB), next
  to the agreement, and `scripts/verify_artifact_notices.py` rejects an
  artifact without it.

The Nemotron model is governed by OpenMDW-1.1, not MIT. The full agreement is
reproduced in [`MODEL_LICENSE.md`](MODEL_LICENSE.md).

---

## Parakeet TDT 0.6B v3

**Artifact:** `parakeet-tdt-0.6b-v3-Q4_K_M.gguf`
**SHA-256:** `b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181`
**Base model:** [nvidia/parakeet-tdt-0.6b-v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) by NVIDIA Corporation
**GGUF distribution:** [handy-computer/parakeet-tdt-0.6b-v3-gguf](https://huggingface.co/handy-computer/parakeet-tdt-0.6b-v3-gguf) at revision `d8d8c32cb2017c57e5307767343e97870f8a7f53`

The GGUF is a quantized repackaging of the NVIDIA weights by `handy-computer`
for `transcribe.cpp`: tensors were renamed and re-laid-out, and the `Q4_K_M`
file stores them at reduced numeric precision. The weights were not retrained
or fine-tuned.

**Attribution:** "Parakeet TDT 0.6B v3" by NVIDIA Corporation, converted to GGUF
by `handy-computer`, licensed under Creative Commons Attribution 4.0
International (CC-BY-4.0). Aura Transcribe is not affiliated with NVIDIA or
`handy-computer`. The full license text ships at
[`licenses/CC-BY-4.0.txt`](licenses/CC-BY-4.0.txt) and the obligations are
summarized in [`MODEL_LICENSE.md`](MODEL_LICENSE.md).
