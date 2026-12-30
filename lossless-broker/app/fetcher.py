"""Configurable shell-command FLAC fetcher invoked on cache misses.

Configure `FETCH_COMMAND_TEMPLATE` (and optionally `FETCH_TIMEOUT_SECONDS`) in `.env`
to run a local CLI that downloads or exports a `.flac` file for an ISRC into `{out_dir}`.
"""

from __future__ import annotations

import os
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

_SAFE_ISRC_PATTERN = re.compile(r"^[A-Za-z0-9]+$")
_OUT_DIR_PLACEHOLDER_PATTERN = re.compile(r"(['\"]?)\{out_dir\}(['\"]?)")
_UNQUOTED_TOKEN_PATTERN = re.compile(r"(?<!\S)([^\s\"'{}]+)(?!\S)")
_LOCAL_SCRIPT_SUFFIXES = {".py", ".sh", ".bat", ".cmd", ".ps1"}
_BROKER_ROOT = Path(__file__).resolve().parent.parent
_TEMP_DIR_PREFIX = "lossless-fetch-"
DEFAULT_FETCH_TIMEOUT_SECONDS = 120


class FetcherError(RuntimeError):
    """Raised when the configured fetch command cannot be executed or fails."""


class FetcherNotConfiguredError(NotImplementedError, FetcherError):
    """Raised when `FETCH_COMMAND_TEMPLATE` is unset or empty."""


def _validate_safe_isrc(isrc: str) -> str:
    if not isinstance(isrc, str) or not _SAFE_ISRC_PATTERN.fullmatch(isrc):
        raise ValueError(
            f"Unsafe or invalid ISRC {isrc!r}: must contain only ASCII alphanumeric characters"
        )
    return isrc


def _resolve_timeout_seconds(timeout_seconds: int | None) -> int:
    if timeout_seconds is not None:
        if timeout_seconds < 1:
            raise ValueError(f"timeout_seconds must be >= 1, got {timeout_seconds}")
        return timeout_seconds

    raw = os.getenv("FETCH_TIMEOUT_SECONDS")
    if raw is None or not raw.strip():
        return DEFAULT_FETCH_TIMEOUT_SECONDS
    try:
        parsed = int(raw.strip())
    except ValueError as exc:
        raise ValueError(
            f"Environment variable FETCH_TIMEOUT_SECONDS must be an integer, got {raw!r}"
        ) from exc
    if parsed < 1:
        raise ValueError(f"Environment variable FETCH_TIMEOUT_SECONDS must be >= 1, got {parsed}")
    return parsed


def _quote_shell_path(path: Path) -> str:
    raw = str(path)
    if os.name == "nt":
        return f'"{raw}"'
    return shlex.quote(raw)


def _resolve_local_script_paths(template: str) -> str:
    """Resolve relative script paths (e.g. `fetch_by_isrc.py`) so commands work with `cwd=out_dir`."""
    search_roots = (Path.cwd(), _BROKER_ROOT)

    def _replace_token(match: re.Match[str]) -> str:
        token = match.group(1)
        if token.startswith("-"):
            return token
        candidate_rel = Path(token)
        if candidate_rel.is_absolute():
            return token
        if candidate_rel.suffix.lower() not in _LOCAL_SCRIPT_SUFFIXES and "/" not in token and "\\" not in token:
            return token
        for root in search_roots:
            resolved = root / candidate_rel
            if resolved.is_file():
                return _quote_shell_path(resolved.resolve())
        return token

    return _UNQUOTED_TOKEN_PATTERN.sub(_replace_token, template)


def _format_fetch_command(template: str, *, isrc: str, out_dir: Path) -> str:
    def _replace_out_dir(match: re.Match[str]) -> str:
        opening_quote = match.group(1)
        closing_quote = match.group(2)
        if opening_quote:
            return f"{opening_quote}{out_dir}{closing_quote}"
        return f"{_quote_shell_path(out_dir)}{closing_quote}"

    command = _resolve_local_script_paths(template)
    command = command.replace("{isrc}", isrc)
    command = _OUT_DIR_PLACEHOLDER_PATTERN.sub(_replace_out_dir, command)
    return command


