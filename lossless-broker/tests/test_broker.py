"""Comprehensive tests for the PixlAudio Lossless FLAC Broker."""

from __future__ import annotations

import sqlite3
import sys
import threading
import time
from collections.abc import Iterator
from pathlib import Path
from urllib.parse import parse_qs, urlparse

import boto3
import pytest
from botocore.stub import Stubber
from fastapi.testclient import TestClient

from app.config import Settings
from app.fetcher import (
    FetcherError,
    FetcherNotConfiguredError,
    cleanup_fetched_path,
    fetch_flac_by_isrc,
)
from app.flac_meta import FlacMetadata, normalize_isrc, parse_flac_header
from app.main import create_app
from app.storage import ObjectInfo, S3Storage, StorageError, StoredObjectSummary


def make_flac_bytes(*, sample_rate: int = 192_000, channels: int = 2, bit_depth: int = 24) -> bytes:
    """Build a minimal valid FLAC header (`fLaC` + 34-byte STREAMINFO)."""
    streaminfo = bytearray(34)
    # min/max block size (4096)
    streaminfo[0:2] = (4096).to_bytes(2, "big")
    streaminfo[2:4] = (4096).to_bytes(2, "big")
    # Pack 20-bit sample_rate, 3-bit (channels - 1), 5-bit (bit_depth - 1), 36-bit total_samples
    packed_64 = (
        ((sample_rate & 0xFFFFF) << 44)
        | (((channels - 1) & 0x07) << 41)
        | (((bit_depth - 1) & 0x1F) << 36)
        | 44_100
    )
    streaminfo[10:18] = packed_64.to_bytes(8, "big")
    header = b"fLaC" + bytes([0x80, 0x00, 0x00, 34]) + bytes(streaminfo)
    return header + b"\x00" * 32


class FakeClock:
    def __init__(self, start: int = 1_797_300_000) -> None:
        self.current = start

    def __call__(self) -> int:
        return self.current

    def advance(self, seconds: int) -> None:
        self.current += seconds


class FakeStorage:
    """In-memory S3/R2 fake supporting metadata, header probes, uploads, deletes, and errors."""

    def __init__(self, clock: FakeClock) -> None:
        self.clock = clock
        self.objects: dict[str, dict] = {}
        self.header_reads: list[str] = []
        self.presign_calls: list[tuple[str, int]] = []
        self.deleted_keys: list[str] = []
        self.fail_head: bool = False
        self.fail_delete_keys: set[str] = set()

    def put_raw(
        self,
        key: str,
        data: bytes,
        *,
        metadata: dict[str, str] | None = None,
        last_modified: int | None = None,
    ) -> None:
        self.objects[key] = {
            "data": data,
            "metadata": {k.lower(): v for k, v in (metadata or {}).items()},
            "last_modified": self.clock() if last_modified is None else last_modified,
        }

    def head_object(self, key: str) -> ObjectInfo | None:
        if self.fail_head:
            raise StorageError("simulated R2 outage")
        entry = self.objects.get(key)
        if entry is None:
            return None
        return ObjectInfo(
            key=key,
            size_bytes=len(entry["data"]),
            last_modified_epoch=entry["last_modified"],
            metadata=dict(entry["metadata"]),
        )

    def read_header_bytes(self, key: str, num_bytes: int = 64) -> bytes:
        self.header_reads.append(key)
        entry = self.objects.get(key)
        if entry is None:
            raise StorageError(f"missing key {key}")
        return entry["data"][:num_bytes]

    def presign_get_url(self, key: str, expires_in: int) -> str:
        self.presign_calls.append((key, expires_in))
        return (
            f"https://example-account.r2.cloudflarestorage.com/pixlaudio-flac/{key}"
            f"?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=fake&X-Amz-Expires={expires_in}"
            f"&X-Amz-Signature=deadbeef"
        )

    def upload_flac(self, key: str, local_path: Path, meta: FlacMetadata) -> int:
        data = local_path.read_bytes()
        user_meta: dict[str, str] = {}
        if meta.bit_depth is not None:
            user_meta["bit-depth"] = str(meta.bit_depth)
        if meta.sample_rate is not None:
            user_meta["sample-rate"] = str(meta.sample_rate)
        if meta.channels is not None:
            user_meta["channels"] = str(meta.channels)
        self.put_raw(key, data, metadata=user_meta)
        return len(data)

    def delete_object(self, key: str) -> None:
        if key in self.fail_delete_keys:
            raise StorageError(f"simulated delete failure for {key}")
        self.deleted_keys.append(key)
        self.objects.pop(key, None)

    def iter_objects(self, prefix: str) -> Iterator[StoredObjectSummary]:
        for key, entry in list(self.objects.items()):
            if key.startswith(prefix):
                yield StoredObjectSummary(key=key, last_modified_epoch=entry["last_modified"])


