"""FastAPI presigned-URL broker for an ISRC-keyed S3/R2 FLAC bucket."""

from __future__ import annotations

import asyncio
import hmac
import logging
import threading
import time
from collections.abc import AsyncIterator, Callable
from contextlib import asynccontextmanager
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Literal

from fastapi import Depends, FastAPI, Header, HTTPException, Response, status
from fastapi.responses import JSONResponse
from pydantic import AliasChoices, BaseModel, ConfigDict, Field, model_validator

from .config import Settings
from .db import (
    BrokerDatabase,
    InviteToken,
    TrackRecord,
    seconds_until_next_utc_midnight,
)
from .fetcher import cleanup_fetched_path, fetch_flac_by_isrc
from .flac_meta import FlacMetadata, normalize_isrc, parse_flac_file, parse_flac_header
from .storage import ObjectInfo, ObjectStorage, S3Storage, StorageError

logger = logging.getLogger("lossless_broker")

FlacFetcher = Callable[[str], Path]
Clock = Callable[[], int]


def _iso_utc(epoch: int | None) -> str | None:
    if epoch is None:
        return None
    return datetime.fromtimestamp(epoch, tz=timezone.utc).isoformat().replace("+00:00", "Z")


def _parse_optional_int(raw: str | None, *, low: int, high: int) -> int | None:
    if raw is None:
        return None
    try:
        value = int(raw.strip())
    except (ValueError, AttributeError):
        return None
    return value if low <= value <= high else None


def _extract_bearer(authorization: str | None) -> str:
    if not authorization:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing Authorization header",
            headers={"WWW-Authenticate": "Bearer"},
        )
    parts = authorization.strip().split(None, 1)
    if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid Authorization header; expected 'Bearer <token>'",
            headers={"WWW-Authenticate": "Bearer"},
        )
    return parts[1].strip()


# ---------------------------------------------------------------------------
# Request / response models
# ---------------------------------------------------------------------------


class ResolveReadyResponse(BaseModel):
    isrc: str
    streamUrl: str
    mimeType: str = "audio/flac"
    bitDepth: int | None = None
    sampleRate: int | None = None
    channels: int | None = None
    expiresIn: int
    expiresAt: int


class ResolveQueuedResponse(BaseModel):
    status: Literal["queued"] = "queued"
    isrc: str
    alreadyQueued: bool = False


class AdminTokenRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    action: Literal["create", "revoke"] = "create"
    label: str = Field(default="", max_length=120)
    daily_miss_limit: int | None = Field(
        default=None,
        ge=0,
        validation_alias=AliasChoices("daily_miss_limit", "dailyMissLimit"),
    )
    expires_at: int | None = Field(
        default=None,
        gt=0,
        validation_alias=AliasChoices("expires_at", "expiresAt"),
    )
    token_id: str | None = Field(
        default=None,
        validation_alias=AliasChoices("token_id", "tokenId"),
    )
    token: str | None = Field(default=None)

    @model_validator(mode="after")
    def _validate_action_fields(self) -> AdminTokenRequest:
        if self.token_id is not None:
            self.token_id = self.token_id.strip() or None
        if self.token is not None:
            self.token = self.token.strip() or None
        if self.action == "revoke" and not (self.token_id or self.token):
            raise ValueError("revoke requires either 'tokenId'/'token_id' or 'token'")
        return self


class AdminTokenCreateResponse(BaseModel):
    action: Literal["created"] = "created"
    tokenId: str
    token: str
    tokenPrefix: str
    label: str
    dailyMissLimit: int
    revoked: bool = False
    createdAt: str
    expiresAt: str | None = None


class AdminTokenRevokeResponse(BaseModel):
    action: Literal["revoked"] = "revoked"
    tokenId: str
    tokenPrefix: str
    label: str
    revoked: bool = True
    revokedAt: str | None = None


class AdminTokenListItem(BaseModel):
    tokenId: str
    tokenPrefix: str
    label: str
    dailyMissLimit: int
    missesToday: int
    revoked: bool
    createdAt: str
    revokedAt: str | None = None
    expiresAt: str | None = None


class CleanupReportResponse(BaseModel):
    deletedTracked: int
    deletedUntracked: int
    failed: int
    prunedMissRows: int
    retentionDays: int
    cutoffEpoch: int


# ---------------------------------------------------------------------------
# Broker runtime (database, S3/R2 storage, in-flight fetch queue, cleanup loop)
# ---------------------------------------------------------------------------


@dataclass
class CleanupReport:
    deleted_tracked: int
    deleted_untracked: int
    failed: int
    pruned_miss_rows: int
    retention_days: int
    cutoff_epoch: int


