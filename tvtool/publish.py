"""Build a release APK and publish it for TVs on any Wi-Fi."""

from __future__ import annotations

import json
import re
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

_VERSION_CODE = re.compile(r"versionCode\s*=\s*(\d+)")
_VERSION_NAME = re.compile(r'versionName\s*=\s*"([^"]+)"')


def read_app_version(gradle_text: str) -> tuple[int, str]:
    code = _VERSION_CODE.search(gradle_text)
    name = _VERSION_NAME.search(gradle_text)
    if code is None or name is None or not name.group(1).strip():
        raise ValueError("app/build.gradle.kts has no versionCode or versionName")
    return int(code.group(1)), name.group(1).strip()


def render_version_json(version_code: int, version_name: str) -> str:
    if version_code <= 0 or not version_name.strip():
        raise ValueError("versionCode and versionName are required")
    body = {"versionCode": version_code, "versionName": version_name}
    return json.dumps(body, indent=2) + "\n"


def publish(root: Path | None = None) -> None:
    root = root or ROOT
    gradlew = root / "gradlew"
    if not gradlew.is_file():
        raise OSError("gradlew is missing")
    if shutil.which("gh") is None:
        raise OSError("GitHub CLI is missing. Install it with: brew install gh")

    built = subprocess.run([str(gradlew), "assembleRelease"], cwd=root)
    if built.returncode != 0:
        raise OSError("assembleRelease failed")

    gradle_text = (root / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    version_code, version_name = read_app_version(gradle_text)
    apk_src = root / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
    if not apk_src.is_file():
        raise OSError(f"No release APK at {apk_src}")

    dist = root / "dist"
    dist.mkdir(exist_ok=True)
    apk = dist / "quiet-home.apk"
    manifest = dist / "version.json"
    shutil.copyfile(apk_src, apk)
    manifest.write_text(render_version_json(version_code, version_name), encoding="utf-8")

    tag = f"v{version_name}"
    print(f"Publishing Quiet {version_name} (versionCode {version_code}).")
    uploaded = subprocess.run(
        [
            "gh",
            "release",
            "create",
            tag,
            str(apk),
            str(manifest),
            "--title",
            f"Quiet {version_name}",
            "--notes",
            (
                f"Quiet {version_name} (versionCode {version_code}). "
                "TVs install this over the previous Quiet when the home screen is idle."
            ),
        ],
        cwd=root,
    )
    if uploaded.returncode != 0:
        raise OSError(
            f"gh release create failed ({uploaded.returncode}). "
            "If that tag already exists, raise versionCode and versionName, then publish again."
        )
    print(f"Published {tag}. TVs on any Wi-Fi pick this up while Quiet is open.")