def build_settings(
    tmp_path: Path,
    *,
    admin_token: str = "super-secret-admin",
    default_daily_miss_limit: int = 25,
    retention_days: int = 60,
    delete_local_after_upload: bool = False,
    fetch_command_template: str = "",
    fetch_timeout_seconds: int = 120,
) -> Settings:
    return Settings(
        s3_endpoint_url="https://example-account.r2.cloudflarestorage.com",
        s3_bucket="pixlaudio-flac",
        s3_region="auto",
        s3_access_key_id="test-access-key",
        s3_secret_access_key="test-secret-key",
        s3_addressing_style="path",
        s3_key_prefix="flac",
        presign_ttl_seconds=900,
        sqlite_path=tmp_path / "broker.db",
        admin_token=admin_token,
        default_daily_miss_limit=default_daily_miss_limit,
        retention_days=retention_days,
        cleanup_interval_seconds=21_600,
        cleanup_initial_delay_seconds=60,
        cleanup_scan_untracked_s3=True,
        enable_cleanup_scheduler=False,
        max_concurrent_fetches=4,
        delete_local_after_upload=delete_local_after_upload,
        log_level="WARNING",
        fetch_command_template=fetch_command_template,
        fetch_timeout_seconds=fetch_timeout_seconds,
    )


def create_invite_token(
    client: TestClient,
    *,
    admin_token: str = "super-secret-admin",
    label: str = "test-user",
    daily_miss_limit: int | None = None,
    expires_at: int | None = None,
) -> dict:
    payload: dict = {"action": "create", "label": label}
    if daily_miss_limit is not None:
        payload["dailyMissLimit"] = daily_miss_limit
    if expires_at is not None:
        payload["expiresAt"] = expires_at
    resp = client.post(
        "/v1/admin/tokens",
        headers={"Authorization": f"Bearer {admin_token}"},
        json=payload,
    )
    assert resp.status_code == 201, resp.text
    return resp.json()


# ---------------------------------------------------------------------------
# Unit tests: FLAC header parsing & ISRC normalization
# ---------------------------------------------------------------------------


def test_normalize_isrc_and_reject_traversal() -> None:
    assert normalize_isrc("US-UG1-19-04206") == "USUG11904206"
    assert normalize_isrc("  gbduw0000053 ") == "GBDUW0000053"
    assert normalize_isrc("../etc/passwd") is None
    assert normalize_isrc("USUG1190420") is None
    assert normalize_isrc("12UG11904206") is None
    assert normalize_isrc("") is None


@pytest.mark.parametrize(
    ("sr", "ch", "bd"),
    [
        (44_100, 2, 16),
        (48_000, 1, 24),
        (96_000, 2, 24),
        (192_000, 2, 24),
    ],
)
def test_parse_flac_header_round_trip(sr: int, ch: int, bd: int) -> None:
    meta = parse_flac_header(make_flac_bytes(sample_rate=sr, channels=ch, bit_depth=bd))
    assert meta == FlacMetadata(bit_depth=bd, sample_rate=sr, channels=ch)


def test_parse_flac_header_rejects_invalid_bytes() -> None:
    assert parse_flac_header(b"ID3\x04\x00\x00\x00\x00\x00\x00" + b"\x00" * 40) is None
    assert parse_flac_header(b"fLaC") is None
    assert parse_flac_header(b"fLaC" + bytes([0x04, 0, 0, 34]) + b"\x00" * 40) is None


# ---------------------------------------------------------------------------
# Admin token creation, hashing, listing, revocation & auth enforcement
# ---------------------------------------------------------------------------


def test_admin_api_disabled_without_admin_token(tmp_path: Path) -> None:
    clock = FakeClock()
    storage = FakeStorage(clock)
    app = create_app(
        settings=build_settings(tmp_path, admin_token=""),
        storage=storage,
        clock=clock,
    )
    with TestClient(app) as client:
        resp = client.post(
            "/v1/admin/tokens",
            headers={"Authorization": "Bearer anything"},
            json={"action": "create", "label": "nope"},
        )
        assert resp.status_code == 503


