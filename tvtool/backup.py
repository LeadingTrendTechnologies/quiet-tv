"""Read-only snapshot of the TV, taken before anything is changed."""

from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path

from tvtool.adb import Adb, COMPONENT_RE, PACKAGE_RE

HOME_INTENT = [
    "cmd",
    "package",
    "resolve-activity",
    "-a",
    "android.intent.action.MAIN",
    "-c",
    "android.intent.category.HOME",
]


def new_backup_dir(root: Path, now: datetime | None = None) -> Path:
    stamp = (now or datetime.now(timezone.utc)).strftime("%Y%m%dT%H%M%SZ")
    path = root / stamp
    path.mkdir(parents=True, exist_ok=False)
    return path


def parse_home_component(text: str) -> str | None:
    package_name = None
    class_name = None
    for line in text.splitlines():
        stripped = line.strip()
        candidate = stripped.split()[-1] if stripped else ""
        if candidate.startswith("name="):
            candidate = candidate.split("=", 1)[1]
        if COMPONENT_RE.match(candidate):
            return candidate
        if stripped.startswith("packageName=") and package_name is None:
            package_name = stripped.split("=", 1)[1].strip()
        elif stripped.startswith("name=") and class_name is None:
            class_name = stripped.split("=", 1)[1].strip()
    if package_name and class_name and class_name.startswith(package_name + "."):
        component = f"{package_name}/{class_name}"
        if COMPONENT_RE.match(component) and PACKAGE_RE.match(package_name):
            return component
    return None


def home_package(text: str) -> str | None:
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped.startswith("packageName="):
            continue
        name = stripped.split("=", 1)[1].strip()
        if PACKAGE_RE.match(name):
            return name
    component = parse_home_component(text)
    if not component or "/" not in component:
        return None
    package_name = component.split("/", 1)[0]
    if PACKAGE_RE.match(package_name):
        return package_name
    return None


def parse_meminfo(text: str) -> dict[str, str]:
    found = {}
    for line in text.splitlines():
        if ":" not in line:
            continue
        key, value = line.split(":", 1)
        label = key.strip()
        if label in {"Total RAM", "Free RAM", "Used RAM", "Lost RAM"}:
            found[label] = value.strip()
    return found


def take_backup(adb: Adb, dest: Path) -> dict:
    dest.mkdir(parents=True, exist_ok=True)
    identity = adb.identity()
    (dest / "identity.tsv").write_text(
        "".join(f"{key}\t{value}\n" for key, value in identity.items()),
        encoding="utf-8",
    )
    (dest / "serial.txt").write_text((adb.serial or "") + "\n", encoding="utf-8")
    (dest / "getprop.txt").write_text(adb.shell("getprop"), encoding="utf-8")
    enabled = adb.pm_list("-e")
    disabled = adb.pm_list("-d")
    (dest / "packages-enabled.txt").write_text(_lines(enabled), encoding="utf-8")
    (dest / "packages-disabled.txt").write_text(_lines(disabled), encoding="utf-8")
    (dest / "packages-paths.txt").write_text(adb.shell("pm", "list", "packages", "-f"), encoding="utf-8")
    (dest / "packages-third-party.txt").write_text(adb.shell("pm", "list", "packages", "-3"), encoding="utf-8")
    for namespace in ("system", "secure", "global"):
        (dest / f"settings-{namespace}.txt").write_text(
            adb.shell("settings", "list", namespace),
            encoding="utf-8",
        )
    home_text = adb.shell(*HOME_INTENT)
    (dest / "home.txt").write_text(home_text, encoding="utf-8")
    mem = adb.shell("dumpsys", "meminfo")
    (dest / "meminfo-before.txt").write_text(mem, encoding="utf-8")
    return {
        "identity": identity,
        "enabled": enabled,
        "disabled": disabled,
        "home": parse_home_component(home_text),
        "memory": parse_meminfo(mem),
    }


def _lines(names: set[str]) -> str:
    return "".join(name + "\n" for name in sorted(names))