class BrokerRuntime:
    """Owns SQLite, S3/R2 storage, in-flight fetch deduplication, and 60-day cleanup."""

    def __init__(
        self,
        settings: Settings,
        *,
        db: BrokerDatabase | None = None,
        storage: ObjectStorage | None = None,
        fetcher: FlacFetcher | None = None,
        clock: Clock | None = None,
    ) -> None:
        self.settings = settings
        self._db: BrokerDatabase | None = db
        self._owns_db = db is None
        self._storage: ObjectStorage | None = storage
        self.fetcher: FlacFetcher = fetcher or self._default_fetch_flac
        self.clock: Clock = clock or (lambda: int(time.time()))

        self._in_flight_lock = threading.Lock()
        self._in_flight: set[str] = set()
        self._fetch_tasks: set[asyncio.Task[None]] = set()
        self._fetch_semaphore: asyncio.Semaphore | None = None
        self._cleanup_task: asyncio.Task[None] | None = None

    def open(self) -> None:
        if self._db is None:
            self._db = BrokerDatabase(self.settings.sqlite_path)
            self._owns_db = True
        if self._storage is None:
            self._storage = S3Storage(self.settings)

    @property
    def db(self) -> BrokerDatabase:
        if self._db is None:
            self.open()
        assert self._db is not None
        return self._db

    @property
    def storage(self) -> ObjectStorage:
        if self._storage is None:
            self.open()
        assert self._storage is not None
        return self._storage

    def now(self) -> int:
        return int(self.clock())

    def start_background_services(self) -> None:
        self._fetch_semaphore = asyncio.Semaphore(self.settings.max_concurrent_fetches)
        if self.settings.enable_cleanup_scheduler and self._cleanup_task is None:
            self._cleanup_task = asyncio.create_task(
                self._cleanup_loop(),
                name="r2-unplayed-cleanup",
            )

    async def shutdown(self) -> None:
        if self._cleanup_task is not None:
            self._cleanup_task.cancel()
            try:
                await self._cleanup_task
            except asyncio.CancelledError:
                pass
            self._cleanup_task = None

        if self._fetch_tasks:
            pending = list(self._fetch_tasks)
            for task in pending:
                task.cancel()
            await asyncio.gather(*pending, return_exceptions=True)
            self._fetch_tasks.clear()

        if self._owns_db and self._db is not None:
            self._db.close()
            self._db = None

    # ------------------------------------------------------------------
    # Resolve flow
    # ------------------------------------------------------------------

    def _resolve_audio_metadata(
        self,
        *,
        s3_key: str,
        obj: ObjectInfo,
        existing: TrackRecord | None,
    ) -> FlacMetadata:
        bit_depth = existing.bit_depth if existing else None
        sample_rate = existing.sample_rate if existing else None
        channels = existing.channels if existing else None

        if bit_depth is None:
            bit_depth = _parse_optional_int(obj.metadata.get("bit-depth"), low=4, high=32)
        if sample_rate is None:
            sample_rate = _parse_optional_int(obj.metadata.get("sample-rate"), low=1, high=655_350)
        if channels is None:
            channels = _parse_optional_int(obj.metadata.get("channels"), low=1, high=8)

        # Backfill from the leading 64 bytes of the FLAC object if not cached in SQLite or S3 metadata.
        if bit_depth is None or sample_rate is None:
            try:
                head = self.storage.read_header_bytes(s3_key)
                parsed = parse_flac_header(head)
                if parsed is not None:
                    bit_depth = bit_depth or parsed.bit_depth
                    sample_rate = sample_rate or parsed.sample_rate
                    channels = channels or parsed.channels
            except StorageError as exc:
                logger.warning("Failed to probe FLAC header for %s: %s", s3_key, exc)

        return FlacMetadata(bit_depth=bit_depth, sample_rate=sample_rate, channels=channels)

    def _try_claim_in_flight(self, isrc: str) -> bool:
        with self._in_flight_lock:
            if isrc in self._in_flight:
                return False
            self._in_flight.add(isrc)
            return True

    def _release_in_flight(self, isrc: str) -> None:
        with self._in_flight_lock:
            self._in_flight.discard(isrc)

    def _spawn_fetch_task(self, isrc: str) -> None:
        task = asyncio.create_task(self._run_fetch_job(isrc), name=f"fetch-flac-{isrc}")
        self._fetch_tasks.add(task)
        task.add_done_callback(self._fetch_tasks.discard)

    async def wait_for_fetches(self) -> None:
        """Await all currently queued background fetch tasks (primarily for tests)."""
        while self._fetch_tasks:
            await asyncio.gather(*list(self._fetch_tasks), return_exceptions=True)

    async def _run_fetch_job(self, isrc: str) -> None:
        sem = self._fetch_semaphore
        try:
            if sem is not None:
                async with sem:
                    await asyncio.to_thread(self._fetch_and_upload_sync, isrc)
            else:
                await asyncio.to_thread(self._fetch_and_upload_sync, isrc)
        except asyncio.CancelledError:
            logger.info("Cancelled background FLAC fetch for %s during shutdown", isrc)
            raise
        except Exception:
            logger.exception("Unhandled error in background FLAC fetch for %s", isrc)
        finally:
            self._release_in_flight(isrc)

    def _default_fetch_flac(self, isrc: str) -> Path:
        return fetch_flac_by_isrc(
            isrc,
            command_template=self.settings.fetch_command_template,
            timeout_seconds=self.settings.fetch_timeout_seconds,
        )

    def _fetch_and_upload_sync(self, isrc: str) -> None:
        s3_key = self.settings.object_key(isrc)
        local_path: Path | None = None
        try:
            logger.info("Fetching FLAC for ISRC %s", isrc)
            local_path = Path(self.fetcher(isrc))
            if not local_path.is_file():
                logger.error("fetch_flac_by_isrc(%s) returned missing file: %s", isrc, local_path)
                return

            meta = parse_flac_file(local_path)
            if meta is None:
                logger.error("fetch_flac_by_isrc(%s) did not return a valid FLAC file: %s", isrc, local_path)
                return

            size_bytes = self.storage.upload_flac(s3_key, local_path, meta)
            self.db.upsert_track_played(
                isrc=isrc,
                s3_key=s3_key,
                bit_depth=meta.bit_depth,
                sample_rate=meta.sample_rate,
                channels=meta.channels,
                size_bytes=size_bytes,
                now=self.now(),
            )
            logger.info(
                "Uploaded %s (%d bytes, %s-bit/%s Hz)",
                s3_key,
                size_bytes,
                meta.bit_depth,
                meta.sample_rate,
            )
        except NotImplementedError as exc:
            logger.warning("Background fetch skipped: %s", exc)
        except Exception:
            logger.exception("Failed to fetch/upload FLAC for %s", isrc)
        finally:
            if (
                local_path is not None
                and self.settings.delete_local_after_upload
                and local_path.is_file()
            ):
                try:
                    cleanup_fetched_path(local_path)
                except OSError as exc:
                    logger.warning("Could not delete local temp file %s: %s", local_path, exc)

    async def resolve_isrc(self, isrc: str, token: InviteToken) -> tuple[int, BaseModel]:
        s3_key = self.settings.object_key(isrc)
        try:
            obj = await asyncio.to_thread(self.storage.head_object, s3_key)
        except StorageError as exc:
            logger.error("Storage lookup failed for %s: %s", s3_key, exc)
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail="Upstream storage unavailable",
            ) from exc

        if obj is not None:
            now_ts = self.now()
            existing = await asyncio.to_thread(self.db.get_track, isrc)
            meta = await asyncio.to_thread(
                self._resolve_audio_metadata,
                s3_key=s3_key,
                obj=obj,
                existing=existing,
            )
            record = await asyncio.to_thread(
                self.db.upsert_track_played,
                isrc=isrc,
                s3_key=s3_key,
                bit_depth=meta.bit_depth,
                sample_rate=meta.sample_rate,
                channels=meta.channels,
                size_bytes=obj.size_bytes,
                now=now_ts,
            )
            try:
                presigned_url = await asyncio.to_thread(
                    self.storage.presign_get_url,
                    s3_key,
                    self.settings.presign_ttl_seconds,
                )
            except StorageError as exc:
                logger.error("Presign failed for %s: %s", s3_key, exc)
                raise HTTPException(
                    status_code=status.HTTP_502_BAD_GATEWAY,
                    detail="Could not generate presigned download URL",
                ) from exc

            ttl = self.settings.presign_ttl_seconds
            return status.HTTP_200_OK, ResolveReadyResponse(
                isrc=isrc,
                streamUrl=presigned_url,
                mimeType="audio/flac",
                bitDepth=record.bit_depth,
                sampleRate=record.sample_rate,
                channels=record.channels,
                expiresIn=ttl,
                expiresAt=now_ts + ttl,
            )

        # Cache miss: deduplicate concurrent/repeated requests before charging daily miss quota.
        if not self._try_claim_in_flight(isrc):
            return status.HTTP_202_ACCEPTED, ResolveQueuedResponse(
                isrc=isrc,
                alreadyQueued=True,
            )

        spawned = False
        try:
            now_ts = self.now()
            allowed, misses_today = await asyncio.to_thread(
                self.db.consume_daily_miss,
                token.id,
                token.daily_miss_limit,
                now_ts,
            )
            if not allowed:
                retry_after = seconds_until_next_utc_midnight(now_ts)
                raise HTTPException(
                    status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                    detail=(
                        f"Daily cache-miss limit reached "
                        f"({misses_today}/{token.daily_miss_limit})"
                    ),
                    headers={"Retry-After": str(retry_after)},
                )

            self._spawn_fetch_task(isrc)
            spawned = True
            return status.HTTP_202_ACCEPTED, ResolveQueuedResponse(
                isrc=isrc,
                alreadyQueued=False,
            )
        finally:
            if not spawned:
                self._release_in_flight(isrc)

    # ------------------------------------------------------------------
    # 60-day unplayed cleanup
    # ------------------------------------------------------------------

    def run_cleanup_once(self) -> CleanupReport:
        now_ts = self.now()
        cutoff = now_ts - self.settings.retention_days * 86_400
        deleted_tracked = 0
        deleted_untracked = 0
        failed = 0

        # 1. Delete tracks recorded in SQLite whose last_played_at is older than retention_days.
        for track in self.db.list_stale_tracks(older_than_epoch=cutoff):
            try:
                self.storage.delete_object(track.s3_key)
            except StorageError as exc:
                failed += 1
                logger.warning("Cleanup failed deleting tracked object %s: %s", track.s3_key, exc)
                continue
            self.db.delete_track(track.isrc)
            deleted_tracked += 1

        # 2. Optionally sweep untracked R2 objects under `flac/` whose LastModified is older than retention_days.
        if self.settings.cleanup_scan_untracked_s3:
            tracked_keys = self.db.list_tracked_s3_keys()
            prefix = self.settings.key_prefix()
            try:
                for obj in self.storage.iter_objects(prefix):
                    if not obj.key.endswith(".flac"):
                        continue
                    if obj.key in tracked_keys:
                        continue
                    if obj.last_modified_epoch >= cutoff:
                        continue
                    try:
                        self.storage.delete_object(obj.key)
                        deleted_untracked += 1
                    except StorageError as exc:
                        failed += 1
                        logger.warning("Cleanup failed deleting untracked object %s: %s", obj.key, exc)
            except StorageError as exc:
                failed += 1
                logger.warning("Cleanup could not list bucket prefix %r: %s", prefix, exc)

        pruned_miss_rows = self.db.prune_old_daily_misses(now=now_ts)
        report = CleanupReport(
            deleted_tracked=deleted_tracked,
            deleted_untracked=deleted_untracked,
            failed=failed,
            pruned_miss_rows=pruned_miss_rows,
            retention_days=self.settings.retention_days,
            cutoff_epoch=cutoff,
        )
        logger.info(
            "Cleanup sweep complete: deleted_tracked=%d deleted_untracked=%d failed=%d pruned_miss_rows=%d",
            report.deleted_tracked,
            report.deleted_untracked,
            report.failed,
            report.pruned_miss_rows,
        )
        return report

    async def _cleanup_loop(self) -> None:
        if self.settings.cleanup_initial_delay_seconds > 0:
            await asyncio.sleep(self.settings.cleanup_initial_delay_seconds)
        while True:
            try:
                await asyncio.to_thread(self.run_cleanup_once)
            except asyncio.CancelledError:
                raise
            except Exception:
                logger.exception("Unhandled error during scheduled 60-day cleanup")
            await asyncio.sleep(self.settings.cleanup_interval_seconds)