def _find_flac_in_dir(out_dir: Path, *, isrc: str) -> Path | None:
    candidates = [
        path
        for path in out_dir.rglob("*")
        if path.is_file() and path.suffix.lower() == ".flac"
    ]
    if not candidates:
        return None

    isrc_lower = isrc.lower()
    candidates.sort(
        key=lambda p: (
            0 if isrc_lower in p.stem.lower() else 1,
            -p.stat().st_size,
            len(p.parts),
            str(p),
        )
    )
    return candidates[0]


def cleanup_fetched_path(local_path: Path) -> None:
    """Delete a fetched `.flac` file and, if it lives in our staging temp dir, that temp dir."""
    if local_path.is_file():
        local_path.unlink()

    temp_root = Path(tempfile.gettempdir()).resolve()
    try:
        resolved = local_path.resolve()
    except OSError:
        return

    for parent in resolved.parents:
        if parent.parent == temp_root and parent.name.startswith(_TEMP_DIR_PREFIX):
            shutil.rmtree(parent, ignore_errors=True)
            break


def fetch_flac_by_isrc(
    isrc: str,
    *,
    command_template: str | None = None,
    timeout_seconds: int | None = None,
) -> Path:
    """Run the configured shell command to fetch a `.flac` file for `isrc` into a temp directory.

    Reads `FETCH_COMMAND_TEMPLATE` (e.g. `my-cli --isrc {isrc} --out {out_dir}`) and
    `FETCH_TIMEOUT_SECONDS` (default `120`) from the environment unless overridden via
    keyword arguments. Validates that `isrc` contains only ASCII alphanumeric characters
    before formatting the command.
    """
    safe_isrc = _validate_safe_isrc(isrc)

    template = (
        os.getenv("FETCH_COMMAND_TEMPLATE", "")
        if command_template is None
        else command_template
    ).strip()
    if not template:
        raise FetcherNotConfiguredError(
            "FETCH_COMMAND_TEMPLATE is not configured. Set FETCH_COMMAND_TEMPLATE in .env "
            "(for example: 'my-cli --isrc {isrc} --out {out_dir}') to enable automatic fetching."
        )

    timeout = _resolve_timeout_seconds(timeout_seconds)
    out_dir = Path(tempfile.mkdtemp(prefix=f"{_TEMP_DIR_PREFIX}{safe_isrc}-"))
    command = _format_fetch_command(template, isrc=safe_isrc, out_dir=out_dir)
    python_bin_dir = str(Path(sys.executable).resolve().parent)
    existing_path = os.environ.get("PATH", "")
    path_entries = existing_path.split(os.pathsep) if existing_path else []
    if python_bin_dir not in path_entries:
        merged_path = os.pathsep.join([python_bin_dir, *path_entries])
    else:
        merged_path = existing_path

    env = {
        **os.environ,
        "PATH": merged_path,
        "FETCH_ISRC": safe_isrc,
        "FETCH_OUT_DIR": str(out_dir),
    }

    try:
        completed = subprocess.run(
            command,
            shell=True,
            cwd=out_dir,
            env=env,
            timeout=timeout,
            capture_output=True,
            text=True,
            check=False,
        )
    except subprocess.TimeoutExpired as exc:
        shutil.rmtree(out_dir, ignore_errors=True)
        raise TimeoutError(
            f"Fetch command for ISRC {safe_isrc} timed out after {timeout}s"
        ) from exc
    except Exception:
        shutil.rmtree(out_dir, ignore_errors=True)
        raise

    if completed.returncode != 0:
        shutil.rmtree(out_dir, ignore_errors=True)
        details = (completed.stderr or completed.stdout or "").strip()
        if len(details) > 400:
            details = details[:400] + "..."
        detail_suffix = f": {details}" if details else ""
        raise FetcherError(
            f"Fetch command for ISRC {safe_isrc} exited with status {completed.returncode}{detail_suffix}"
        )

    flac_path = _find_flac_in_dir(out_dir, isrc=safe_isrc)
    if flac_path is None:
        shutil.rmtree(out_dir, ignore_errors=True)
        raise FileNotFoundError(
            f"Fetch command for ISRC {safe_isrc} exited with status 0 but produced no .flac file"
        )

    return flac_path
