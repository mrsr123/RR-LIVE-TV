#!/usr/bin/env python3
"""Compress and AES-256-CBC encrypt mobile.html and tv.html into app/src/main/assets/*.dat.

Plain HTML sources are kept in scripts/html_src/ (outside the Android module) so
zero readable HTML/JS is packaged inside the APK.
"""
import gzip
import os
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets"
SRC_DIR = ROOT / "scripts" / "html_src"

MAGIC = b"RRV1"

MASK = bytes(
    b & 0xFF
    for b in [
        93, -105, -18, -56, 115, -81, 26, -104,
        -20, -12, -48, 23, 1, -80, -106, -123,
        11, -27, -14, 88, -26, -124, 19, 26,
        -14, -16, 85, 18, -85, -21, 30, 57,
    ]
)
ENC = bytes(
    b & 0xFF
    for b in [
        -116, 124, -86, 25, 99, 35, 64, 114,
        -67, 30, -59, -84, 81, 69, -5, 109,
        -77, -101, 62, -82, 126, -115, 92, -66,
        117, -98, 30, 56, -66, -1, -58, 45,
    ]
)
KEY_HEX = bytes(a ^ b for a, b in zip(MASK, ENC)).hex()

TARGETS = [
    ("mobile.html", "rm.dat"),
    ("tv.html", "rt.dat"),
]


def encrypt_bytes(plain: bytes) -> bytes:
    compressed = gzip.compress(plain, compresslevel=9, mtime=0)
    iv = os.urandom(16)
    proc = subprocess.run(
        [
            "openssl", "enc", "-aes-256-cbc",
            "-K", KEY_HEX,
            "-iv", iv.hex(),
            "-nosalt",
        ],
        input=compressed,
        capture_output=True,
        check=True,
    )
    return MAGIC + iv + proc.stdout


def decrypt_verify(blob: bytes) -> bytes:
    assert blob[:4] == MAGIC, "Bad magic header"
    iv = blob[4:20]
    ciphertext = blob[20:]
    proc = subprocess.run(
        [
            "openssl", "enc", "-d", "-aes-256-cbc",
            "-K", KEY_HEX,
            "-iv", iv.hex(),
            "-nosalt",
        ],
        input=ciphertext,
        capture_output=True,
        check=True,
    )
    return gzip.decompress(proc.stdout)


def main() -> None:
    SRC_DIR.mkdir(parents=True, exist_ok=True)
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)

    for html_name, out_name in TARGETS:
        asset_html = ASSETS_DIR / html_name
        src_html = SRC_DIR / html_name
        if asset_html.exists():
            shutil.copy2(asset_html, src_html)
        if not src_html.exists():
            raise FileNotFoundError(f"Missing source file: {src_html}")

        raw = src_html.read_bytes()
        packed = encrypt_bytes(raw)
        roundtrip = decrypt_verify(packed)
        assert roundtrip == raw, f"Round-trip mismatch for {html_name}"

        out_path = ASSETS_DIR / out_name
        out_path.write_bytes(packed)
        print(f"Packed {html_name} ({len(raw):,} B) -> {out_name} ({len(packed):,} B)")

        if asset_html.exists():
            asset_html.unlink()
            print(f"Removed plain asset {asset_html}")


if __name__ == "__main__":
    main()