# ---------------------------------------------------------------------------
# FastAPI application factory
# ---------------------------------------------------------------------------


def create_app(
    *,
    settings: Settings | None = None,
    db: BrokerDatabase | None = None,
    storage: ObjectStorage | None = None,
    fetcher: FlacFetcher | None = None,
    clock: Clock | None = None,
) -> FastAPI:
    cfg = settings or Settings.from_env()
    logging.basicConfig(
        level=getattr(logging, cfg.log_level, logging.INFO),
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    runtime = BrokerRuntime(cfg, db=db, storage=storage, fetcher=fetcher, clock=clock)

    @asynccontextmanager
    async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
        runtime.open()
        runtime.start_background_services()
        try:
            yield
        finally:
            await runtime.shutdown()

    application = FastAPI(
        title="PixlAudio Lossless FLAC Broker",
        version="1.0.0",
        lifespan=lifespan,
    )
    application.state.broker = runtime

    async def require_invite_token(
        authorization: str | None = Header(default=None),
    ) -> InviteToken:
        raw = _extract_bearer(authorization)
        token = await asyncio.to_thread(runtime.db.get_token_by_raw, raw)
        if token is None:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid invite token",
                headers={"WWW-Authenticate": "Bearer"},
            )
        if token.is_revoked:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Invite token has been revoked",
            )
        if token.is_expired(runtime.now()):
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Invite token has expired",
            )
        return token

    async def require_admin_token(
        authorization: str | None = Header(default=None),
    ) -> None:
        if not cfg.admin_token:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Admin API is disabled: ADMIN_TOKEN is not configured",
            )
        raw = _extract_bearer(authorization)
        if not hmac.compare_digest(raw, cfg.admin_token):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid admin token",
                headers={"WWW-Authenticate": "Bearer"},
            )

    @application.get("/healthz")
    async def healthz() -> dict[str, str]:
        return {"status": "ok"}

    @application.get(
        "/v1/resolve/{isrc}",
        responses={
            200: {"model": ResolveReadyResponse},
            202: {"model": ResolveQueuedResponse},
        },
    )
    async def resolve_track(
        isrc: str,
        token: InviteToken = Depends(require_invite_token),
    ) -> Response:
        normalized = normalize_isrc(isrc)
        if normalized is None:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid ISRC format; expected 12-character ISO 3901 code (e.g. USUG11904206)",
            )
        code, payload = await runtime.resolve_isrc(normalized, token)
        return JSONResponse(status_code=code, content=payload.model_dump())

    @application.post(
        "/v1/admin/tokens",
        dependencies=[Depends(require_admin_token)],
        responses={
            200: {"model": AdminTokenRevokeResponse},
            201: {"model": AdminTokenCreateResponse},
        },
    )
    async def manage_tokens(body: AdminTokenRequest) -> Response:
        if body.action == "create":
            limit = (
                body.daily_miss_limit
                if body.daily_miss_limit is not None
                else cfg.default_daily_miss_limit
            )
            created = await asyncio.to_thread(
                runtime.db.create_token,
                label=body.label.strip(),
                daily_miss_limit=limit,
                expires_at=body.expires_at,
                now=runtime.now(),
            )
            resp = AdminTokenCreateResponse(
                tokenId=created.token.id,
                token=created.raw_token,
                tokenPrefix=created.token.token_prefix,
                label=created.token.label,
                dailyMissLimit=created.token.daily_miss_limit,
                revoked=False,
                createdAt=_iso_utc(created.token.created_at) or "",
                expiresAt=_iso_utc(created.token.expires_at),
            )
            return JSONResponse(status_code=status.HTTP_201_CREATED, content=resp.model_dump())

        revoked = await asyncio.to_thread(
            runtime.db.revoke_token,
            token_id=body.token_id,
            raw_token=body.token,
            now=runtime.now(),
        )
        if revoked is None:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Invite token not found",
            )
        resp_revoke = AdminTokenRevokeResponse(
            tokenId=revoked.id,
            tokenPrefix=revoked.token_prefix,
            label=revoked.label,
            revoked=True,
            revokedAt=_iso_utc(revoked.revoked_at),
        )
        return JSONResponse(status_code=status.HTTP_200_OK, content=resp_revoke.model_dump())

    @application.get(
        "/v1/admin/tokens",
        response_model=list[AdminTokenListItem],
        dependencies=[Depends(require_admin_token)],
    )
    async def list_tokens() -> list[AdminTokenListItem]:
        summaries = await asyncio.to_thread(runtime.db.list_tokens, now=runtime.now())
        return [
            AdminTokenListItem(
                tokenId=item.token.id,
                tokenPrefix=item.token.token_prefix,
                label=item.token.label,
                dailyMissLimit=item.token.daily_miss_limit,
                missesToday=item.misses_today,
                revoked=item.token.is_revoked,
                createdAt=_iso_utc(item.token.created_at) or "",
                revokedAt=_iso_utc(item.token.revoked_at),
                expiresAt=_iso_utc(item.token.expires_at),
            )
            for item in summaries
        ]

    @application.post(
        "/v1/admin/cleanup",
        response_model=CleanupReportResponse,
        dependencies=[Depends(require_admin_token)],
    )
    async def trigger_cleanup() -> CleanupReportResponse:
        report = await asyncio.to_thread(runtime.run_cleanup_once)
        return CleanupReportResponse(
            deletedTracked=report.deleted_tracked,
            deletedUntracked=report.deleted_untracked,
            failed=report.failed,
            prunedMissRows=report.pruned_miss_rows,
            retentionDays=report.retention_days,
            cutoffEpoch=report.cutoff_epoch,
        )

    return application


app = create_app()
