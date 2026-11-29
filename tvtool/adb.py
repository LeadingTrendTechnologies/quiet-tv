"""ADB wrapper. Arguments are passed as a list, never through a local shell."""

from __future__ import annotations

import os
import re
import shutil
import subprocess
from pathlib import Path

PACKAGE_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
SERIAL_RE = re.compile(r"^[A-Za-z0-9._:-]+$")
COMPONENT_RE = re.compile(r"^[A-Za-z][\w]*(\.[\w]+)+/[\w.$]+$")


class AdbError(RuntimeError):
    pass


class ProtectionError(AdbError):
    pass


def validate_package(name: str) -> str:
    if not PACKAGE_RE.match(name):
        raise AdbError(f"Refusing a package name that is not a plain package id: {name!r}")
    return name


def validate_serial(serial: str) -> str:
    if not SERIAL_RE.match(serial):
        raise AdbError(f"Refusing a device serial with unexpected characters: {serial!r}")
    return serial


def validate_component(component: str) -> str:
    if not COMPONENT_RE.match(component):
        raise AdbError(f"Refusing a home component that does not look like one: {component!r}")
    return component


def find_adb() -> str:
    found = shutil.which("adb")
    if found:
        return found
    for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(key)
        if not root:
            continue
        candidate = Path(root) / "platform-tools" / "adb"
        if candidate.exists():
            return str(candidate)
    raise SystemExit(
        "adb is not installed.\n"
        "  Debian/Ubuntu: sudo apt install adb\n"
        "  macOS:         brew install android-platform-tools\n"
        "  Windows:       install Google's platform-tools and put adb on PATH"
    )


class Adb:
    def __init__(self, serial: str | None = None, runner=None, adb_bin: str | None = None):
        self.serial = validate_serial(serial) if serial else None
        self.adb_bin = adb_bin or find_adb()
        self.runner = runner or self._subprocess

    def _base(self) -> list[str]:
        cmd = [self.adb_bin]
        if self.serial:
            cmd += ["-s", self.serial]
        return cmd

    def shell(self, *parts: str, timeout: int = 60) -> str:
        if any(not isinstance(part, str) for part in parts):
            raise AdbError("shell arguments must be strings")
        if any("\n" in part or "\x00" in part for part in parts):
            raise AdbError("refusing a shell argument with a newline")
        return self.runner(self._base() + ["shell", *parts], timeout=timeout, binary=False)

    def exec_out(self, *parts: str, timeout: int = 40) -> bytes:
        return self.runner(self._base() + ["exec-out", *parts], timeout=timeout, binary=True)

    def install(self, apk: Path, timeout: int = 180) -> str:
        return self.runner(self._base() + ["install", "-r", str(apk)], timeout=timeout, binary=False)

    def push(self, src: Path, dest: str, timeout: int = 180) -> str:
        return self.runner(self._base() + ["push", str(src), dest], timeout=timeout, binary=False)

    def _subprocess(self, cmd: list[str], timeout: int, binary: bool):
        try:
            completed = subprocess.run(
                cmd,
                check=False,
                timeout=timeout,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
            )
        except subprocess.TimeoutExpired as exc:
            raise AdbError(f"timed out: {' '.join(cmd[:4])}") from exc
        if binary:
            if completed.returncode != 0:
                err = completed.stderr.decode("utf-8", "replace")
                raise AdbError(err.strip() or f"adb failed ({completed.returncode})")
            return completed.stdout
        text = completed.stdout.decode("utf-8", "replace")
        err = completed.stderr.decode("utf-8", "replace")
        if completed.returncode != 0:
            raise AdbError((err or text).strip() or f"adb failed ({completed.returncode})")
        return text if text.strip() else err

    def getprop(self, key: str) -> str:
        if not re.match(r"^[a-z0-9._]+$", key):
            raise AdbError(f"unexpected property name {key!r}")
        return self.shell("getprop", key).strip()

    def identity(self) -> dict[str, str]:
        keys = [
            "ro.product.manufacturer",
            "ro.product.brand",
            "ro.product.model",
            "ro.product.device",
            "ro.build.version.release",
            "ro.build.version.sdk",
            "ro.build.display.id",
        ]
        return {key: self.getprop(key) for key in keys}

    def pm_list(self, flag: str | None = None) -> set[str]:
        args = ["pm", "list", "packages"]
        if flag:
            if flag not in {"-e", "-d", "-u", "-3", "-s", "-f"}:
                raise AdbError(f"unexpected pm flag {flag}")
            args.append(flag)
        return parse_package_list(self.shell(*args))

    def disable_user(self, package: str) -> str:
        package = validate_package(package)
        return self.shell("pm", "disable-user", "--user", "0", package)

    def enable(self, package: str) -> str:
        package = validate_package(package)
        return self.shell("pm", "enable", "--user", "0", package)


def parse_package_list(text: str) -> set[str]:
    found = set()
    for line in text.splitlines():
        line = line.strip()
        if not line.startswith("package:"):
            continue
        name = line.split(":", 1)[1].strip()
        if "=" in name:
            name = name.split("=", 1)[1]
        if PACKAGE_RE.match(name):
            found.add(name)
    return found


def disable_succeeded(output: str) -> bool:
    text = output.lower()
    if "securityexception" in text or "exception" in text or "error:" in text:
        return False
    return "disabled" in text


def connect(address: str, adb_bin: str | None = None) -> str:
    validate_serial(address)
    binary = adb_bin or find_adb()
    completed = subprocess.run(
        [binary, "connect", address],
        check=False,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=20,
    )
    return (completed.stdout or "").strip()


def disconnect(address: str, adb_bin: str | None = None) -> None:
    validate_serial(address)
    binary = adb_bin or find_adb()
    subprocess.run(
        [binary, "disconnect", address],
        check=False,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        timeout=15,
    )


def pair(address: str, code: str, adb_bin: str | None = None) -> str:
    validate_serial(address)
    if not re.fullmatch(r"\d{6}", code.strip()):
        raise AdbError("A wireless debugging pair code is 6 digits, shown on the TV.")
    binary = adb_bin or find_adb()
    completed = subprocess.run(
        [binary, "pair", address, code.strip()],
        check=False,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        timeout=30,
    )
    output = (completed.stdout or "").strip()
    if completed.returncode != 0 or "failed" in output.lower():
        raise AdbError(output or "pairing failed")
    return output


def list_devices(adb_bin: str | None = None) -> list[dict[str, str]]:
    binary = adb_bin or find_adb()
    completed = subprocess.run(
        [binary, "devices", "-l"],
        check=False,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        timeout=15,
    )
    devices = []
    for line in (completed.stdout or "").splitlines()[1:]:
        parts = line.split()
        if len(parts) < 2:
            continue
        devices.append({"serial": parts[0], "state": parts[1], "detail": " ".join(parts[2:])})
    return devices
