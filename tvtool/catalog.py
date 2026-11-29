"""Classify installed packages. Unknown packages are left alone."""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

LIST_DIR = Path(__file__).resolve().parent / "lists"

# Last line of defense. These stay enabled even if a list file is edited badly.
HARD_NEVER = frozenset(
    {
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.tv.settings",
        "com.android.providers.settings",
        "com.android.bluetooth",
        "com.android.shell",
        "com.android.vending",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.gsf.login",
        "com.android.location.fused",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.webview",
        "com.google.android.webview",
        "com.google.android.tts",
        "com.google.android.marvin.talkback",
        "com.google.android.tv.remote.service",
        "com.tcl.suspension",
        "com.tcl.ttvs",
        "com.tcl.tv",
        "com.tcl.tvinput",
        "com.tcl.providers.config",
        "com.tcl.initsetup",
        "com.tcl.tcl_bt_rcu_service",
        "com.tcl.autopair",
        "tv.quiet.home",
    }
)

# Suggest, never auto-disable. Short tokens must match a whole package segment.
HEURISTIC_TOKENS = frozenset(
    {
        "ad",
        "ads",
        "advert",
        "advertise",
        "advertisement",
        "advertising",
        "analytics",
        "telemetry",
        "bugreport",
        "metrics",
        "tracking",
        "tracker",
        "acr",
    }
)

HEURISTIC_SKIP_PREFIXES = (
    "android.",
    "com.android.",
    "com.google.android.gms",
    "com.google.android.gsf",
)


@dataclass(frozen=True)
class Described:
    name: str
    description: str


@dataclass(frozen=True)
class Catalog:
    never: frozenset[str]
    ads: dict[str, str]
    ask: dict[str, str]
    keep: frozenset[str]


@dataclass(frozen=True)
class Plan:
    ads: list[Described]
    ask: list[Described]
    kept: list[str]
    protected_dropped: list[str]


def load_catalog(list_dir: Path | None = None) -> Catalog:
    root = list_dir or LIST_DIR
    never = set(HARD_NEVER)
    never.update(_names(root / "never_touch.txt"))
    return Catalog(
        never=frozenset(never),
        ads=_described(root / "ads_telemetry.txt"),
        ask=_described(root / "ask_first.txt"),
        keep=frozenset(_names(root / "keep.txt")),
    )


def is_protected(name: str, catalog: Catalog) -> bool:
    if name in catalog.never or name in HARD_NEVER:
        return True
    lowered = name.lower()
    if "inputmethod" in lowered:
        return True
    if lowered.endswith(".tvinput") or ".tvinput." in lowered:
        return True
    return False


def classify(installed: set[str], catalog: Catalog) -> Plan:
    ads: list[Described] = []
    ask: list[Described] = []
    kept: list[str] = []
    protected_dropped: list[str] = []
    claimed: set[str] = set()

    for name in sorted(installed):
        if name not in catalog.ads and name not in catalog.ask:
            continue
        if name in catalog.keep or is_protected(name, catalog):
            if name in catalog.ads or name in catalog.ask:
                if is_protected(name, catalog) and name in catalog.ads:
                    protected_dropped.append(name)
                else:
                    kept.append(name)
            claimed.add(name)
            continue
        if name in catalog.ask:
            # Ask wins when a package is on both lists.
            ask.append(Described(name, catalog.ask[name]))
        elif name in catalog.ads:
            ads.append(Described(name, catalog.ads[name]))
        claimed.add(name)

    for name in sorted(installed):
        if name in claimed or name in catalog.keep or is_protected(name, catalog):
            continue
        if _heuristic(name):
            ask.append(
                Described(
                    name,
                    "The package name looks like ads or telemetry. Left enabled unless you pick it.",
                )
            )

    kept.extend(sorted(name for name in installed if name in catalog.keep and name not in kept))
    return Plan(ads=ads, ask=ask, kept=sorted(set(kept)), protected_dropped=sorted(set(protected_dropped)))


def _heuristic(name: str) -> bool:
    if name.startswith(HEURISTIC_SKIP_PREFIXES):
        return False
    tokens = [part for part in name.lower().replace("_", ".").split(".") if part]
    for token in tokens:
        if token in HEURISTIC_TOKENS:
            return True
        if token.startswith("advert"):
            return True
    return False


def _names(path: Path) -> list[str]:
    names = []
    for name, _description in _rows(path):
        names.append(name)
    return names


def _described(path: Path) -> dict[str, str]:
    return {name: description for name, description in _rows(path)}


def _rows(path: Path) -> list[tuple[str, str]]:
    if not path.exists():
        return []
    rows = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        if "|" in line:
            name, description = line.split("|", 1)
        else:
            name, description = line, ""
        name = name.strip()
        description = description.strip() or name
        if name:
            rows.append((name, description))
    return rows
