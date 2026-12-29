# Security Policy

## Supported Versions

Only the latest UTC CalVer release published on [GitHub Releases](https://github.com/DE5DES/just-manga/releases) receives security and stability fixes.

## Official APK Signing Certificate

All official releases of **Just Manga** (`com.de5des.justmanga`) are signed with the same release certificate. You can verify downloaded APKs with `apksigner verify --print-certs` against this SHA-256 fingerprint:

```text
E5:08:2E:6B:1E:EF:D2:E4:3B:14:B0:6E:3B:12:CB:34:39:7C:41:9D:75:28:CA:5B:06:FB:C7:3C:C7:79:D6:65
```

## Privacy & Permissions

- Just Manga collects **no telemetry, analytics, or crash uploads**.
- `MANAGE_EXTERNAL_STORAGE` is used exclusively to read comics inside the user's configured dedicated folder without SAF IPC overhead.
- External network traffic is strictly limited to Bangumi metadata/cover queries (`api.bgm.tv` / `lain.bgm.tv`) and GitHub Release checks (`github.com` / `api.github.com`).

## Reporting a Vulnerability

If you discover a security vulnerability (for example, malformed archive handling, path traversal, or signature verification issues), please report it privately via GitHub Security Advisories on `DE5DES/just-manga` rather than opening a public issue.
