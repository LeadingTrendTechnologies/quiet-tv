"""Disable packages for the current user. Never uninstalls."""

from __future__ import annotations

from tvtool.adb import Adb, AdbError, disable_succeeded, validate_package
from tvtool.catalog import Catalog, Described, Plan, classify, is_protected


def plan_for(enabled: set[str], catalog: Catalog) -> Plan:
    return classify(enabled, catalog)


def disable_packages(adb: Adb, packages: list[Described], catalog: Catalog) -> list[tuple[str, str, str]]:
    """Returns (package, description, output) for packages that actually changed."""
    changed = []
    try:
        for item in packages:
            name = validate_package(item.name)
            if is_protected(name, catalog) or name in catalog.keep:
                raise AdbError(f"refusing to disable protected package {name}")
            output = adb.disable_user(name)
            if not disable_succeeded(output):
                raise AdbError(f"{name} did not disable: {output.strip()}")
            changed.append((name, item.description, output.strip()))
    except AdbError:
        for name, _description, _output in changed:
            try:
                adb.enable(name)
            except AdbError:
                pass
        raise
    return changed


def enable_packages(adb: Adb, packages: list[str]) -> None:
    for name in packages:
        adb.enable(validate_package(name))


def parse_selection(answer: str, count: int) -> list[int]:
    """Numbers the user typed, 1-based. Empty means disable nothing."""
    text = answer.strip().lower()
    if text in {"", "none", "n", "no"}:
        return []
    if text in {"all", "*"}:
        return list(range(1, count + 1))
    picked = []
    for piece in text.replace(",", " ").split():
        if not piece.isdigit():
            raise ValueError(f"not a number: {piece}")
        number = int(piece)
        if number < 1 or number > count:
            raise ValueError(f"{number} is not in 1..{count}")
        if number not in picked:
            picked.append(number)
    return picked


def chunks(items: list, size: int):
    if size < 1:
        raise ValueError("batch size must be positive")
    for start in range(0, len(items), size):
        yield items[start : start + size]
