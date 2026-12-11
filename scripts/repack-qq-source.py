#!/usr/bin/env python3
"""Repack an extracted QQ source deterministically using only Python's stdlib.

Usage: python3 scripts/repack-qq-source.py EXTRACTED_DIRECTORY [OUTPUT.meisource]
The directory must contain exactly manifest.json, index.js, LICENSE and NOTICE.
"""
import argparse
import json
from pathlib import Path
import zipfile


MEMBERS = ("manifest.json", "index.js", "LICENSE", "NOTICE")
DEFAULT_OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/music-sources/qq-music.meisource"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", nargs="?", type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    actual = {entry.name for entry in args.source.iterdir()}
    if actual != set(MEMBERS):
        parser.error("source directory must contain exactly: " + ", ".join(MEMBERS))
    contents = {}
    for name in MEMBERS:
        path = args.source / name
        if path.is_symlink() or not path.is_file():
            parser.error("invalid package member: " + name)
        data = path.read_bytes()
        if len(data) > 262_144:
            parser.error("package member exceeds the host limit: " + name)
        data.decode("utf-8")
        contents[name] = data
    manifest = json.loads(contents["manifest.json"])
    if (manifest.get("id"), manifest.get("providerId"), manifest.get("entry")) != (
        "org.meilox.qqmusic", "qqmusic", "index.js"
    ):
        parser.error("source does not declare the QQ package identity")
    # Fixed timestamps, permissions, order and compression make builds reproducible.
    with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name in MEMBERS:
            info = zipfile.ZipInfo(name, date_time=(2020, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            archive.writestr(info, contents[name], compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    print(args.output)


if __name__ == "__main__":
    main()
