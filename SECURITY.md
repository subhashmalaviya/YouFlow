# Security Policy

## Supported versions

Security fixes apply to the latest YouFlow release only.

## Reporting a vulnerability

**Do not report security vulnerabilities through public GitHub issues.**

Report privately through
[GitHub Security Advisories](https://github.com/subhashmalaviya/YouFlow/security/advisories/new).

Please include:

- Type of issue (for example: credential exposure, path traversal, injection).
- Affected source file paths.
- Steps to reproduce and potential impact.

## Verifying release APKs

Official YouFlow release builds are signed with the following SHA-256 certificate fingerprint:

```
SHA-256: BE:F3:86:E0:A1:47:30:8A:93:6D:4E:14:D6:7E:50:96:CA:B1:BE:39:02:0B:F4:F9:AD:69:79:02:0B:B3:C1:3F
```

Verify a downloaded APK with Android SDK build tools:

```bash
apksigner verify --print-certs youflow-arm64.apk
```
