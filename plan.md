# plan.md — 1.0.10: modelos, burbuja minimalista y backlog técnico

> **Estado: EN CURSO en `feat/v1.0.10`.** Motor `transcribe-cpp 0.6.0` validado, burbuja minimalista fusionada y selector de modelos implementado, pero **el selector tiene un fallo en dispositivo: los dos modelos recomendados salen en blanco**. Próxima sesión: arreglar el selector y cerrar 1.0.10.
> Seguimiento vivo: **`progress.md`** (§1 y §8). Reglas del proyecto: **`AGENTS.md`** (§4 y §7).
> `PLAN.md` / `PROGRESS.md` (1.0.7) son históricos cerrados; el plan de 1.0.9 quedó en el historial de git.

---

## 0. Punto de partida

- `main` `9a5c5e7`: PR `#29` (`v1.0.9` / `versionCode 60`) mergeado; CI de `main` `48280507304` verde.
- **El tag `v1.0.9` NO existe todavía**; se creará cuando el usuario lo pida.
- Rama activa: `feat/v1.0.10` (creada desde `main` `9a5c5e7`).
- Dispositivo de pruebas: `A059` en `127.0.0.1:5555` (Android 17).

## 1. Objetivos de 1.0.10

1. **Documentación al día** (hecha).
2. **Backlog StrictMode** restante (hecho).
3. **Motor ASR actualizado** de `transcribe-cpp 0.1.3` a `0.6.0` (hecho y validado).
4. **Burbuja minimalista estilo Wispr Flow**: en reposo solo la onda animada; al grabar, `[X]` · onda · `[✓]` (hecho).
5. **Selector de modelos en el primer arranque**: dos recomendados, Parakeet V3 Q4_K_M y Nemotron 3.5 Q4_K_M, explicando streaming en vivo vs sin tiempo real (implementado, **con fallo**).
6. **Licencias** de ambos modelos: OpenMDW-1.1 + CC-BY-4.0 (hecho).
7. **Backlog de hardware en `A059`** (pendiente).
8. **Cierre**: bump a `1.0.10`, CHANGELOG, RELEASE_NOTES, CI, release en seco y PR.

## 2. Decisión de modelos

| Uso | Modelo | Peso | Streaming |
|---|---|---|---|
| Burbuja flotante / texto final | **Parakeet V3 Q4_K_M** (recomendado por el usuario) | 485,425,504 B | No |
| IME / dictado con parciales en vivo | **Nemotron 3.5 Q4_K_M** | 495,831,520 B | Sí |

- Parakeet V3: `handy-computer/parakeet-tdt-0.6b-v3-gguf`, revisión `d8d8c32cb2017c57e5307767343e97870f8a7f53`, SHA-256 `b68557be1e3c40207fd7c4bd9d63f1d3316b963f15325bfb0cc16a8bb0ffd181`.
- Nemotron 3.5: `handy-computer/nemotron-3.5-asr-streaming-0.6b-gguf`, revisión `53ce288f69326b415aeef030cfcb02a08a8096dd`, SHA-256 `41c99fa5fb6f3d35f68e79adc3e755eca2232a8d921178bd647b71194792b8fd`.
- Ambas descargas están pinneadas por revisión + SHA-256 en `MainActivity.java`. No usar `resolve/main`.

## 3. Fallo conocido a corregir primero

- **Síntoma:** al abrirse el diálogo del selector, se ven título, mensaje y el botón "Cancelar", pero **las dos opciones de modelo salen en blanco**.
- **Evidencia:** `uiautomator dump` solo expone `Elige tu modelo de voz`, el mensaje y `Cancelar`; no hay nodos de los ítems. Captura en `A059` con el APK `64d05db` (CI `48302387156` verde).
- **Causa probable:** `MaterialAlertDialogBuilder.setMessage(...).setItems(...)` no está renderizando la lista de ítems en esta combinación.
- **Arreglo propuesto:** sustituir `setItems` por un layout propio (`setView`) con dos filas tipo tarjeta/botón (título + descripción + tamaño), o `setSingleChoiceItems` + botón positivo. Validar en `A059` que ambas opciones se ven, son legibles y descargan el modelo correcto.

## 4. Estado por área

| Área | Estado |
|---|---|
| Motor `transcribe-cpp 0.6.0` | Hecho; CI `48291507652` verde y carga del modelo existente OK en `A059`. |
| Burbuja minimalista | Hecho (`89e4450`, CI `48298004270`); falta smoke visual en `A059`. |
| Selector de modelos | Hecho (`64d05db`, CI `48302387156`), **con el fallo de ítems en blanco**. |
| Licencias OpenMDW-1.1 + CC-BY-4.0 | Hecho; `check_license_docs.py` y `verify_artifact_notices.py` actualizados. |
| Backlog de hardware `A059` | Pendiente: push-to-talk + voz real, snooze/notificación, traducción ML Kit/batch, auriculares cable/BT. |
| Cierre 1.0.10 | Pendiente: bump `versionCode 61`, CHANGELOG, RELEASE_NOTES, release en seco, PR. |

## 5. Invariantes que no se tocan

- **IME congelado:** `RustInputMethodService.java`, `ime_layout.xml`, `bg_ime_key.xml`, `bg_ime_record.xml`, `bg_dictation_card.xml`.
- **Un solo proceso** (sin `android:process`), 37 JNI intactos, Java 17 + XML + Material 3, `minSdk 26`, 8 locales completas.
- **Sin compilar en local en Termux ARM64**: solo `cargo fmt --check`, `scripts/check_*.py`, `scripts/test_*.py` y JUnit puro por `javac`; la compilación/lint/tests reales van por GitHub Actions.
- `progress.md` se actualiza en el mismo commit que el código.

## 6. Siguiente acción exacta

1. Arreglar el selector de modelos (ítems en blanco) y validarlo en `A059` con un APK de CI.
2. Smoke de la burbuja minimalista y del motor `0.6.0` en `A059`.
3. Backlog de hardware (§4, fila `A059`).
4. Cerrar 1.0.10 con bump, notas, release en seco y PR a `main`.
