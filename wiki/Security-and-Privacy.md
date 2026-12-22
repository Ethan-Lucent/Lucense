# Security & Privacy

Lucense is **local-first**, **MIT open source**, and continuously audited by independent public security scanners.

---

## Independent Source & Supply-Chain Audits

| Check | Status | Public Link |
|---|---|---|
| **OpenSSF Scorecard (`v5.7.0`)** | **8.0 / 10** (12 checks at **10/10**, `Branch-Protection` **8/10**, `CII-Best-Practices` **5/10**) | [scorecard.dev/viewer](https://scorecard.dev/viewer/?uri=github.com/Ethan-Lucent/Lucense) |
| **OpenSSF Best Practices** | **Passing (100%)** | [bestpractices.dev/projects/18521](https://www.bestpractices.dev/projects/18521) |
| **GitHub CodeQL** | **0 open alerts** (actions, c-cpp, csharp, python) | [Security Tab](https://github.com/Ethan-Lucent/Lucense/security/code-scanning) |
| **Aqua Trivy** | **Passing** (vulns, secrets, misconfigs) | [Security Scan runs](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) |
| **Google OSV-Scanner** | **Passing** (0 open alerts) | [Security Scan runs](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) |
| **Gitleaks** | **Passing** (full git history secret scan) | [Security Scan runs](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) |
| **Atheris / ClusterFuzzLite** | **Passing** (manifest validator fuzz harness) | [tools/fuzz_manifest.py](https://github.com/Ethan-Lucent/Lucense/blob/master/tools/fuzz_manifest.py) |
| **SLSA Build Provenance** | Enabled on Windows, Linux & macOS release workflows (`v1.67.3+`) | `gh attestation verify <file> --owner Ethan-Lucent` |

OpenSSF Scorecard checks scoring **10/10**: `Binary-Artifacts`, `CI-Tests`, `Dangerous-Workflow`, `Dependency-Update-Tool`, `Fuzzing`, `License`, `Maintained`, `Pinned-Dependencies`, `SAST`, `Security-Policy`, `Token-Permissions`, and `Vulnerabilities` (`0` existing). `Branch-Protection` scores **8/10** with `CODEOWNERS` review and strict required status checks enabled.

---

## VirusTotal Executable Scans (`v1.67.2`)

Primary `v1.67.2` release installers scanned via automated VirusTotal API v3 CI ([run `51031856262`](https://github.com/Ethan-Lucent/Lucense/actions/runs/51031856262)):

| Platform | File | Size | Detections | SHA-256 | Report |
|---|---|---:|---:|---|---|
| Windows Installer | `Lucense-1.67.2-Setup.exe` | 356.0 MB | **1/51*** | `2974643ab0ad…` | [VirusTotal](https://www.virustotal.com/gui/file/2974643ab0ad67b2a0a9c3bcf00aae4e1d7f493cf638193bbc19b0351e0d867c) |
| Windows MSI | `Lucense-1.67.2.msi` | 355.7 MB | **0/46** | `12c2b06f7909…` | [VirusTotal](https://www.virustotal.com/gui/file/12c2b06f7909bc8b84b26eade0b61ef7315f053d23c96b773035a63cacd07241) |
| macOS (Apple Silicon) | `Lucense-1.67.2-macos-arm64.dmg` | 316.7 MB | **0/52** | `1cbe707d5e19…` | [VirusTotal](https://www.virustotal.com/gui/file/1cbe707d5e190ac2563a28242395938ef483b071fcafd83aa15fc4f3d3b37197) |
| macOS (Intel) | `Lucense-1.67.2-macos-x64.dmg` | 309.2 MB | **0/37** | `8b3da827a644…` | [VirusTotal](https://www.virustotal.com/gui/file/8b3da827a644a8770ba144a1693ed6f1625264f87f081916c4a21387fcc8f8b4) |
| Linux (Debian/Ubuntu) | `lucense_1.67.2_amd64.deb` | 380.7 MB | **0/47** | `7d6383bf32ca…` | [VirusTotal](https://www.virustotal.com/gui/file/7d6383bf32cac40cc9b5f2e19f51b26f2e9340cb3573471ef0373993d2030e22) |
| Android (arm64-v8a) | `lucense-arm64-v8a-release.apk` | 69.5 MB | **0/66** | `9203f276e911…` | [VirusTotal](https://www.virustotal.com/gui/file/9203f276e9112999899fcd6b1524c2fe4e92f01e3ed069c162cf7a9ffb011475) |

*\*Transparency note:* `Lucense-1.67.2-Setup.exe` triggers a single generic heuristic flag (`Avira: TR/Crypt.OPACK.Gen`) common to unsigned self-extracting installer wrappers. The exact MSI payload bundled inside it (`Lucense-1.67.2.msi`) scores **0/46**. All 50 other engines report `Setup.exe` clean, and every other platform executable scores **0 detections**.

---

## Verify Downloads Yourself

```bash
# Linux
sha256sum -c SHA256SUMS --ignore-missing

# macOS
shasum -a 256 -c SHA256SUMS-macos-arm64   # or SHA256SUMS-macos-x64

# Android
sha256sum -c SHA256SUMS-android --ignore-missing
```

```powershell
# Windows (PowerShell)
Get-FileHash .\Lucense-1.67.2.msi -Algorithm SHA256
# Compare with SHA256SUMS-windows
```

```bash
# Verify SLSA GitHub Actions provenance (releases v1.67.3+)
gh attestation verify Lucense-<ver>.msi --owner Ethan-Lucent
```

---

## Privacy & Network Disclosures

- **Zero telemetry, zero accounts, zero analytics, zero ads, zero data selling.**
- **Shazam ID:** Raw audio never leaves your device; only compact frequency peaks are sent.
- **AI Stems:** Runs 100% locally. Windows GPU setup downloads official Microsoft `onnxruntime` and SHA-256 verified NVIDIA PyPI CUDA 12.9 / cuDNN 9.29 wheels.
- **YouTube sign-in (optional):** Cookies stay strictly local (`0600` on Linux).
- **Reporting vulnerabilities:** Use [GitHub Security Advisories](https://github.com/Ethan-Lucent/Lucense/security/advisories/new) or [@Eth4wn on Telegram](https://t.me/Eth4wn). See [`SECURITY.md`](https://github.com/Ethan-Lucent/Lucense/blob/master/SECURITY.md).
