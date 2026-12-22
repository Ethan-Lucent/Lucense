
# Security Policy

## Supported Versions

Security fixes are prioritized for the latest stable release of Lucense.

Older releases may not receive security updates.

| Version | Security Support |
|---|---|
| Latest stable release | Supported |
| Older releases | Not guaranteed |
| Development builds | Not guaranteed |

## Reporting a Vulnerability

**Please do not disclose security vulnerabilities through public GitHub issues.**

If you discover a potential security vulnerability, report it privately.

Preferred reporting methods:

1. GitHub Security Advisories:
   https://github.com/Ethan-Lucent/Lucense/security/advisories/new

2. Direct contact with the maintainer:
   https://t.me/Eth4wn

When reporting a vulnerability, include:

- A clear description of the issue.
- The affected version or component.
- Steps to reproduce the vulnerability.
- Its potential impact.
- Proof-of-concept material, if available.
- Any suggested mitigation, if known.

Please avoid including real credentials, private cookies, personal files, or other sensitive information in reports.

## What to Expect

The maintainer will make a reasonable effort to:

1. Acknowledge the report.
2. Investigate and assess its severity.
3. Determine affected versions and components.
4. Develop and test an appropriate fix.
5. Coordinate disclosure when necessary.

Response times may vary depending on availability and severity.

## Security Considerations

Lucense aims to minimize unnecessary access to user data.

Security-sensitive areas include:

- Local music libraries and filesystem access.
- Downloading and processing external media.
- Third-party integrations and metadata providers.
- YouTube authentication and browser cookies.
- Network communication and proxy configuration.
- Automatic updates and downloaded binaries.
- Audio and metadata parsing.
- Local databases and backups.

Contributors should avoid introducing unnecessary permissions, unsafe file handling, insecure network communication, or accidental exposure of user data.

## Disclosure

Please allow the maintainer reasonable time to investigate and address a reported vulnerability before publicly disclosing it.

Coordinated disclosure helps protect Lucense users.

## Automated Security Verification & Supply-Chain Integrity

Lucense runs public automated security checks on source code, dependencies, workflows, and release executables:

| Tool | Scope | Status / Result |
|---|---|---|
| [OpenSSF Scorecard (`v5.7.0`)](https://scorecard.dev/viewer/?uri=github.com/Ethan-Lucent/Lucense) | Supply-chain & repo posture | **8.0 / 10** (**12 checks at 10/10**: `Binary-Artifacts`, `CI-Tests`, `Dangerous-Workflow`, `Dependency-Update-Tool`, `Fuzzing`, `License`, `Maintained`, `Pinned-Dependencies`, `SAST`, `Security-Policy`, `Token-Permissions`, `Vulnerabilities`; `Branch-Protection` **8/10**, `CII-Best-Practices` **5/10**) |
| [OpenSSF Best Practices](https://www.bestpractices.dev/projects/18521) | FLOSS security & quality criteria | **Passing (100%)** |
| [GitHub CodeQL](https://github.com/Ethan-Lucent/Lucense/security/code-scanning) | Static analysis (`actions`, `c-cpp`, `csharp`, `python`) | **0 open alerts** |
| [Aqua Trivy](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) | Filesystem vulns, secrets, misconfigurations | **Passing** (0 open code-scanning alerts) |
| [Google OSV-Scanner](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) | Known vulnerable dependencies | **Passing** (0 open code-scanning alerts) |
| [Gitleaks](https://github.com/Ethan-Lucent/Lucense/actions/workflows/security-scan.yml) | Full git history secret scan | **Passing** |
| SLSA Build Provenance | Release installers (`windows.yml`, `linux.yml`, `macos.yml`) | Enabled for `v1.67.3+` (`gh attestation verify <file> --owner Ethan-Lucent`) |

### VirusTotal Executable Verification (`v1.67.2`)

Scanned via automated VirusTotal API v3 CI ([run `51031856262`](https://github.com/Ethan-Lucent/Lucense/actions/runs/51031856262)):

| Platform | File | Size | Detections | SHA-256 | Report |
|---|---|---:|---:|---|---|
| Windows Installer | `Lucense-1.67.2-Setup.exe` | 356.0 MB | **1/51*** | `2974643ab0ad67b2a0a9c3bcf00aae4e1d7f493cf638193bbc19b0351e0d867c` | [VirusTotal](https://www.virustotal.com/gui/file/2974643ab0ad67b2a0a9c3bcf00aae4e1d7f493cf638193bbc19b0351e0d867c) |
| Windows MSI | `Lucense-1.67.2.msi` | 355.7 MB | **0/46** | `12c2b06f7909bc8b84b26eade0b61ef7315f053d23c96b773035a63cacd07241` | [VirusTotal](https://www.virustotal.com/gui/file/12c2b06f7909bc8b84b26eade0b61ef7315f053d23c96b773035a63cacd07241) |
| macOS (Apple Silicon) | `Lucense-1.67.2-macos-arm64.dmg` | 316.7 MB | **0/52** | `1cbe707d5e190ac2563a28242395938ef483b071fcafd83aa15fc4f3d3b37197` | [VirusTotal](https://www.virustotal.com/gui/file/1cbe707d5e190ac2563a28242395938ef483b071fcafd83aa15fc4f3d3b37197) |
| macOS (Intel) | `Lucense-1.67.2-macos-x64.dmg` | 309.2 MB | **0/37** | `8b3da827a644a8770ba144a1693ed6f1625264f87f081916c4a21387fcc8f8b4` | [VirusTotal](https://www.virustotal.com/gui/file/8b3da827a644a8770ba144a1693ed6f1625264f87f081916c4a21387fcc8f8b4) |
| Linux (Debian/Ubuntu) | `lucense_1.67.2_amd64.deb` | 380.7 MB | **0/47** | `7d6383bf32cac40cc9b5f2e19f51b26f2e9340cb3573471ef0373993d2030e22` | [VirusTotal](https://www.virustotal.com/gui/file/7d6383bf32cac40cc9b5f2e19f51b26f2e9340cb3573471ef0373993d2030e22) |
| Android (arm64-v8a) | `lucense-arm64-v8a-release.apk` | 69.5 MB | **0/66** | `9203f276e9112999899fcd6b1524c2fe4e92f01e3ed069c162cf7a9ffb011475` | [VirusTotal](https://www.virustotal.com/gui/file/9203f276e9112999899fcd6b1524c2fe4e92f01e3ed069c162cf7a9ffb011475) |

*\*`Lucense-1.67.2-Setup.exe` triggers a single generic heuristic flag (`Avira: TR/Crypt.OPACK.Gen`) common to unsigned self-extracting installer wrappers; the exact MSI payload inside it (`Lucense-1.67.2.msi`) scores **0/46**. All 50 other AV engines report `Setup.exe` clean.*

### Verify Checksums Locally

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
# Compare against SHA256SUMS-windows
```