def test_token_lifecycle_create_hash_list_and_revoke(tmp_path: Path) -> None:
    clock = FakeClock()
    storage = FakeStorage(clock)
    storage.put_raw(
        "flac/USUG11904206.flac",
        make_flac_bytes(sample_rate=96_000, channels=2, bit_depth=24),
    )
    settings = build_settings(tmp_path)
    app = create_app(settings=settings, storage=storage, clock=clock)

    with TestClient(app) as client:
        # Unauthenticated or bad admin token is rejected
        assert client.post("/v1/admin/tokens", json={"action": "create"}).status_code == 401
        assert (
            client.post(
                "/v1/admin/tokens",
                headers={"Authorization": "Bearer wrong-admin"},
                json={"action": "create"},
            ).status_code
            == 401
        )

        # Create two invite tokens
        created_a = create_invite_token(client, label="pixel-10", daily_miss_limit=10)
        created_b = create_invite_token(client, label="friend-1", daily_miss_limit=5)
        raw_a = created_a["token"]
        raw_b = created_b["token"]
        assert raw_a.startswith("pxl_")
        assert created_a["dailyMissLimit"] == 10

        # Confirm raw token is never stored in SQLite
        with sqlite3.connect(settings.sqlite_path) as conn:
            rows = conn.execute("SELECT id, token_hash, token_prefix FROM invite_tokens").fetchall()
            assert len(rows) == 2
            for row in rows:
                assert raw_a not in str(row)
                assert raw_b not in str(row)

        # Invite token cannot call admin endpoints
        assert (
            client.post(
                "/v1/admin/tokens",
                headers={"Authorization": f"Bearer {raw_a}"},
                json={"action": "create"},
            ).status_code
            == 401
        )

        # Valid invite token works on /v1/resolve
        res_ok = client.get(
            "/v1/resolve/USUG11904206",
            headers={"Authorization": f"Bearer {raw_a}"},
        )
        assert res_ok.status_code == 200

        # Revoke token A by tokenId
        rev_a = client.post(
            "/v1/admin/tokens",
            headers={"Authorization": "Bearer super-secret-admin"},
            json={"action": "revoke", "tokenId": created_a["tokenId"]},
        )
        assert rev_a.status_code == 200
        assert rev_a.json()["revoked"] is True

        # Revoked token A is rejected with 403
        res_revoked = client.get(
            "/v1/resolve/USUG11904206",
            headers={"Authorization": f"Bearer {raw_a}"},
        )
        assert res_revoked.status_code == 403

        # Revoke token B by raw token
        rev_b = client.post(
            "/v1/admin/tokens",
            headers={"Authorization": "Bearer super-secret-admin"},
            json={"action": "revoke", "token": raw_b},
        )
        assert rev_b.status_code == 200
        assert rev_b.json()["tokenId"] == created_b["tokenId"]
        assert (
            client.get(
                "/v1/resolve/USUG11904206",
                headers={"Authorization": f"Bearer {raw_b}"},
            ).status_code
            == 403
        )

        # Unknown token revocation returns 404
        assert (
            client.post(
                "/v1/admin/tokens",
                headers={"Authorization": "Bearer super-secret-admin"},
                json={"action": "revoke", "tokenId": "tok_doesnotexist"},
            ).status_code
            == 404
        )

        # Listing tokens shows both as revoked without leaking raw secrets
        listed = client.get(
            "/v1/admin/tokens",
            headers={"Authorization": "Bearer super-secret-admin"},
        )
        assert listed.status_code == 200
        items = listed.json()
        assert len(items) == 2
        assert all(item["revoked"] is True for item in items)
        assert raw_a not in listed.text and raw_b not in listed.text


def test_expired_token_is_rejected(tmp_path: Path) -> None:
    clock = FakeClock(start=1_797_300_000)
    storage = FakeStorage(clock)
    storage.put_raw("flac/USUG11904206.flac", make_flac_bytes())
    app = create_app(settings=build_settings(tmp_path), storage=storage, clock=clock)

    with TestClient(app) as client:
        tok = create_invite_token(client, label="short-lived", expires_at=clock() + 60)["token"]
        assert (
            client.get("/v1/resolve/USUG11904206", headers={"Authorization": f"Bearer {tok}"}).status_code
            == 200
        )
        clock.advance(61)
        assert (
            client.get("/v1/resolve/USUG11904206", headers={"Authorization": f"Bearer {tok}"}).status_code
            == 403
        )


# ---------------------------------------------------------------------------
# Cache hit (`200 OK`): presigned URL, metadata probe, last_played_at
# ---------------------------------------------------------------------------


