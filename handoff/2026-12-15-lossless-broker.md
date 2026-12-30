# 2026-12-15 — Python FastAPI + boto3 Lossless FLAC Presigned-URL Broker

Added a self-contained Python FastAPI + `boto3` presigned-URL broker under `lossless-broker/` designed to pair directly with PixlAudio's **Remote Lossless Catalog** client (`app/src/main/java/com/theveloper/pixelplay/data/lossless/RemoteLosslessCatalogClient.kt`).

---

## 1. What changed

Created `lossless-broker/` (independent of Gradle; `.venv/`, `.env`, `data/`, and `*.db` are gitignored):

- **`lossless-broker/app/config.py`**
  - Loads S3/R2, SQLite, auth, fetch-concurrency, and 60-day cleanup settings from environment variables (and `.env` locally via `python-dotenv`).
- **`lossless-broker/app/flac_meta.py`**
  - ISO 3901 ISRC normalization (`^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$`, matching Android's `BiniLyricsSource.normalizeIsrc` and preventing path traversal).
  - Pure-Python FLAC `STREAMINFO` header parser extracting `bit_depth`, `sample_rate`, and `channels` (matching Android's `AudioFileFacts.parseFlacStreamInfo`).
- **`lossless-broker/app/db.py`**
  - WAL-mode SQLite store (`invite_tokens`, `token_daily_misses`, `tracks`).
  - Invite tokens are stored as SHA-256 hashes only (never plaintext); raw bearer tokens are returned once at creation.
  - Atomic `BEGIN IMMEDIATE` daily UTC cache-miss quota checks and `last_played_at` upserts.
- **`lossless-broker/app/storage.py`**
  - `boto3` S3/R2 wrapper pinned to SigV4 (`signature_version="s3v4"`) with `request_checksum_calculation="when_required"` / `response_checksum_validation="when_required"` for Cloudflare R2 compatibility on modern `boto3`/`botocore`.
  - Supports `head_object` (404 vs real outage separation), 64-byte ranged FLAC header probes, 15-minute presigned `GET` URLs, `upload_file` with `ContentType: audio/flac` + user metadata (`bit-depth`, `sample-rate`, `channels`), `delete_object`, and paginated `list_objects_v2`.
- **`lossless-broker/app/fetcher.py`**
  - Exposes the `fetch_flac_by_isrc(isrc: str) -> Path` stub for Hoa to plug in their lossless source.
- **`lossless-broker/app/main.py`**
  - `GET /v1/resolve/{isrc}`:
    - Validates `Authorization: Bearer <token>` against SQLite (`401` invalid/missing, `403` revoked/expired).
    - **Cache hit in R2 (`flac/{isrc}.flac`):** resolves `bitDepth`/`sampleRate`/`channels` (SQLite → R2 metadata → one-time 64-byte FLAC header probe), updates `last_played_at`, and returns `200 OK` with `streamUrl` (15-minute presigned `GET` URL), `mimeType`, `bitDepth`, `sampleRate`, `channels`, `expiresIn`, and `expiresAt`.
    - **Cache miss:** deduplicates in-flight fetches, enforces per-token daily UTC cache-miss limits (`429 Too Many Requests` + `Retry-After`), spawns a bounded background fetch + FLAC validation + R2 upload task, and immediately returns `202 Accepted` (`{"status": "queued", "isrc": ..., "alreadyQueued": ...}`).
  - `POST /v1/admin/tokens`: protected by `ADMIN_TOKEN` (`hmac.compare_digest`, fails closed with `503` if unset); supports `action: "create"` (`201 Created`) and `action: "revoke"` by `tokenId`/`token_id` or raw `token` (`200 OK`).
  - `GET /v1/admin/tokens`: lists token metadata and `missesToday` (never raw secrets).
  - `POST /v1/admin/cleanup` & lifespan scheduler: deletes R2 FLAC files unplayed for `RETENTION_DAYS` (default `60`) days (both SQLite-tracked tracks and optionally untracked stale objects under `flac/`) and prunes old daily-miss rows.
  - `GET /healthz`: unauthenticated liveness check.
- **`lossless-broker/Dockerfile`**, **`.dockerignore`**, **`.env.example`**, **`.gitignore`**, **`requirements.txt`**, **`requirements-dev.txt`**, **`README.md`**, and **`tests/test_broker.py`**.

---

## 2. Verified (and how)

1. Installed `requirements-dev.txt` into an isolated local venv (`lossless-broker/.venv`) on Python 3.14.3 (`fastapi 0.168.1`, `uvicorn 0.57.0`, `boto3 1.45.0`, `pydantic 2.14.4`, `pytest 8.4.2`).
2. Ran `.\.venv\Scripts\python.exe -m pytest -v` inside `lossless-broker/`:
   - **18 passed, 0 failed** covering ISRC validation, FLAC `STREAMINFO` parsing (16/24-bit, 44.1–192 kHz), admin token create/revoke/list/hashing, expired/revoked auth, `200 OK` presigned URL + `last_played_at` + one-time header probe, `202 Accepted` async fetch/upload + in-flight deduplication + daily miss `429` & UTC rollover, 60-day cleanup (tracked + untracked + retry on S3 error + scheduled lifespan loop), and real `boto3` SigV4 presigned URL generation + `botocore.stub.Stubber` error handling.
3. Verified `git status` shows no stray `.venv`, `.db`, or cache artifacts.

---

## 3. Not yet verified

- **`docker build` / `docker run`** was not run locally.
- **Live Cloudflare R2 / AWS S3 bucket** presigned streaming and uploads were not exercised against real credentials.
- **`fetch_flac_by_isrc(isrc) -> Path`** is intentionally left as a `NotImplementedError` stub in `lossless-broker/app/fetcher.py`.
- **Android client end-to-end playback** against the running broker (from `handoff/2026-12-14-remote-lossless-hires.md`) has not been run yet.

---

## 4. Exact next steps

1. Copy `lossless-broker/.env.example` to `lossless-broker/.env` and fill in Cloudflare R2 credentials plus a random `ADMIN_TOKEN`.
2. Implement `fetch_flac_by_isrc(isrc: str) -> Path` in `lossless-broker/app/fetcher.py` (set `DELETE_LOCAL_AFTER_UPLOAD=true` if writing to a temp folder).
3. Run locally (`uvicorn app.main:app --host 0.0.0.0 --port 8000`) or via Docker (`docker build` + `docker run -v lossless_broker_data:/data ...`), mint an invite token via `POST /v1/admin/tokens`, and enter the broker URL + token in PixlAudio **Settings › Playback › Remote Lossless Catalog**.
