"""ISRC validation and pure-Python FLAC STREAMINFO header parsing.

Bit layout matches RFC 9639 and the Android client's `AudioFileFacts.parseFlacStreamInfo`:
  - bytes 0..3:  `fLaC` magic
  - byte 4:      bit 7 = last-block flag, bits 6..0 = block type (`0` = STREAMINFO)
  - bytes 5..7:  24-bit big-endian payload length (34 bytes for STREAMINFO)
  - bytes 8..41: 34-byte STREAMINFO payload, where payload bytes 10..13 pack:
                   20 bits sample_rate | 3 bits (channels - 1) | 5 bits (bit_depth - 1)
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from pathlib import Path

ISRC_PATTERN = re.compile(r"^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$")
FLAC_HEADER_PROBE_BYTES = 64
_STREAMINFO_LENGTH = 34


@dataclass(frozen=True)
class FlacMetadata:
    bit_depth: int | None
    sample_rate: int | None
    channels: int | None


def normalize_isrc(raw: str | None) -> str | None:
    """Normalize an ISRC to 12 uppercase alphanumerics (e.g. `US-UG1-19-04206` -> `USUG11904206`).

    Returns `None` if the input does not match ISO 3901 (`CCXXXYYNNNNN`), which also
    guarantees safe S3 object keys with no path traversal characters.
    """
    if not raw:
        return None
    cleaned = "".join(ch for ch in raw.upper() if ch.isascii() and ch.isalnum())
    return cleaned if ISRC_PATTERN.match(cleaned) else None


def parse_flac_header(data: bytes) -> FlacMetadata | None:
    """Parse sample rate, channels, and bit depth from the leading bytes of a FLAC file.

    Returns `None` if `data` does not start with a valid `fLaC` STREAMINFO header.
    """
    if len(data) < 22 or data[:4] != b"fLaC":
        return None

    block_type = data[4] & 0x7F
    if block_type != 0:
        return None

    block_length = (data[5] << 16) | (data[6] << 8) | data[7]
    if block_length != _STREAMINFO_LENGTH:
        return None

    # STREAMINFO starts at byte 8; sample_rate/channels/bit_depth sit in payload offsets 10..13.
    p10 = data[18]
    p11 = data[19]
    p12 = data[20]
    p13 = data[21]

    sample_rate = (p10 << 12) | (p11 << 4) | (p12 >> 4)
    channels = ((p12 >> 1) & 0x07) + 1
    bit_depth = (((p12 & 0x01) << 4) | (p13 >> 4)) + 1

    return FlacMetadata(
        bit_depth=bit_depth if 4 <= bit_depth <= 32 else None,
        sample_rate=sample_rate if 1 <= sample_rate <= 655_350 else None,
        channels=channels if 1 <= channels <= 8 else None,
    )


def parse_flac_file(path: Path) -> FlacMetadata | None:
    """Read the leading header bytes of `path` and parse its FLAC STREAMINFO block."""
    with path.open("rb") as fh:
        head = fh.read(FLAC_HEADER_PROBE_BYTES)
    return parse_flac_header(head)