def test_resolve_cache_hit_probes_flac_once_and_updates_last_played_at(tmp_path: Path) -> None:
    clock = FakeClock(start=1_797_300_000)
    storage = FakeStorage(clock)
    storage.put_raw(
        "flac/USUG11904206.flac",
        make_flac_bytes(sample_rate=192_000, channels=2, bit_depth=24),
        metadata={},  # simulate pre-existing R2 file with no custom headers
    )
    app = create_app(settings=build_settings(tmp_path), storage=storage, clock=clock)

    with TestClient(app) as client:
        tok = create_invite_token(client, label="hoa", daily_miss_limit=0)["token"]

        # Cache hit works even with dailyMissLimit=0 and accepts hyphenated ISRC
        r1 = client.get(
            "/v1/resolve/us-ug1-19-04206",
            headers={"Authorization": f"Bearer {tok}"},
        )
        assert r1.status_code == 200
        body = r1.json()
        assert body["isrc"] == "USUG11904206"
        assert body["mimeType"] == "audio/flac"
        assert body["bitDepth"] == 24
        assert body["sampleRate"] == 192_000
        assert body["channels"] == 2
        assert body["expiresIn"] == 900
        assert body["expiresAt"] == clock() + 900
        assert "X-Amz-Signature=" in body["streamUrl"]
        assert "X-Amz-Expires=900" in body["streamUrl"]
        assert storage.header_reads == ["flac/USUG11904206.flac"]
        assert storage.presign_calls == [("flac/USUG11904206.flac", 900)]

        first_played = app.state.broker.db.get_track("USUG11904206")
        assert first_played is not None
        assert first_played.last_played_at == 1_797_300_000

        # Second hit advances last_played_at without re-reading R2 bytes
        clock.advance(120)
        r2 = client.get(
            "/v1/resolve/USUG11904206",
            headers={"Authorization": f"Bearer {tok}"},
        )
        assert r2.status_code == 200
        assert storage.header_reads == ["flac/USUG11904206.flac"]  # still only 1 probe
        second_played = app.state.broker.db.get_track("USUG11904206")
        assert second_played is not None
        assert second_played.last_played_at == 1_797_300_120


def test_resolve_invalid_isrc_and_storage_outage(tmp_path: Path) -> None:
    clock = FakeClock()
    storage = FakeStorage(clock)
    app = create_app(settings=build_settings(tmp_path), storage=storage, clock=clock)

    with TestClient(app) as client:
        tok = create_invite_token(client, label="hoa", daily_miss_limit=1)["token"]

        assert (
            client.get("/v1/resolve/not-an-isrc", headers={"Authorization": f"Bearer {tok}"}).status_code
            == 400
        )

        # R2 outage returns 502 and must NOT burn daily miss quota
        storage.fail_head = True
        assert (
            client.get("/v1/resolve/USUG11904206", headers={"Authorization": f"Bearer {tok}"}).status_code
            == 502
        )
        storage.fail_head = False
        listed = client.get("/v1/admin/tokens", headers={"Authorization": "Bearer super-secret-admin"}).json()
        assert listed[0]["missesToday"] == 0


# ---------------------------------------------------------------------------
# Cache miss (`202 Accepted`), background fetch/upload, dedupe, & daily limits
# ---------------------------------------------------------------------------


def test_resolve_cache_miss_queues_background_fetch_and_uploads_to_r2(tmp_path: Path) -> None:
    clock = FakeClock(start=1_797_300_000)
    storage = FakeStorage(clock)
    staged_dir = tmp_path / "staged"
    staged_dir.mkdir()
    fetch_calls: list[str] = []

    def fake_fetcher(isrc: str) -> Path:
        fetch_calls.append(isrc)
        path = staged_dir / f"{isrc}.flac"
        path.write_bytes(make_flac_bytes(sample_rate=96_000, channels=2, bit_depth=24))
        return path

    app = create_app(
        settings=build_settings(tmp_path, delete_local_after_upload=True),
        storage=storage,
        fetcher=fake_fetcher,
        clock=clock,
    )

    with TestClient(app) as client:
        tok = create_invite_token(client, label="hoa", daily_miss_limit=5)["token"]

        miss = client.get("/v1/resolve/GBDUW0000053", headers={"Authorization": f"Bearer {tok}"})
        assert miss.status_code == 202
        assert miss.json() == {"status": "queued", "isrc": "GBDUW0000053", "alreadyQueued": False}

        # Wait for the background upload to finish
        deadline = time.monotonic() + 5.0
        while "flac/GBDUW0000053.flac" not in storage.objects and time.monotonic() < deadline:
            time.sleep(0.02)

        assert fetch_calls == ["GBDUW0000053"]
        assert "flac/GBDUW0000053.flac" in storage.objects
        assert not (staged_dir / "GBDUW0000053.flac").exists()  # cleaned up because delete_local_after_upload=True

        # Next resolve is a 200 OK cache hit using the uploaded metadata (no R2 header probe needed!)
        hit = client.get("/v1/resolve/GBDUW0000053", headers={"Authorization": f"Bearer {tok}"})
        assert hit.status_code == 200
        body = hit.json()
        assert body["bitDepth"] == 24
        assert body["sampleRate"] == 96_000
        assert body["channels"] == 2
        assert storage.header_reads == []


