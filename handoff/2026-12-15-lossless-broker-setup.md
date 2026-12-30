# Lossless Broker Local Wiring & Configurable Fetcher — 2026-12-15

Branch: `friends-polish-spatial-hrtf` (uncommitted working tree, continuing from `handoff/2026-12-14-remote-lossless-hires.md`).

## What Changed

1. **Configurable shell-command fetcher (`lossless-broker/app/fetcher.py`)**
   - Implemented `fetch_flac_by_isrc(isrc: str, *, command_template: str | None = None, timeout_seconds: int | None = None) -> Path`.
   - Strictly validates `isrc` matches `^[A-Za-z0-9]+$` (`ValueError` before formatting/execution).
   - Raises `FetcherNotConfiguredError` (subclass of `NotImplementedError` and `FetcherError`/`RuntimeError`) when `FETCH_COMMAND_TEMPLATE` is unset or empty.
   - Executes `FETCH_COMMAND_TEMPLATE` in an isolated `lossless-fetch-<isrc>-*` temp directory with `FETCH_TIMEOUT_SECONDS` (default `120`), supporting `{isrc}` and `{out_dir}` placeholders (as well as `FETCH_ISRC` / `FETCH_OUT_DIR` env vars).
   - Recursively locates the resulting `.flac` file inside `{out_dir}` (case-insensitive `.flac` suffix), preferring filenames containing the ISRC; cleans up the temp directory automatically on timeout (`TimeoutError`), non-zero exit (`FetcherError`), or missing `.flac` output (`FileNotFoundError`).
   - Added `cleanup_fetched_path(local_path)` so `BrokerRuntime._fetch_and_upload_sync` removes both the uploaded file and its `lossless-fetch-*` temp staging folder when `DELETE_LOCAL_AFTER_UPLOAD=true`.

2. **Broker config & `.env` template**
   - `lossless-broker/app/config.py`: added `fetch_command_template: str = ""` (`FETCH_COMMAND_TEMPLATE`) and `fetch_timeout_seconds: int = 120` (`FETCH_TIMEOUT_SECONDS`, validated `>= 1`).
   - `lossless-broker/app/main.py`: wired `BrokerRuntime` default fetcher to pass `settings.fetch_command_template` and `settings.fetch_timeout_seconds`, and call `cleanup_fetched_path` on post-upload cleanup.
   - `lossless-broker/.env.example`: documented `FETCH_COMMAND_TEMPLATE` and `FETCH_TIMEOUT_SECONDS=120`, and updated placeholder `S3_ENDPOINT_URL` from `https://<account-id>.r2.cloudflarestorage.com` to `https://replace-with-r2-account-id.r2.cloudflarestorage.com` so `botocore` accepts the placeholder URL during local bootstrapping before real R2 credentials are pasted in.

3. **Local bootstrap & runtime verification**
   - Created gitignored `lossless-broker/.env` from `.env.example` with a generated random `ADMIN_TOKEN` and R2 placeholders intact.
   - Verified `lossless-broker/.venv` has `requirements.txt` + `requirements-dev.txt` installed.
   - Started FastAPI locally via `uvicorn app.main:app --host 0.0.0.0 --port 8000`, verified `GET http://127.0.0.1:8000/healthz` returns `200 {"status":"ok"}`, and minted invite token (left out here).

4. **Tests**
   - Expanded `lossless-broker/tests/test_broker.py` to test `Settings.from_env` fetch config loading/validation, unsafe ISRC rejection before shell execution, `FETCH_COMMAND_TEMPLATE` success + end-to-end `BrokerRuntime` upload/resolve flow, missing `.flac` output, non-zero exit code, and timeout enforcement.
   - Ran `.\.venv\Scripts\python.exe -m pytest -v`: **28 passed, 0 failed**.

5. **Device install check**
   - Ran `adb devices -l`: no devices attached at the time, so `:app:installDebug` was skipped. Debug APKs from the prior build are present under `app/build/outputs/apk/debug/`.

## Update — R2 Credentials & `fetch_by_isrc.py` Wrapper

- Updated gitignored `lossless-broker/.env` with Cloudflare R2 endpoint/bucket (`pixlaudio-cache`), R2 credentials (kept strictly in gitignored `.env`), and `FETCH_COMMAND_TEMPLATE=python fetch_by_isrc.py {isrc} {out_dir}`.
- Added `lossless-broker/fetch_by_isrc.py`, which takes `<isrc> <out_dir>` and invokes a configurable local CLI via `LOCAL_AUDIO_CLI` (default `spotiflac`) and optional `LOCAL_AUDIO_CLI_ARGS` (default `--isrc {isrc} --out {out_dir}`) inside `<out_dir>`, verifying a `.flac` file is produced.
- Updated `lossless-broker/app/fetcher.py` so relative local scripts in `FETCH_COMMAND_TEMPLATE` (like `fetch_by_isrc.py`) resolve to their absolute path even when executed with `cwd=out_dir`, and prepended the active interpreter's directory to `PATH` so `python` resolves to `.venv`.
- Added unit test `test_fetch_by_isrc_wrapper_script_with_local_audio_cli` in `lossless-broker/tests/test_broker.py` and re-ran `pytest`: **29 passed, 0 failed**.
- Restarted Uvicorn on `0.0.0.0:8000` with reloaded `.env` and verified `GET http://127.0.0.1:8000/healthz` returns `200 {"status":"ok"}`.

## Next Steps for Hoa

- Ensure `spotiflac` (or another CLI set via `LOCAL_AUDIO_CLI` / `LOCAL_AUDIO_CLI_ARGS` in `lossless-broker/.env`) is installed on `PATH`, and restart Uvicorn if you change `.env`.
- Plug in Pixel 10 Pro (or connect wireless ADB) and run `.\gradlew.bat :app:installDebug` (or `adb install -r app\build\outputs\apk\debug\app-arm64-v8a-debug.apk`).
- Enter the broker URL (`http://<this PC on the Wi-Fi>:8000` over Wi-Fi, or `http://127.0.0.1:8000` with `adb reverse tcp:8000 tcp:8000`) and the `"pixel10"` Bearer token in PixlAudio's Remote Lossless Catalog settings.
