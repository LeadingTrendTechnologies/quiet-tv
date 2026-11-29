"""Save a PNG of the TV screen. A screenshot does not change the TV."""

from __future__ import annotations

from pathlib import Path

from tvtool.adb import Adb, AdbError

PNG = b"\x89PNG\r\n\x1a\n"


def is_png(data: bytes) -> bool:
    return len(data) > 32 and data.startswith(PNG)


def capture(adb: Adb, dest: Path) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    try:
        raw = adb.exec_out("screencap", "-p")
    except AdbError:
        raw = b""
    if not is_png(raw):
        # Some builds mangle the stream. Fall back to a file on the TV, then delete it.
        remote = "/sdcard/quiet-screencap.png"
        adb.shell("screencap", "-p", remote)
        pulled = adb.runner(adb._base() + ["pull", remote, str(dest)], timeout=40, binary=False)
        adb.shell("rm", "-f", remote)
        if not dest.exists() or not is_png(dest.read_bytes()):
            raise AdbError(f"screenshot was not a PNG ({pulled!r})")
        return dest
    dest.write_bytes(raw)
    return dest