def test_in_flight_deduplication_and_daily_miss_limits(tmp_path: Path) -> None:
    clock = FakeClock(start=1_797_300_000)  # 2026-12-15T02:00:00Z
    storage = FakeStorage(clock)
    gate = threading.Event()
    started = threading.Event()
    staged_dir = tmp_path / "staged"
    staged_dir.mkdir()
    fetch_calls: list[str] = []

    def blocking_fetcher(isrc: str) -> Path:
        fetch_calls.append(isrc)
        started.set()
        gate.wait(timeout=5.0)
        path = staged_dir / f"{isrc}.flac"
        path.write_bytes(make_flac_bytes(sample_rate=44_100, channels=2, bit_depth=16))
        return path

    app = create_app(
        settings=build_settings(tmp_path),
        storage=storage,
        fetcher=blocking_fetcher,
        clock=clock,
    )

    with TestClient(app) as client:
        tok = create_invite_token(client, label="limited", daily_miss_limit=2)["token"]
        headers = {"Authorization": f"Bearer {tok}"}

        # Miss #1 starts fetching and blocks on `gate`
        r1 = client.get("/v1/resolve/USUG11900001", headers=headers)
        assert r1.status_code == 202
        assert r1.json()["alreadyQueued"] is False
        assert started.wait(timeout=3.0)

        # Duplicate request for the same in-flight ISRC does NOT spawn another fetch or burn quota
        r1_dup = client.get("/v1/resolve/USUG11900001", headers=headers)
        assert r1_dup.status_code == 202
        assert r1_dup.json()["alreadyQueued"] is True

        gate.set()
        deadline = time.monotonic() + 5.0
        while "flac/USUG11900001.flac" not in storage.objects and time.monotonic() < deadline:
            time.sleep(0.02)
        assert fetch_calls == ["USUG11900001"]

        # Miss #2 succeeds and uses the 2nd and final daily miss
        r2 = client.get("/v1/resolve/USUG11900002", headers=headers)
        assert r2.status_code == 202

        # Miss #3 hits daily limit -> 429 Too Many Requests with Retry-After
        r3 = client.get("/v1/resolve/USUG11900003", headers=headers)
        assert r3.status_code == 429
        assert int(r3.headers["Retry-After"]) > 0

        # Advancing clock into next UTC day resets quota
        clock.advance(86_400)
        r4 = client.get("/v1/resolve/USUG11900003", headers=headers)
        assert r4.status_code == 202


