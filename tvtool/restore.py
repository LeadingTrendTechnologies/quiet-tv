"""Write a restore script that undoes only what this tool changed.

The script re-enables packages. It never uninstalls.
"""

from __future__ import annotations

import re
from pathlib import Path

from tvtool.adb import PACKAGE_RE, validate_component, validate_package, validate_serial

SETTING_NS = re.compile(r"^(system|secure|global)$")
SETTING_KEY = re.compile(r"^[A-Za-z0-9_.]+$")
SETTING_VALUE = re.compile(r"^[A-Za-z0-9_.+-]*$")


def render_restore_script(
    serial: str,
    disabled_packages: list[tuple[str, str]],
    setting_changes: list[tuple[str, str, str]],
    previous_home: str | None,
) -> str:
    serial = validate_serial(serial)
    lines = [
        "#!/bin/sh",
        "# Restore a Quiet TV backup.",
        "# Re-enables packages that were disabled, puts back settings that were",
        "# changed, and returns the previous home screen. Packages are only re-enabled.",
        "set -eu",
        f'SERIAL="{serial}"',
        'ADB="${ADB:-adb}"',
        'printf "This puts back what Quiet changed on %s. Packages are re-enabled, not removed.\\n" "$SERIAL"',
        'printf "Continue? [y/N] "',
        "read -r answer",
        'case "$answer" in',
        "  y|Y) ;;",
        '  *) echo "Left the TV as it is."; exit 0 ;;',
        "esac",
        '"$ADB" connect "$SERIAL" >/dev/null 2>&1 || true',
        "adb_s() {",
        '  "$ADB" -s "$SERIAL" "$@"',
        "}",
        "",
    ]
    if not disabled_packages and not setting_changes and not previous_home:
        lines.append('echo "This backup did not change the TV. Nothing to restore."')
    for package, _description in disabled_packages:
        package = validate_package(package)
        lines.append(f'echo "enable {package}"')
        lines.append(f'adb_s shell pm enable --user 0 {package}')
    for namespace, key, original in setting_changes:
        if not SETTING_NS.match(namespace) or not SETTING_KEY.match(key):
            raise ValueError(f"refusing setting {namespace}/{key}")
        if original in ("", "null"):
            lines.append(f'echo "delete {namespace} {key}"')
            lines.append(f"adb_s shell settings delete {namespace} {key}")
        else:
            if not SETTING_VALUE.match(original):
                raise ValueError(f"refusing setting value {original!r}")
            lines.append(f'echo "restore {namespace} {key}={original}"')
            lines.append(f"adb_s shell settings put {namespace} {key} {original}")
    if previous_home:
        component = validate_component(previous_home)
        lines.append(f'echo "home {component}"')
        lines.append(f"adb_s shell cmd package set-home-activity {component}")
    lines.append('echo "Restore finished. Press Home on the remote."')
    lines.append("")
    script = "\n".join(lines)
    assert_restore_is_safe(script)
    return script


def assert_restore_is_safe(script: str) -> None:
    for line in script.splitlines():
        code = line.split("#", 1)[0].lower()
        if "uninstall" in code:
            raise RuntimeError("restore script must not uninstall")


def write_restore_script(path: Path, script: str) -> None:
    assert_restore_is_safe(script)
    path.write_text(script, encoding="utf-8")
    path.chmod(0o755)


def load_changes(backup: Path) -> list[str]:
    file = backup / "changed-packages.txt"
    if not file.exists():
        return []
    packages = []
    for line in file.read_text(encoding="utf-8").splitlines():
        name = line.split("\t", 1)[0].strip()
        if name and PACKAGE_RE.match(name):
            packages.append(name)
    return packages
