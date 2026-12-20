# LogRelay v2.1 — Backend Mapping Upload API Specification

This document defines the exact HTTP contract between the **LogRelay Gradle Plugin** (`:logrelay-gradle-plugin`) and your backend server so that obfuscated R8/ProGuard crash and ANR stack traces from Android & Android TV release builds can be deobfuscated automatically using R8 `retrace`.

---

## 1. Endpoint Summary

| Property | Value |
| :--- | :--- |
| **HTTP Method** | `POST` |
| **Default Path** | `/api/v2/mappings/upload` |
| **Content-Type** | `multipart/form-data` |
| **Authentication** | `Authorization: Bearer <LOGRELAY_UPLOAD_TOKEN>` |
| **Transport Security** | HTTPS required (`http://` is only allowed for `localhost` / `127.0.0.1`) |
| **Integrity Header** | `X-LogRelay-Mapping-Sha256: <64-char lowercase hex SHA-256 of raw mapping.txt>` |

> **Security Note:** Use a dedicated **upload-only token** (`LOGRELAY_UPLOAD_TOKEN`) stored in your CI/CD secrets (e.g., GitHub Actions Secrets). Never embed this token inside the Android APK or reuse the client ingestion token.

---

## 2. Multipart Form Fields

| Field Name | Type | Required | Description | Example |
| :--- | :--- | :--- | :--- | :--- |
| `applicationId` | `string` | Yes | Android application ID (package name) | `com.ronak.ronakfilm` |
| `versionName` | `string` | Yes | App version name | `2.1.0` |
| `versionCode` | `integer` | Yes | Numeric app version code | `210` |
| `buildFlavor` | `string` | Yes | Product flavor or build variant label | `prod` / `tv` |
| `mappingUuid` | `string (UUID v4)` | Yes | Unique per-build UUID injected into `AndroidManifest.xml` and attached to every crash/ANR under `device.mappingUuid` | `550e8400-e29b-41d4-a716-446655440000` |
| `mapping` | `file` | Yes | Either `mapping.txt` (`text/plain; charset=utf-8`) or Gzip-compressed `mapping.txt.gz` (`application/gzip`) | `mapping.txt.gz` |

### Gzip Decompression Notes
- By default (`gzipMapping = true`), the plugin compresses `mapping.txt` into `mapping.txt.gz` with `Content-Type: application/gzip`.
- Detect compression by inspecting the uploaded filename (`*.gz`), part `Content-Type` (`application/gzip`), or the Gzip magic bytes (`0x1F 0x8B`).
- Decompress before verifying `X-LogRelay-Mapping-Sha256` (the SHA-256 header is always computed over the **uncompressed** `mapping.txt`).
- Store the mapping file indexed by `(applicationId, mappingUuid)` on disk or S3/MinIO (e.g., `mappings/{applicationId}/{mappingUuid}/mapping.txt.gz`).

---

## 3. Response Codes & JSON Bodies

### `201 Created` (or `200 OK` on idempotent re-upload)
```json
{
  "status": "created",
  "applicationId": "com.ronak.ronakfilm",
  "mappingUuid": "550e8400-e29b-41d4-a716-446655440000",
  "versionName": "2.1.0",
  "versionCode": 210,
  "buildFlavor": "prod",
  "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
  "storedBytes": 148290
}
```

### `400 Bad Request` — Missing or invalid fields / corrupt Gzip
```json
{
  "error": "bad_request",
  "message": "Missing required multipart field: mappingUuid"
}
```

### `401 Unauthorized` — Missing or invalid Bearer token
```json
{
  "error": "unauthorized",
  "message": "Invalid or missing upload token"
}
```

### `413 Payload Too Large` — Mapping file exceeds server size limit
```json
{
  "error": "payload_too_large",
  "message": "Mapping file exceeds maximum allowed size (50 MB)"
}
```

---

## 4. Testing with `curl`

### Upload Gzipped `mapping.txt.gz`
```bash
gzip -k -f app/build/outputs/mapping/release/mapping.txt

curl -X POST "https://logs.example.com/api/v2/mappings/upload" \
  -H "Authorization: Bearer $LOGRELAY_UPLOAD_TOKEN" \
  -F "applicationId=com.ronak.ronakfilm" \
  -F "versionName=2.1.0" \
  -F "versionCode=210" \
  -F "buildFlavor=prod" \
  -F "mappingUuid=550e8400-e29b-41d4-a716-446655440000" \
  -F "mapping=@app/build/outputs/mapping/release/mapping.txt.gz;type=application/gzip"
```

### Upload Plain `mapping.txt`
```bash
curl -X POST "https://logs.example.com/api/v2/mappings/upload" \
  -H "Authorization: Bearer $LOGRELAY_UPLOAD_TOKEN" \
  -F "applicationId=com.ronak.ronakfilm" \
  -F "versionName=2.1.0" \
  -F "versionCode=210" \
  -F "buildFlavor=prod" \
  -F "mappingUuid=550e8400-e29b-41d4-a716-446655440000" \
  -F "mapping=@app/build/outputs/mapping/release/mapping.txt;type=text/plain"
```

---

## 5. Server-Side Deobfuscation with R8 `retrace`

When a `CRASH` or `ANR` event arrives from the LogRelay v2 SDK, read `device.mappingUuid` and `throwable.stackTrace`:

```json
{
  "schemaVersion": 2,
  "recordType": "CRASH",
  "device": {
    "appVersionName": "2.1.0",
    "appVersionCode": 210,
    "mappingUuid": "550e8400-e29b-41d4-a716-446655440000"
  },
  "throwable": {
    "type": "java.lang.RuntimeException",
    "stackTrace": "java.lang.RuntimeException: Boom\n\tat a.b.c.a(SourceFile:12)"
  }
}
```

1. Look up the stored `mapping.txt` using `(applicationId, device.mappingUuid)` (decompressing `.gz` if stored compressed).
2. Run the official Android R8 `retrace` CLI (requires JDK 17+ and Android Commandline Tools / `r8.jar`):

```bash
retrace mapping.txt stacktrace.txt
```

Or directly via `r8.jar`:

```bash
java -cp r8.jar com.android.tools.r8.retrace.Retrace mapping.txt stacktrace.txt
```

---

## خلاصه سریع به فارسی

برای پیاده‌سازی سمت سرور جهت دریافت فایل `mapping.txt` از پلاگین گرادل **LogRelay v2.1**:

- **آدرس و متد:** `POST /api/v2/mappings/upload` با فرمت `multipart/form-data` و هدر `Authorization: Bearer <LOGRELAY_UPLOAD_TOKEN>` (روی `HTTPS`).
- **فیلدهای ارسالی:** `applicationId`، `versionName`، `versionCode`، `buildFlavor`، `mappingUuid` و فایل `mapping` (به‌صورت پیش‌فرض فشرده‌شده با Gzip به نام `mapping.txt.gz`).
- **هدر صحت فایل:** هدر `X-LogRelay-Mapping-Sha256` شامل هش SHA-256 فایل `mapping.txt` قبل از فشرده‌سازی است.
- **کدهای پاسخ:** `201` (ثبت موفق)، `400` (فیلد ناقص/خراب)، `401` (توکن نامعتبر) و `413` (حجم بیش از حد مجاز).
- **رمزگشایی کرش و ANR:** در پی‌لود کرش و ANR نسخه ۲، فیلد `device.mappingUuid` ارسال می‌شود؛ سرور فایل `mapping.txt` متناظر با همان UUID را پیدا کرده و با دستور زیر StackTrace را خوانا می‌کند:
  `retrace mapping.txt stacktrace.txt`
