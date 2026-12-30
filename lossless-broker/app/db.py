"""SQLite persistence for invite tokens, daily cache-miss quotas, and track play history."""

from __future__ import annotations

import hashlib
import secrets
import sqlite3
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path

TOKEN_PREFIX_TAG = "pxl_"
_SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS invite_tokens (
    id TEXT PRIMARY KEY,
    token_hash TEXT NOT NULL UNIQUE,
    token_prefix TEXT NOT NULL,
    label TEXT NOT NULL DEFAULT '',
    daily_miss_limit INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    revoked_at INTEGER,
    expires_at INTEGER
);

CREATE TABLE IF NOT EXISTS token_daily_misses (
    token_id TEXT NOT NULL,
    day_utc TEXT NOT NULL,
    miss_count INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (token_id, day_utc),
    FOREIGN KEY (token_id) REFERENCES invite_tokens(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS tracks (
    isrc TEXT PRIMARY KEY,
    s3_key TEXT NOT NULL,
    bit_depth INTEGER,
    sample_rate INTEGER,
    channels INTEGER,
    size_bytes INTEGER,
    created_at INTEGER NOT NULL,
    last_played_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tracks_last_played_at ON tracks(last_played_at);
"""


@dataclass(frozen=True)
class InviteToken:
    id: str
    token_prefix: str
    label: str
    daily_miss_limit: int
    created_at: int
    revoked_at: int | None
    expires_at: int | None

    @property
    def is_revoked(self) -> bool:
        return self.revoked_at is not None

    def is_expired(self, now: int) -> bool:
        return self.expires_at is not None and now >= self.expires_at


@dataclass(frozen=True)
class CreatedToken:
    token: InviteToken
    raw_token: str


@dataclass(frozen=True)
class TokenSummary:
    token: InviteToken
    misses_today: int


@dataclass(frozen=True)
class TrackRecord:
    isrc: str
    s3_key: str
    bit_depth: int | None
    sample_rate: int | None
    channels: int | None
    size_bytes: int | None
    created_at: int
    last_played_at: int


def hash_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def utc_day_str(epoch_seconds: int) -> str:
    return datetime.fromtimestamp(epoch_seconds, tz=timezone.utc).strftime("%Y-%m-%d")


def seconds_until_next_utc_midnight(epoch_seconds: int) -> int:
    now_dt = datetime.fromtimestamp(epoch_seconds, tz=timezone.utc)
    next_midnight = (now_dt + timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
    return max(1, int((next_midnight - now_dt).total_seconds()))


class BrokerDatabase:
    """Thread-safe SQLite store (WAL mode, serialized writes, atomic quota updates)."""

    def __init__(self, db_path: Path) -> None:
        self._db_path = db_path
        if str(db_path) != ":memory:":
            db_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(
            str(db_path),
            check_same_thread=False,
            isolation_level=None,  # explicit BEGIN / COMMIT transactions
        )
        self._conn.row_factory = sqlite3.Row
        with self._lock:
            self._conn.execute("PRAGMA journal_mode = WAL;")
            self._conn.execute("PRAGMA foreign_keys = ON;")
            self._conn.execute("PRAGMA busy_timeout = 5000;")
            self._conn.executescript(_SCHEMA_SQL)

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    # ------------------------------------------------------------------
    # Invite tokens
    # ------------------------------------------------------------------

    def create_token(
        self,
        *,
        label: str,
        daily_miss_limit: int,
        expires_at: int | None = None,
        now: int | None = None,
    ) -> CreatedToken:
        ts = int(time.time()) if now is None else now
        token_id = f"tok_{secrets.token_hex(8)}"
        raw_token = f"{TOKEN_PREFIX_TAG}{secrets.token_urlsafe(32)}"
        token_hash = hash_token(raw_token)
        token_prefix = raw_token[:12]

        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                self._conn.execute(
                    """
                    INSERT INTO invite_tokens
                        (id, token_hash, token_prefix, label, daily_miss_limit, created_at, revoked_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, NULL, ?)
                    """,
                    (token_id, token_hash, token_prefix, label, daily_miss_limit, ts, expires_at),
                )
                self._conn.execute("COMMIT")
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

        return CreatedToken(
            token=InviteToken(
                id=token_id,
                token_prefix=token_prefix,
                label=label,
                daily_miss_limit=daily_miss_limit,
                created_at=ts,
                revoked_at=None,
                expires_at=expires_at,
            ),
            raw_token=raw_token,
        )

    def get_token_by_raw(self, raw_token: str) -> InviteToken | None:
        digest = hash_token(raw_token)
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM invite_tokens WHERE token_hash = ?",
                (digest,),
            ).fetchone()
        return self._row_to_token(row) if row is not None else None

    def revoke_token(
        self,
        *,
        token_id: str | None = None,
        raw_token: str | None = None,
        now: int | None = None,
    ) -> InviteToken | None:
        if not token_id and not raw_token:
            return None
        ts = int(time.time()) if now is None else now

        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                if token_id:
                    row = self._conn.execute(
                        "SELECT * FROM invite_tokens WHERE id = ?",
                        (token_id,),
                    ).fetchone()
                else:
                    row = self._conn.execute(
                        "SELECT * FROM invite_tokens WHERE token_hash = ?",
                        (hash_token(raw_token or ""),),
                    ).fetchone()

                if row is None:
                    self._conn.execute("ROLLBACK")
                    return None

                revoked_at = row["revoked_at"] if row["revoked_at"] is not None else ts
                if row["revoked_at"] is None:
                    self._conn.execute(
                        "UPDATE invite_tokens SET revoked_at = ? WHERE id = ?",
                        (revoked_at, row["id"]),
                    )
                self._conn.execute("COMMIT")
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

            updated = self._conn.execute(
                "SELECT * FROM invite_tokens WHERE id = ?",
                (row["id"],),
            ).fetchone()
        return self._row_to_token(updated) if updated is not None else None

    def list_tokens(self, *, now: int | None = None) -> list[TokenSummary]:
        ts = int(time.time()) if now is None else now
        today = utc_day_str(ts)
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT t.*, COALESCE(m.miss_count, 0) AS misses_today
                FROM invite_tokens t
                LEFT JOIN token_daily_misses m
                  ON m.token_id = t.id AND m.day_utc = ?
                ORDER BY t.created_at DESC
                """,
                (today,),
            ).fetchall()
        return [
            TokenSummary(token=self._row_to_token(row), misses_today=int(row["misses_today"]))
            for row in rows
        ]

    def consume_daily_miss(
        self,
        token_id: str,
        daily_miss_limit: int,
        now: int | None = None,
    ) -> tuple[bool, int]:
        """Atomically increment today's UTC cache-miss count if under `daily_miss_limit`.

        Returns `(allowed, current_miss_count)`.
        """
        ts = int(time.time()) if now is None else now
        today = utc_day_str(ts)
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                row = self._conn.execute(
                    "SELECT miss_count FROM token_daily_misses WHERE token_id = ? AND day_utc = ?",
                    (token_id, today),
                ).fetchone()
                current = int(row["miss_count"]) if row is not None else 0
                if current >= daily_miss_limit:
                    self._conn.execute("ROLLBACK")
                    return False, current

                new_count = current + 1
                self._conn.execute(
                    """
                    INSERT INTO token_daily_misses (token_id, day_utc, miss_count)
                    VALUES (?, ?, 1)
                    ON CONFLICT(token_id, day_utc) DO UPDATE SET miss_count = miss_count + 1
                    """,
                    (token_id, today),
                )
                self._conn.execute("COMMIT")
                return True, new_count
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

    def prune_old_daily_misses(self, *, keep_days: int = 7, now: int | None = None) -> int:
        ts = int(time.time()) if now is None else now
        cutoff_day = utc_day_str(ts - keep_days * 86_400)
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                cur = self._conn.execute(
                    "DELETE FROM token_daily_misses WHERE day_utc < ?",
                    (cutoff_day,),
                )
                self._conn.execute("COMMIT")
                return cur.rowcount
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

    # ------------------------------------------------------------------
    # Track play metadata
    # ------------------------------------------------------------------

    def get_track(self, isrc: str) -> TrackRecord | None:
        with self._lock:
            row = self._conn.execute("SELECT * FROM tracks WHERE isrc = ?", (isrc,)).fetchone()
        return self._row_to_track(row) if row is not None else None

    def upsert_track_played(
        self,
        *,
        isrc: str,
        s3_key: str,
        bit_depth: int | None = None,
        sample_rate: int | None = None,
        channels: int | None = None,
        size_bytes: int | None = None,
        now: int | None = None,
    ) -> TrackRecord:
        """Insert or update a track row, advancing `last_played_at` and preserving known metadata."""
        ts = int(time.time()) if now is None else now
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                self._conn.execute(
                    """
                    INSERT INTO tracks
                        (isrc, s3_key, bit_depth, sample_rate, channels, size_bytes, created_at, last_played_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(isrc) DO UPDATE SET
                        s3_key = excluded.s3_key,
                        bit_depth = COALESCE(excluded.bit_depth, tracks.bit_depth),
                        sample_rate = COALESCE(excluded.sample_rate, tracks.sample_rate),
                        channels = COALESCE(excluded.channels, tracks.channels),
                        size_bytes = COALESCE(excluded.size_bytes, tracks.size_bytes),
                        last_played_at = CASE
                            WHEN excluded.last_played_at > tracks.last_played_at THEN excluded.last_played_at
                            ELSE tracks.last_played_at
                        END
                    """,
                    (isrc, s3_key, bit_depth, sample_rate, channels, size_bytes, ts, ts),
                )
                self._conn.execute("COMMIT")
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

            row = self._conn.execute("SELECT * FROM tracks WHERE isrc = ?", (isrc,)).fetchone()
        assert row is not None
        return self._row_to_track(row)

    def list_stale_tracks(self, *, older_than_epoch: int) -> list[TrackRecord]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM tracks WHERE last_played_at < ? ORDER BY last_played_at ASC",
                (older_than_epoch,),
            ).fetchall()
        return [self._row_to_track(row) for row in rows]

    def list_tracked_s3_keys(self) -> set[str]:
        with self._lock:
            rows = self._conn.execute("SELECT s3_key FROM tracks").fetchall()
        return {str(row["s3_key"]) for row in rows}

    def delete_track(self, isrc: str) -> None:
        with self._lock:
            self._conn.execute("BEGIN IMMEDIATE")
            try:
                self._conn.execute("DELETE FROM tracks WHERE isrc = ?", (isrc,))
                self._conn.execute("COMMIT")
            except BaseException:
                self._conn.execute("ROLLBACK")
                raise

    # ------------------------------------------------------------------
    # Row mappers
    # ------------------------------------------------------------------

    @staticmethod
    def _row_to_token(row: sqlite3.Row) -> InviteToken:
        return InviteToken(
            id=str(row["id"]),
            token_prefix=str(row["token_prefix"]),
            label=str(row["label"]),
            daily_miss_limit=int(row["daily_miss_limit"]),
            created_at=int(row["created_at"]),
            revoked_at=int(row["revoked_at"]) if row["revoked_at"] is not None else None,
            expires_at=int(row["expires_at"]) if row["expires_at"] is not None else None,
        )

    @staticmethod
    def _row_to_track(row: sqlite3.Row) -> TrackRecord:
        return TrackRecord(
            isrc=str(row["isrc"]),
            s3_key=str(row["s3_key"]),
            bit_depth=int(row["bit_depth"]) if row["bit_depth"] is not None else None,
            sample_rate=int(row["sample_rate"]) if row["sample_rate"] is not None else None,
            channels=int(row["channels"]) if row["channels"] is not None else None,
            size_bytes=int(row["size_bytes"]) if row["size_bytes"] is not None else None,
            created_at=int(row["created_at"]),
            last_played_at=int(row["last_played_at"]),
        )
