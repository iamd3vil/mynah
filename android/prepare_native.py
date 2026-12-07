#!/usr/bin/env python3
"""Fetch the exact native source used by the desktop's Cargo.lock."""

import hashlib
import io
from pathlib import Path
import tarfile
import urllib.request

ROOT = Path(__file__).resolve().parent
PACKAGE = "transcribe-cpp-sys-0.6.0"
SHA256 = "7f20aca77f01e07a7080ee850286b03518e65514b7478348287d2c7a7c69473e"
SOURCE = ROOT / ".native" / PACKAGE


def main():
    marker = SOURCE / ".verified-source"
    if not marker.exists() or marker.read_text().strip() != SHA256:
        url = f"https://static.crates.io/crates/transcribe-cpp-sys/{PACKAGE}.crate"
        print(f"Fetching {PACKAGE}")
        with urllib.request.urlopen(url, timeout=120) as response:
            archive = response.read()
        if hashlib.sha256(archive).hexdigest() != SHA256:
            raise RuntimeError("Native source checksum mismatch")
        SOURCE.parent.mkdir(parents=True, exist_ok=True)
        with tarfile.open(fileobj=io.BytesIO(archive), mode="r:gz") as tar:
            for member in tar.getmembers():
                if not member.name.startswith(PACKAGE + "/"):
                    raise RuntimeError("Unexpected archive root")
                if not (member.isfile() or member.isdir()):
                    raise RuntimeError("Unexpected archive entry")
            tar.extractall(SOURCE.parent, filter="data")
        marker.write_text(SHA256 + "\n")
    notices = ROOT / "app/build/generated/nativeNotices"
    notices.mkdir(parents=True, exist_ok=True)
    for name in ("LICENSE", "THIRD-PARTY-LICENSES.md"):
        (notices / name).write_bytes((SOURCE / name).read_bytes())


if __name__ == "__main__":
    main()
