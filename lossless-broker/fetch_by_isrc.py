#!/usr/bin/env python3
"""Local CLI wrapper invoked by the broker on ISRC cache misses.

Usage:
    python fetch_by_isrc.py <isrc> <out_dir>

Environment variables:
    LOCAL_AUDIO_CLI       Local CLI command/executable to invoke (default: "spotiflac").
                          If this string includes `{isrc}` or `{out_dir}`, it is used as
                          the full command template; otherwise `LOCAL_AUDIO_CLI_ARGS` is
                          appended.
    LOCAL_AUDIO_CLI_ARGS  Argument template appended when `LOCAL_AUDIO_CLI` does not
                          contain `{isrc}` / `{out_dir}`
                          (default: "--isrc {isrc} --out {out_dir}").
"""

from __future__ import annotations

import os
import re
import shlex
import shutil
import subprocess
import sys
from pathlib import Path

_SAFE_ISRC_PATTERN = re.compile(r"^[A-Za-z0-9]+$")
DEFAULT_LOCAL_AUDIO_CLI = "spotiflac"
DEFAULT_LOCAL_AUDIO_CLI_ARGS = "--isrc {isrc} --out {out_dir}"


def _load_dotenv_if_available() -> None:
    try:
        from dotenv import load_dotenv
    except ImportError:
        return
    env_file = Path(__file__).resolve().parent / ".env"
    if env_file.is_file():
        load_dotenv(env_file, override=False)


def _strip_outer_quotes(token: str) -> str:
    if len(token) >= 2 and token[0] == token[-1] and token[0] in {'"', "'"}:
        return token[1:-1]
    return token


def _split_cli_tokens(raw: str) -> list[str]:
    tokens = shlex.split(raw, posix=(os.name != "nt"))
    return [_strip_outer_quotes(tok) for tok in tokens]


def _substitute_placeholders(tokens: list[str], *, isrc: str, out_dir: Path) -> list[str]:
    out_str = str(out_dir)
    return [tok.replace("{isrc}", isrc).replace("{out_dir}", out_str) for tok in tokens]


def build_cli_argv(
    isrc: str,
    out_dir: Path,
    *,
    cli: str | None = None,
    cli_args: str | None = None,
) -> list[str]:
    """Build the argv list for the configured local audio CLI."""
    raw_cli = (
        os.getenv("LOCAL_AUDIO_CLI", DEFAULT_LOCAL_AUDIO_CLI)
        if cli is None
        else cli
    ).strip() or DEFAULT_LOCAL_AUDIO_CLI

    if "{isrc}" in raw_cli or "{out_dir}" in raw_cli:
        tokens = _split_cli_tokens(raw_cli)
        return _substitute_placeholders(tokens, isrc=isrc, out_dir=out_dir)

    if Path(raw_cli).is_file():
        cmd_prefix = [raw_cli]
    else:
        cmd_prefix = _split_cli_tokens(raw_cli)

    raw_args = (
        os.getenv("LOCAL_AUDIO_CLI_ARGS", DEFAULT_LOCAL_AUDIO_CLI_ARGS)
        if cli_args is None
        else cli_args
    ).strip() or DEFAULT_LOCAL_AUDIO_CLI_ARGS
    arg_tokens = _substitute_placeholders(
        _split_cli_tokens(raw_args),
        isrc=isrc,
        out_dir=out_dir,
    )
    return cmd_prefix + arg_tokens


def find_flac_in_dir(out_dir: Path, *, isrc: str) -> Path | None:
    """Return the best matching `.flac` file under `out_dir`, or `None`."""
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


def main(argv: list[str] | None = None) -> int:
    _load_dotenv_if_available()

    args = sys.argv[1:] if argv is None else argv
    if len(args) != 2:
        print("Usage: python fetch_by_isrc.py <isrc> <out_dir>", file=sys.stderr)
        return 2

    isrc, out_dir_raw = args[0].strip(), args[1].strip()
    if not _SAFE_ISRC_PATTERN.fullmatch(isrc):
        print(
            f"Error: invalid ISRC {isrc!r} (expected ASCII alphanumeric characters only).",
            file=sys.stderr,
        )
        return 2

    if not out_dir_raw:
        print("Error: <out_dir> must not be empty.", file=sys.stderr)
        return 2

    out_dir = Path(out_dir_raw).expanduser().resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    cmd = build_cli_argv(isrc, out_dir)
    if not cmd:
        print("Error: LOCAL_AUDIO_CLI resolved to an empty command.", file=sys.stderr)
        return 2

    exe = cmd[0]
    if not Path(exe).is_file() and shutil.which(exe) is None:
        print(
            f"Error: local audio CLI {exe!r} was not found on PATH. "
            "Install it or set LOCAL_AUDIO_CLI in lossless-broker/.env.",
            file=sys.stderr,
        )
        return 127

    completed = subprocess.run(cmd, cwd=out_dir, check=False)
    if completed.returncode != 0:
        return completed.returncode

    flac_path = find_flac_in_dir(out_dir, isrc=isrc)
    if flac_path is None:
        print(
            f"Error: {exe!r} exited 0 for ISRC {isrc} but produced no .flac file in {out_dir}.",
            file=sys.stderr,
        )
        return 1

    print(str(flac_path))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
