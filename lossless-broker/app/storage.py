"""boto3 S3 / Cloudflare R2 storage wrapper for ISRC-keyed FLAC objects."""

from __future__ import annotations

from collections.abc import Iterator
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Protocol

import boto3
from botocore.config import Config
from botocore.exceptions import BotoCoreError, ClientError

from .config import Settings
from .flac_meta import FLAC_HEADER_PROBE_BYTES, FlacMetadata


class StorageError(RuntimeError):
    """Raised when S3/R2 fails unexpectedly (credentials, outage, network)."""


@dataclass(frozen=True)
class ObjectInfo:
    key: str
    size_bytes: int | None
    last_modified_epoch: int | None
    metadata: dict[str, str]


@dataclass(frozen=True)
class StoredObjectSummary:
    key: str
    last_modified_epoch: int


class ObjectStorage(Protocol):
    """Minimal storage interface used by the broker (implemented by `S3Storage`)."""

    def head_object(self, key: str) -> ObjectInfo | None: ...

    def read_header_bytes(self, key: str, num_bytes: int = FLAC_HEADER_PROBE_BYTES) -> bytes: ...

    def presign_get_url(self, key: str, expires_in: int) -> str: ...

    def upload_flac(self, key: str, local_path: Path, meta: FlacMetadata) -> int: ...

    def delete_object(self, key: str) -> None: ...

    def iter_objects(self, prefix: str) -> Iterator[StoredObjectSummary]: ...


def _is_not_found(exc: ClientError) -> bool:
    code = str(exc.response.get("Error", {}).get("Code", ""))
    status = exc.response.get("ResponseMetadata", {}).get("HTTPStatusCode")
    return status == 404 or code in {"404", "NoSuchKey", "NotFound"}


def _to_epoch(dt: datetime | None) -> int | None:
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return int(dt.timestamp())


def _build_botocore_config(addressing_style: str) -> Config:
    """Build SigV4 config compatible with Cloudflare R2 and modern boto3 (>=1.36).

    botocore 1.36+ enabled `when_supported` CRC32 checksums by default, which causes
    Cloudflare R2 uploads/presigns to fail unless pinned to `when_required`.
    """
    common: dict[str, Any] = {
        "signature_version": "s3v4",
        "s3": {"addressing_style": addressing_style},
        "connect_timeout": 3,
        "read_timeout": 30,
        "retries": {"max_attempts": 2, "mode": "standard"},
    }
    try:
        return Config(
            **common,
            request_checksum_calculation="when_required",
            response_checksum_validation="when_required",
        )
    except TypeError:
        return Config(**common)


class S3Storage:
    """S3 / Cloudflare R2 client backed by `boto3`."""

    def __init__(self, settings: Settings, *, client: Any | None = None) -> None:
        self._bucket = settings.s3_bucket
        if client is not None:
            self._client = client
            return

        kwargs: dict[str, Any] = {
            "service_name": "s3",
            "region_name": settings.s3_region,
            "config": _build_botocore_config(settings.s3_addressing_style),
        }
        if settings.s3_endpoint_url:
            kwargs["endpoint_url"] = settings.s3_endpoint_url
        if settings.s3_access_key_id:
            kwargs["aws_access_key_id"] = settings.s3_access_key_id
        if settings.s3_secret_access_key:
            kwargs["aws_secret_access_key"] = settings.s3_secret_access_key
        self._client = boto3.client(**kwargs)

    def head_object(self, key: str) -> ObjectInfo | None:
        try:
            resp = self._client.head_object(Bucket=self._bucket, Key=key)
        except ClientError as exc:
            if _is_not_found(exc):
                return None
            raise StorageError(f"S3 head_object failed for {key}: {exc}") from exc
        except BotoCoreError as exc:
            raise StorageError(f"S3 head_object failed for {key}: {exc}") from exc

        raw_meta = resp.get("Metadata") or {}
        normalized_meta = {str(k).lower(): str(v) for k, v in raw_meta.items()}
        size_raw = resp.get("ContentLength")
        return ObjectInfo(
            key=key,
            size_bytes=int(size_raw) if size_raw is not None else None,
            last_modified_epoch=_to_epoch(resp.get("LastModified")),
            metadata=normalized_meta,
        )

    def read_header_bytes(self, key: str, num_bytes: int = FLAC_HEADER_PROBE_BYTES) -> bytes:
        end_byte = max(0, num_bytes - 1)
        try:
            resp = self._client.get_object(
                Bucket=self._bucket,
                Key=key,
                Range=f"bytes=0-{end_byte}",
            )
            body = resp["Body"]
            try:
                return body.read(num_bytes)
            finally:
                body.close()
        except (ClientError, BotoCoreError) as exc:
            raise StorageError(f"S3 range read failed for {key}: {exc}") from exc

    def presign_get_url(self, key: str, expires_in: int) -> str:
        try:
            return str(
                self._client.generate_presigned_url(
                    ClientMethod="get_object",
                    Params={"Bucket": self._bucket, "Key": key},
                    ExpiresIn=expires_in,
                )
            )
        except (ClientError, BotoCoreError) as exc:
            raise StorageError(f"S3 presign failed for {key}: {exc}") from exc

    def upload_flac(self, key: str, local_path: Path, meta: FlacMetadata) -> int:
        size_bytes = local_path.stat().st_size
        user_meta: dict[str, str] = {}
        if meta.bit_depth is not None:
            user_meta["bit-depth"] = str(meta.bit_depth)
        if meta.sample_rate is not None:
            user_meta["sample-rate"] = str(meta.sample_rate)
        if meta.channels is not None:
            user_meta["channels"] = str(meta.channels)

        extra_args: dict[str, Any] = {"ContentType": "audio/flac"}
        if user_meta:
            extra_args["Metadata"] = user_meta

        try:
            self._client.upload_file(
                Filename=str(local_path),
                Bucket=self._bucket,
                Key=key,
                ExtraArgs=extra_args,
            )
        except (ClientError, BotoCoreError, OSError) as exc:
            raise StorageError(f"S3 upload failed for {key}: {exc}") from exc
        return size_bytes

    def delete_object(self, key: str) -> None:
        try:
            self._client.delete_object(Bucket=self._bucket, Key=key)
        except ClientError as exc:
            if _is_not_found(exc):
                return
            raise StorageError(f"S3 delete_object failed for {key}: {exc}") from exc
        except BotoCoreError as exc:
            raise StorageError(f"S3 delete_object failed for {key}: {exc}") from exc

    def iter_objects(self, prefix: str) -> Iterator[StoredObjectSummary]:
        try:
            paginator = self._client.get_paginator("list_objects_v2")
            for page in paginator.paginate(Bucket=self._bucket, Prefix=prefix):
                for entry in page.get("Contents") or []:
                    key = entry.get("Key")
                    last_mod = _to_epoch(entry.get("LastModified"))
                    if key and last_mod is not None:
                        yield StoredObjectSummary(key=str(key), last_modified_epoch=last_mod)
        except (ClientError, BotoCoreError) as exc:
            raise StorageError(f"S3 list_objects_v2 failed for prefix {prefix!r}: {exc}") from exc
