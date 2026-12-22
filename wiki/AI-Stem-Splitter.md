# Offline AI Stem Splitter & Vocal Remover

Lucense separates songs into **Vocals, Drums, Bass, Guitar, Piano, and Other** **100% locally** via ONNX Runtime — your audio files never leave your computer or phone.

---

## Available Models

| Model | Stems | Best For | Notes |
|---|---|---|---|
| **SCNet Base** | 4 stems | Fast, clean everyday separation | Bundled lightweight default on Desktop. |
| **StemgenRT** | Live | Ultra-low-latency CPU playback (**~5.8 ms**) | Runs live on CPU without waiting for offline pre-rendering. |
| **MDX-Net Inst HQ4** | 2 stems | Crisp karaoke / instrumental isolation | Excellent vocal suppression for backing tracks. |
| **BS-RoFormer-SW** | 6 stems | Highest quality Vocals/Drums/Bass/Guitar/Piano/Other | Best separation accuracy; GPU recommended. |
| **HTDemucs 6s** *(optional)* | 6 stems | Classic Meta 6-stem architecture | Optional download (~1.5 GB). |

---

## Hardware Acceleration

| Platform | Acceleration | Setup |
|---|---|---|
| **Windows (NVIDIA)** | **CUDA 12.9 + cuDNN 9.29** | One-click auto-installer in Settings downloads Microsoft's official `onnxruntime-win-x64-gpu_cuda12` runtime plus **7 SHA-256 verified official NVIDIA PyPI CUDA/cuDNN DLL wheels** automatically. |
| **Linux (NVIDIA / AMD)** | **CUDA / ROCm** | Supported via GPU runtime selection in Settings. |
| **macOS (Apple Silicon)** | **CoreML** | Accelerated out of the box on M-series Macs. |
| **Android** | **ONNX Runtime CPU** | Fully offline separation directly on-device. |

---

## Troubleshooting Windows GPU Acceleration

1. **Missing `Enable GPU` button or stuck on CPU:**
   - Fixed in **`v1.67.2`** — Lucense now uses a Registry-first `DriverDesc` GPU scan (`0..15`) instead of relying solely on WMI, and the Settings GPU card is unclipped. Update to `v1.67.2` or newer.
2. **Error 127 (`onnxruntime_providers_cuda.dll` procedure not found):**
   - Usually indicates missing or mismatched **cuDNN 9** DLLs on the system. Click **`Enable GPU — Install CUDA + cuDNN 9`** in Settings so Lucense installs its self-contained, SHA-256 verified CUDA 12.9 + cuDNN 9.29 stack into `%LOCALAPPDATA%\Lucense\stem-runtime\`.
3. **Diagnostic probe command (PowerShell):**
   ```powershell
   Start-Process -FilePath "$env:ProgramFiles\Lucense\Lucense.exe" `
     -ArgumentList "--onnx-stem-worker","probe" -Wait `
     -RedirectStandardOutput "$env:TEMP\ort_out.txt" `
     -RedirectStandardError "$env:TEMP\ort_err.txt"
   Get-Content "$env:TEMP\ort_out.txt", "$env:TEMP\ort_err.txt"
   ```
   Look for `PROVIDERS=CPU,CUDA` (or `GPU_ERROR=` for the exact diagnostic reason).
