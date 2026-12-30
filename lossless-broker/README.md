# PixlAudio Lossless FLAC Broker

A lightweight FastAPI + `boto3` presigned-URL broker for an ISRC-keyed S3 / Cloudflare R2 FLAC bucket (`flac/{isrc}.flac`). Designed to pair directly with PixlAudio's **Remote Lossless Catalog** client (`Settings › Playback › Remote Lossless Catalog`).

## Features

- **Bearer invite-token auth** backed by SQLite (SHA-256 hashed tokens, never stored in plaintext) with **per-token daily UTC cache-miss limits** (`429 Too Many Requests` + `Retry-After` once exhausted).
- **Admin token management** via `POST /v1/admin/tokens` (`create` / `revoke`) and `GET /v1/admin/tokens` protected by `ADMIN_TOKEN`.
- **Fast ISRC resolution** via `GET /v1/resolve/{isrc}`:
  - **Cache hit in R2:** updates `last_played_at` in SQLite, resolves `bitDepth`/`sampleRate`/`channels` (from SQLite, R2 user metadata, or a 64-byte ranged FLAC `STREAMINFO` probe), and returns `200 OK` with a 15-minute SigV4 presigned `GET` URL (`streamUrl`).
  - **Cache miss in R2:** deduplicates in-flight fetches, enforces the token's daily cache-miss quota, queues a background job calling `fetch_flac_by_isrc(isrc) -> Path` (which validates the FLAC header and uploads to `flac/{isrc}.flac`), and immediately returns `202 Accepted` so PixlAudio falls back without stalling.
- **60-day unplayed cleanup:** periodic background sweep deletes R2 files unplayed for `RETENTION_DAYS` (default `60`) days and cleans up SQLite records (also triggerable on demand via `POST /v1/admin/cleanup`).

## Quick Start (Local)

```bash
cd lossless-broker
cp .env.example .env
# Edit .env with your R2/S3 credentials and a random ADMIN_TOKEN

python -m venv .venv
# Windows PowerShell: .\.venv\Scripts\Activate.ps1
# macOS/Linux:        source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

## Quick Start (Docker)

```bash
cd lossless-broker
cp .env.example .env
# Edit .env (keep SQLITE_PATH=/data/broker.db for the container volume)

docker build -t pixlaudio-lossless-broker .
docker run -d \
  --name lossless-broker \
  --restart unless-stopped \
  -p 8000:8000 \
  --env-file .env \
  -v lossless_broker_data:/data \
  pixlaudio-lossless-broker
```

> Put a TLS-terminating reverse proxy (Caddy, Cloudflare Tunnel, nginx, Tailscale Funnel, etc.) in front of port `8000` for public access — PixlAudio enforces HTTPS for non-LAN broker endpoints.

## Implementing `fetch_flac_by_isrc`

Edit [`app/fetcher.py`](app/fetcher.py) and implement `fetch_flac_by_isrc(isrc: str) -> Path` so it returns the local `Path` to a valid `.flac` file for the normalized 12-character ISRC (e.g. `USUG11904206`).

On upload, the broker:
1. Parses the file's `fLaC` `STREAMINFO` header (rejecting corrupt/non-FLAC files).
2. Uploads to `flac/{isrc}.flac` with `Content-Type: audio/flac` and user metadata (`bit-depth`, `sample-rate`, `channels`).
3. Stores the track metadata and `last_played_at` in SQLite.
4. Optionally deletes the local file after upload if `DELETE_LOCAL_AFTER_UPLOAD=true`.

## API Reference

### Create an invite token

```bash
curl -X POST http://localhost:8000/v1/admin/tokens \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"action": "create", "label": "hoa-pixel10", "dailyMissLimit": 25}'
```

Response (`201 Created` — raw `token` is only shown once):

```json
{
  "action": "created",
  "tokenId": "tok_8f3a91c0d2b4e5f6",
  "token": "pxl_...",
  "tokenPrefix": "pxl_...",
  "label": "hoa-pixel10",
  "dailyMissLimit": 25,
  "revoked": false,
  "createdAt": "2026-12-15T11:30:00Z",
  "expiresAt": null
}
```

### Revoke an invite token

Revoke by `tokenId` (or raw `token`):

```bash
curl -X POST http://localhost:8000/v1/admin/tokens \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"action": "revoke", "tokenId": "tok_8f3a91c0d2b4e5f6"}'
```

### Resolve a track by ISRC

```bash
curl -i http://localhost:8000/v1/resolve/USUG11904206 \
  -H "Authorization: Bearer $INVITE_TOKEN"
```

- **`200 OK`** (cached in R2):
  ```json
  {
    "isrc": "USUG11904206",
    "streamUrl": "https://<account>.r2.cloudflarestorage.com/pixlaudio-flac/flac/USUG11904206.flac?X-Amz-Algorithm=AWS4-HMAC-SHA256&...",
    "mimeType": "audio/flac",
    "bitDepth": 24,
    "sampleRate": 192000,
    "channels": 2,
    "expiresIn": 900,
    "expiresAt": 1797335100
  }
  ```
- **`202 Accepted`** (not in R2 — background fetch queued):
  ```json
  {
    "status": "queued",
    "isrc": "USUG11904206",
    "alreadyQueued": false
  }
  ```
- **`429 Too Many Requests`**: daily cache-miss limit exhausted (`Retry-After` set to seconds until next UTC midnight).

### Other endpoints

- `GET /v1/admin/tokens` — list token metadata and today's miss counts (requires `ADMIN_TOKEN`).
- `POST /v1/admin/cleanup` — run one 60-day unplayed cleanup sweep immediately (requires `ADMIN_TOKEN`).
- `GET /healthz` — unauthenticated liveness check (`{"status": "ok"}`).

## Running Tests

```bash
pip install -r requirements-dev.txt
pytest -v
```
