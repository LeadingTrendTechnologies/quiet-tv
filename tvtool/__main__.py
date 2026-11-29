"""Command line for finding, backing up, and debloating your own Google TV."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from tvtool import __version__
from tvtool.adb import AdbError, connect, find_adb, pair
from tvtool.discover import discover, local_ipv4
from tvtool.flow import run
from tvtool.publish import publish
from tvtool.restore import load_changes


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="quiet",
        description="Back up a Google TV you own, disable ads without uninstalling, and install Quiet.",
    )
    parser.add_argument("--version", action="version", version=f"quiet {__version__}")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("discover", help="Look for a Google TV on this computer's local network")

    connect_cmd = sub.add_parser("connect", help="Connect to a TV that already has wireless debugging on")
    connect_cmd.add_argument("address", help="IP or IP:port")

    pair_cmd = sub.add_parser("pair", help="Pair with Android 11+ wireless debugging")
    pair_cmd.add_argument("address", help="IP:pairing-port shown on the TV")
    pair_cmd.add_argument("code", help="6-digit code shown on the TV")

    run_cmd = sub.add_parser("run", help="Back up, ask, install Quiet, and debloat")
    run_cmd.add_argument("--serial", help="ADB serial, usually IP:5555")
    run_cmd.add_argument("--dry-run", action="store_true", help="Back up and print the plan. Change nothing.")
    run_cmd.add_argument("--apk", type=Path, help="Quiet APK to install")

    restore_cmd = sub.add_parser("restore", help="Run the restore script from a backup folder")
    restore_cmd.add_argument("backup", type=Path)

    sub.add_parser(
        "publish",
        help="Build the release APK and upload it so other TVs can install it",
    )

    args = parser.parse_args(argv)
    try:
        if args.command == "discover":
            return _discover()
        if args.command == "connect":
            address = args.address if ":" in args.address else args.address + ":5555"
            print(connect(address))
            print("If the TV asks, choose Allow. Then run: python3 -m tvtool run --serial " + address)
            return 0
        if args.command == "pair":
            print(pair(args.address, args.code))
            print("Paired. Connect with the other port shown under Wireless debugging:")
            print("  python3 -m tvtool connect IP:PORT")
            return 0
        if args.command == "run":
            run(serial=args.serial, dry_run=args.dry_run, apk=args.apk)
            return 0
        if args.command == "restore":
            return _restore(args.backup)
        if args.command == "publish":
            publish()
            return 0
    except (AdbError, OSError, ValueError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    return 2


def _discover() -> int:
    find_adb()
    origin = local_ipv4()
    if not origin:
        print("This computer does not look like it is on a home network.")
        print("Run discover from a machine on the same Wi-Fi as the TV.")
        return 1
    print(f"Scanning {origin.rsplit('.', 1)[0]}.0/24 for Cast and ADB.")
    found = discover(origin)
    if not found:
        print("No Google TV or Chromecast answered.")
        print("Turn the TV on, then enable wireless debugging (see README).")
        return 1
    for item in found:
        label = item.name or item.model or "unnamed device"
        adb = "ADB open" if item.adb_port else "ADB closed"
        print(f"{item.ip}\t{label}\t{adb}")
    return 0


def _restore(backup: Path) -> int:
    script = backup / "restore.sh"
    if not script.exists():
        print(f"No restore.sh in {backup}", file=sys.stderr)
        return 1
    packages = load_changes(backup)
    print(f"This will re-enable {len(packages)} package(s) from {backup}.")
    print("The script asks again before it changes anything.")
    import os

    os.execvp("sh", ["sh", str(script)])
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
