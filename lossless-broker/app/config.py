"""Runtime configuration loaded from environment variables."""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

from dotenv import load_dotenv


def _env_str(name: str, default: str = "") -> str:
    value = os.getenv(name)
    return default if value is None else value.strip()


def _env_int(name: str, default: int, *, minimum: int = 0) -> int:
    raw = os.getenv(name)
    if raw is None or not raw.strip():
        return default
    try:
        parsed = int(raw.strip())
    except ValueError as exc:
        raise ValueError(f"Environment variable {name} must be an integer, got {raw!r}") from exc
    if parsed < minimum:
        raise ValueError(f"Environment variable {name} must be >= {minimum}, got {parsed}")
    return parsed


def _env_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None or not raw.strip():
        return default
    normalized = raw.strip().lower()
    if normalized in {"1", "true", "yes", "on"}:
        return True
    if normalized in {"0", "false", "no", "off"}:
        return False
    raise ValueError(f"Environment variable {name} must be a boolean, got {raw!r}")


@dataclass(frozen=True)
class Settings:
    """Broker settings loaded from environment / `.env`."""

    s3_endpoint_url: str | None
    s3_bucket: str
    s3_region: str
    s3_access_key_id: str | None
    s3_secret_access_key: str | None
    s3_addressing_style: str
    s3_key_prefix: str
    presign_ttl_seconds: int

    sqlite_path: Path
    admin_token: str
    default_daily_miss_limit: int

    retention_days: int
    cleanup_interval_seconds: int
    cleanup_initial_delay_seconds: int
    cleanup_scan_untracked_s3: bool
    enable_cleanup_scheduler: bool

    max_concurrent_fetches: int
    delete_local_after_upload: bool
    log_level: str
    fetch_command_template: str = ""
    fetch_timeout_seconds: int = 120

    def object_key(self, isrc: str) -> str:
        prefix = self.s3_key_prefix.strip("/")
        return f"{prefix}/{isrc}.flac" if prefix else f"{isrc}.flac"

    def key_prefix(self) -> str:
        prefix = self.s3_key_prefix.strip("/")
        return f"{prefix}/" if prefix else ""

    @classmethod
    def from_env(cls, *, load_dotenv_file: bool = True) -> Settings:
        if load_dotenv_file:
            load_dotenv()

        endpoint = _env_str("S3_ENDPOINT_URL") or None
        bucket = _env_str("S3_BUCKET", "pixlaudio-flac")
        if not bucket:
            raise ValueError("S3_BUCKET must not be empty")

        addressing_style = _env_str("S3_ADDRESSING_STYLE", "path").lower()
        if addressing_style not in {"auto", "path", "virtual"}:
            raise ValueError(
                f"S3_ADDRESSING_STYLE must be one of auto|path|virtual, got {addressing_style!r}"
            )

        return cls(
            s3_endpoint_url=endpoint,
            s3_bucket=bucket,
            s3_region=_env_str("S3_REGION", "auto") or "auto",
            s3_access_key_id=_env_str("S3_ACCESS_KEY_ID") or None,
            s3_secret_access_key=_env_str("S3_SECRET_ACCESS_KEY") or None,
            s3_addressing_style=addressing_style,
            s3_key_prefix=_env_str("S3_KEY_PREFIX", "flac"),
            presign_ttl_seconds=_env_int("PRESIGN_TTL_SECONDS", 900, minimum=60),
            sqlite_path=Path(_env_str("SQLITE_PATH", "./data/broker.db")),
            admin_token=_env_str("ADMIN_TOKEN", ""),
            default_daily_miss_limit=_env_int("DEFAULT_DAILY_MISS_LIMIT", 25, minimum=0),
            retention_days=_env_int("RETENTION_DAYS", 60, minimum=1),
            cleanup_interval_seconds=_env_int("CLEANUP_INTERVAL_SECONDS", 21_600, minimum=60),
            cleanup_initial_delay_seconds=_env_int("CLEANUP_INITIAL_DELAY_SECONDS", 60, minimum=0),
            cleanup_scan_untracked_s3=_env_bool("CLEANUP_SCAN_UNTRACKED_S3", True),
            enable_cleanup_scheduler=_env_bool("ENABLE_CLEANUP_SCHEDULER", True),
            max_concurrent_fetches=_env_int("MAX_CONCURRENT_FETCHES", 4, minimum=1),
            delete_local_after_upload=_env_bool("DELETE_LOCAL_AFTER_UPLOAD", False),
            log_level=_env_str("LOG_LEVEL", "INFO").upper(),
            fetch_command_template=_env_str("FETCH_COMMAND_TEMPLATE", ""),
            fetch_timeout_seconds=_env_int("FETCH_TIMEOUT_SECONDS", 120, minimum=1),
        )