def test_stub_fetcher_and_invalid_fetched_file_do_not_upload(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    # Unset FETCH_COMMAND_TEMPLATE raises a clear FetcherNotConfiguredError (NotImplementedError subclass)
    monkeypatch.delenv("FETCH_COMMAND_TEMPLATE", raising=False)
    with pytest.raises(FetcherNotConfiguredError, match="FETCH_COMMAND_TEMPLATE"):
        fetch_flac_by_isrc("USUG11904206")

    clock = FakeClock()
    storage = FakeStorage(clock)
    bad_file = tmp_path / "corrupt.flac"
    bad_file.write_bytes(b"not a real flac file")

    done = threading.Event()

    def bad_fetcher(_isrc: str) -> Path:
        done.set()
        return bad_file

    app = create_app(
        settings=build_settings(tmp_path),
        storage=storage,
        fetcher=bad_fetcher,
        clock=clock,
    )
    with TestClient(app) as client:
        tok = create_invite_token(client, label="hoa")["token"]
        resp = client.get("/v1/resolve/USUG11904206", headers={"Authorization": f"Bearer {tok}"})
        assert resp.status_code == 202
        assert done.wait(timeout=3.0)
        # Allow the worker to finish rejecting the file
        time.sleep(0.1)
        assert "flac/USUG11904206.flac" not in storage.objects


# ---------------------------------------------------------------------------
# Configurable shell fetcher (`FETCH_COMMAND_TEMPLATE` & `FETCH_TIMEOUT_SECONDS`)
# ---------------------------------------------------------------------------


def _write_fake_cli_script(tmp_path: Path, body: str, name: str = "fake_fetch_cli.py") -> Path:
    script = tmp_path / name
    script.write_text(body, encoding="utf-8")
    return script


def test_settings_from_env_loads_fetch_config(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("FETCH_COMMAND_TEMPLATE", raising=False)
    monkeypatch.delenv("FETCH_TIMEOUT_SECONDS", raising=False)
    default_cfg = Settings.from_env(load_dotenv_file=False)
    assert default_cfg.fetch_command_template == ""
    assert default_cfg.fetch_timeout_seconds == 120

    monkeypatch.setenv("FETCH_COMMAND_TEMPLATE", "my-cli --isrc {isrc} --out {out_dir}")
    monkeypatch.setenv("FETCH_TIMEOUT_SECONDS", "45")
    custom_cfg = Settings.from_env(load_dotenv_file=False)
    assert custom_cfg.fetch_command_template == "my-cli --isrc {isrc} --out {out_dir}"
    assert custom_cfg.fetch_timeout_seconds == 45

    monkeypatch.setenv("FETCH_TIMEOUT_SECONDS", "0")
    with pytest.raises(ValueError, match="FETCH_TIMEOUT_SECONDS"):
        Settings.from_env(load_dotenv_file=False)


@pytest.mark.parametrize(
    "unsafe_isrc",
    [
        "",
        "US-UG1-19-04206",
        "USUG11904206; echo pwned",
        "USUG11904206 & calc",
        "../USUG11904206",
        "USUG 11904206",
        "USUG$(whoami)",
    ],
)
def test_fetch_command_rejects_unsafe_isrc_before_execution(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
    unsafe_isrc: str,
) -> None:
    marker = tmp_path / "should_not_exist.txt"
    script = _write_fake_cli_script(
        tmp_path,
        f"from pathlib import Path\nPath({str(marker)!r}).write_text('ran', encoding='utf-8')\n",
    )
    monkeypatch.setenv(
        "FETCH_COMMAND_TEMPLATE",
        f'"{sys.executable}" "{script}" --isrc {{isrc}} --out {{out_dir}}',
    )

    with pytest.raises(ValueError, match="alphanumeric"):
        fetch_flac_by_isrc(unsafe_isrc)
    assert not marker.exists()


def test_fetch_command_template_success_and_broker_end_to_end(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    flac_bytes = make_flac_bytes(sample_rate=192_000, channels=2, bit_depth=24)
    script = _write_fake_cli_script(
        tmp_path,
        f"""import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--isrc", required=True)
parser.add_argument("--out", required=True)
args = parser.parse_args()

nested = Path(args.out) / "album"
nested.mkdir(parents=True, exist_ok=True)
(nested / f"{{args.isrc}}.flac").write_bytes({flac_bytes!r})
""",
    )
    template = f'"{sys.executable}" "{script}" --isrc {{isrc}} --out {{out_dir}}'

    # 1. Direct fetch_flac_by_isrc() reads FETCH_COMMAND_TEMPLATE from the environment
    monkeypatch.setenv("FETCH_COMMAND_TEMPLATE", template)
    monkeypatch.setenv("FETCH_TIMEOUT_SECONDS", "30")
    fetched = fetch_flac_by_isrc("USUG11904206")
    temp_staging_dir = fetched.parent.parent
    try:
        assert fetched.is_file()
        assert fetched.name == "USUG11904206.flac"
        assert parse_flac_header(fetched.read_bytes()) == FlacMetadata(
            bit_depth=24,
            sample_rate=192_000,
            channels=2,
        )
    finally:
        cleanup_fetched_path(fetched)
    assert not fetched.exists()
    assert not temp_staging_dir.exists()

    # 2. End-to-end BrokerRuntime cache miss -> FETCH_COMMAND_TEMPLATE -> R2 upload -> 200 OK
    monkeypatch.delenv("FETCH_COMMAND_TEMPLATE", raising=False)
    clock = FakeClock(start=1_797_300_000)
    storage = FakeStorage(clock)
    app = create_app(
        settings=build_settings(
            tmp_path,
            delete_local_after_upload=True,
            fetch_command_template=template,
            fetch_timeout_seconds=30,
        ),
        storage=storage,
        clock=clock,
    )
    with TestClient(app) as client:
        tok = create_invite_token(client, label="hoa-cli-test")["token"]
        headers = {"Authorization": f"Bearer {tok}"}

        miss = client.get("/v1/resolve/GBDUW0000053", headers=headers)
        assert miss.status_code == 202

        deadline = time.monotonic() + 5.0
        while "flac/GBDUW0000053.flac" not in storage.objects and time.monotonic() < deadline:
            time.sleep(0.02)

        assert "flac/GBDUW0000053.flac" in storage.objects

        hit = client.get("/v1/resolve/GBDUW0000053", headers=headers)
        assert hit.status_code == 200
        body = hit.json()
        assert body["isrc"] == "GBDUW0000053"
        assert body["bitDepth"] == 24
        assert body["sampleRate"] == 192_000
        assert body["channels"] == 2


def test_fetch_command_template_errors_no_flac_nonzero_and_timeout(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    # 1. Command succeeds (exit 0) but writes no .flac file -> FileNotFoundError
    no_flac_script = _write_fake_cli_script(
        tmp_path,
        """import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--out", required=True)
args = parser.parse_args()
(Path(args.out) / "cover.jpg").write_bytes(b"jpeg")
""",
        name="no_flac_cli.py",
    )
    monkeypatch.setenv(
        "FETCH_COMMAND_TEMPLATE",
        f'"{sys.executable}" "{no_flac_script}" --out {{out_dir}}',
    )
    with pytest.raises(FileNotFoundError, match=r"no \.flac file"):
        fetch_flac_by_isrc("USUG11904206")

    # 2. Command exits non-zero -> FetcherError with exit status and stderr
    fail_script = _write_fake_cli_script(
        tmp_path,
        "import sys\nsys.stderr.write('upstream track unavailable\\n')\nsys.exit(3)\n",
        name="fail_cli.py",
    )
    monkeypatch.setenv(
        "FETCH_COMMAND_TEMPLATE",
        f'"{sys.executable}" "{fail_script}"',
    )
    with pytest.raises(FetcherError, match="exited with status 3.*upstream track unavailable"):
        fetch_flac_by_isrc("USUG11904206")

    # 3. Command exceeds timeout -> TimeoutError
    slow_script = _write_fake_cli_script(
        tmp_path,
        "import time\ntime.sleep(5)\n",
        name="slow_cli.py",
    )
    monkeypatch.setenv(
        "FETCH_COMMAND_TEMPLATE",
        f'"{sys.executable}" "{slow_script}"',
    )
    monkeypatch.setenv("FETCH_TIMEOUT_SECONDS", "1")
    with pytest.raises(TimeoutError, match="timed out after 1s"):
        fetch_flac_by_isrc("USUG11904206")


def test_fetch_by_isrc_wrapper_script_with_local_audio_cli(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    flac_bytes = make_flac_bytes(sample_rate=96_000, channels=2, bit_depth=24)
    fake_cli = _write_fake_cli_script(
        tmp_path,
        f"""import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("--isrc", required=True)
parser.add_argument("--out", required=True)
args = parser.parse_args()
(Path(args.out) / f"{{args.isrc}}.flac").write_bytes({flac_bytes!r})
""",
        name="fake_spotiflac.py",
    )

    # Test the exact relative command configured in .env: `python fetch_by_isrc.py {isrc} {out_dir}`
    monkeypatch.setenv("FETCH_COMMAND_TEMPLATE", "python fetch_by_isrc.py {isrc} {out_dir}")
    monkeypatch.setenv("FETCH_TIMEOUT_SECONDS", "30")
    monkeypatch.setenv("LOCAL_AUDIO_CLI", f'"{sys.executable}" "{fake_cli}"')
    monkeypatch.delenv("LOCAL_AUDIO_CLI_ARGS", raising=False)

    fetched = fetch_flac_by_isrc("USUG11904206")
    try:
        assert fetched.is_file()
        assert fetched.name == "USUG11904206.flac"
        assert parse_flac_header(fetched.read_bytes()) == FlacMetadata(
            bit_depth=24,
            sample_rate=96_000,
            channels=2,
        )
    finally:
        cleanup_fetched_path(fetched)

    # Missing LOCAL_AUDIO_CLI executable reports a clear exit-127 diagnostic
    monkeypatch.setenv("LOCAL_AUDIO_CLI", "definitely-missing-spotiflac-binary-xyz")
    with pytest.raises(FetcherError, match="exited with status 127.*was not found on PATH"):
        fetch_flac_by_isrc("USUG11904206")


# ---------------------------------------------------------------------------
# 60-day unplayed cleanup job
# ---------------------------------------------------------------------------


def test_cleanup_deletes_unplayed_60d_files_and_keeps_recently_played(tmp_path: Path) -> None:
    day = 86_400
    now = 1_800_000_000
    clock = FakeClock(start=now)
    storage = FakeStorage(clock)
    app = create_app(settings=build_settings(tmp_path, retention_days=60), storage=storage, clock=clock)

    with TestClient(app) as client:
        db = app.state.broker.db

        # 1. Tracked stale track (last played 61 days ago) -> MUST DELETE
        storage.put_raw("flac/USSTALE00001.flac", make_flac_bytes(), last_modified=now - 61 * day)
        db.upsert_track_played(
            isrc="USSTALE00001",
            s3_key="flac/USSTALE00001.flac",
            bit_depth=16,
            sample_rate=44_100,
            now=now - 61 * day,
        )

        # 2. Tracked active track (uploaded 90 days ago, played 10 days ago) -> MUST KEEP
        storage.put_raw("flac/USACTVE00002.flac", make_flac_bytes(), last_modified=now - 90 * day)
        db.upsert_track_played(
            isrc="USACTVE00002",
            s3_key="flac/USACTVE00002.flac",
            bit_depth=24,
            sample_rate=192_000,
            now=now - 10 * day,
        )

        # 3. Untracked stale R2 object (never in SQLite, LastModified 75 days ago) -> MUST DELETE
        storage.put_raw("flac/USORPHN00003.flac", make_flac_bytes(), last_modified=now - 75 * day)

        # 4. Untracked recent R2 object (LastModified 20 days ago) -> MUST KEEP
        storage.put_raw("flac/USFRESH00004.flac", make_flac_bytes(), last_modified=now - 20 * day)

        # 5. Tracked stale track whose S3 delete fails -> keep DB row for retry
        storage.put_raw("flac/USRETRY00005.flac", make_flac_bytes(), last_modified=now - 65 * day)
        storage.fail_delete_keys.add("flac/USRETRY00005.flac")
        db.upsert_track_played(
            isrc="USRETRY00005",
            s3_key="flac/USRETRY00005.flac",
            now=now - 65 * day,
        )

        # Seed an old daily-miss row (10 days ago) to verify pruning
        tok = create_invite_token(client, label="prune-test")["token"]
        tok_row = db.get_token_by_raw(tok)
        assert tok_row is not None
        db.consume_daily_miss(tok_row.id, 10, now=now - 10 * day)

        # Trigger cleanup via admin endpoint
        resp = client.post(
            "/v1/admin/cleanup",
            headers={"Authorization": "Bearer super-secret-admin"},
        )
        assert resp.status_code == 200
        report = resp.json()
        assert report["deletedTracked"] == 1
        assert report["deletedUntracked"] == 1
        assert report["failed"] == 1
        assert report["prunedMissRows"] == 1
        assert report["retentionDays"] == 60

        assert "flac/USSTALE00001.flac" not in storage.objects
        assert db.get_track("USSTALE00001") is None

        assert "flac/USACTVE00002.flac" in storage.objects
        assert db.get_track("USACTVE00002") is not None

        assert "flac/USORPHN00003.flac" not in storage.objects
        assert "flac/USFRESH00004.flac" in storage.objects

        # Failed delete stayed tracked so the next pass can retry
        assert "flac/USRETRY00005.flac" in storage.objects
        assert db.get_track("USRETRY00005") is not None


# ---------------------------------------------------------------------------
# Real boto3 S3Storage verification (SigV4 presigned URL + ClientError handling)
# ---------------------------------------------------------------------------


def test_real_boto3_s3_storage_presign_and_head_errors(tmp_path: Path) -> None:
    settings = build_settings(tmp_path)
    storage = S3Storage(settings)

    # Real boto3 SigV4 presigned URL for Cloudflare R2 endpoint
    url = storage.presign_get_url("flac/USUG11904206.flac", expires_in=900)
    parsed = urlparse(url)
    qs = parse_qs(parsed.query)
    assert parsed.scheme == "https"
    assert parsed.netloc == "example-account.r2.cloudflarestorage.com"
    assert parsed.path == "/pixlaudio-flac/flac/USUG11904206.flac"
    assert qs["X-Amz-Algorithm"] == ["AWS4-HMAC-SHA256"]
    assert qs["X-Amz-Expires"] == ["900"]
    assert "X-Amz-Signature" in qs

    # Verify head_object maps 404 -> None and 500 -> StorageError using botocore Stubber
    stub_client = boto3.client(
        "s3",
        endpoint_url=settings.s3_endpoint_url,
        region_name="auto",
        aws_access_key_id="test",
        aws_secret_access_key="test",
    )
    stubbed_storage = S3Storage(settings, client=stub_client)
    with Stubber(stub_client) as stubber:
        stubber.add_client_error(
            "head_object",
            service_error_code="404",
            service_message="Not Found",
            http_status_code=404,
            expected_params={"Bucket": "pixlaudio-flac", "Key": "flac/USUG11904206.flac"},
        )
        assert stubbed_storage.head_object("flac/USUG11904206.flac") is None

        stubber.add_client_error(
            "head_object",
            service_error_code="InternalError",
            service_message="R2 internal error",
            http_status_code=500,
            expected_params={"Bucket": "pixlaudio-flac", "Key": "flac/USUG11904206.flac"},
        )
        with pytest.raises(StorageError):
            stubbed_storage.head_object("flac/USUG11904206.flac")


def test_healthz_endpoint(tmp_path: Path) -> None:
    clock = FakeClock()
    app = create_app(
        settings=build_settings(tmp_path),
        storage=FakeStorage(clock),
        clock=clock,
    )
    with TestClient(app) as client:
        resp = client.get("/healthz")
        assert resp.status_code == 200
        assert resp.json() == {"status": "ok"}


def test_background_cleanup_scheduler_runs_in_lifespan(tmp_path: Path) -> None:
    day = 86_400
    now = 1_800_000_000
    clock = FakeClock(start=now)
    storage = FakeStorage(clock)
    storage.put_raw("flac/USAUTO000001.flac", make_flac_bytes(), last_modified=now - 61 * day)

    base = build_settings(tmp_path)
    settings = Settings(
        **{
            **base.__dict__,
            "enable_cleanup_scheduler": True,
            "cleanup_initial_delay_seconds": 0,
            "cleanup_interval_seconds": 3600,
        }
    )
    app = create_app(settings=settings, storage=storage, clock=clock)

    with TestClient(app) as client:
        assert client.get("/healthz").status_code == 200
        deadline = time.monotonic() + 3.0
        while "flac/USAUTO000001.flac" in storage.objects and time.monotonic() < deadline:
            time.sleep(0.02)
        assert "flac/USAUTO000001.flac" not in storage.objects

