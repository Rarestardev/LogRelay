# Security Policy

## Supported Versions

| Version | Supported |
| :--- | :--- |
| 2.0.x | Yes |
| 1.x | No (please upgrade to 2.0.x) |

## Security & Privacy Design

LogRelay is designed to avoid leaking sensitive user data:
- `PiiScrubber` automatically redacts common secret keys (`token`, `authorization`, `password`, `otp`, `phone`, etc.), URL query parameters, and Bearer/JWT patterns.
- `LogConfig.enforceHttpsInRelease` defaults to `true` to block cleartext HTTP/WS endpoints in release builds.
- Auth headers are never emitted to Logcat in release builds.

## Reporting a Vulnerability

If you discover a security vulnerability or a PII redaction bypass:

1. **Do not** open a public GitHub issue containing exploit details or real tokens.
2. Use GitHub's **Private Vulnerability Reporting** (Security Advisories) on this repository, or contact the maintainer via GitHub (`@Rarestardev`).
3. Include a minimal reproduction case, affected version, and expected vs actual behavior.

We aim to acknowledge security reports within **72 hours** and release a patched version as quickly as possible.
