"""Guided backup, install, and debloat. Every change waits for a yes."""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from pathlib import Path

from tvtool.adb import (
    Adb,
    AdbError,
    connect,
    disable_succeeded,
    disconnect,
    find_adb,
    list_devices,
    validate_component,
)
from tvtool.backup import HOME_INTENT, home_package, new_backup_dir, parse_meminfo, take_backup
from tvtool.catalog import Catalog, Described, load_catalog
from tvtool.debloat import chunks, disable_packages, enable_packages, parse_selection, plan_for
from tvtool.restore import render_restore_script, write_restore_script
from tvtool.shots import capture

ROOT = Path(__file__).resolve().parent.parent
QUIET_ACTIVITY = "tv.quiet.home/.MainActivity"
SLEEP_SERVICE = "tv.quiet.home/.SleepService"
SLEEP_SERVICE_LONG = "tv.quiet.home/tv.quiet.home.SleepService"
LAUNCHERS = {
    "com.google.android.apps.tv.launcherx",
    "com.google.android.tvlauncher",
    "com.google.android.tungsten.setupwraith",
}
# Higher-priority home apps on Google TV. set-home-activity does not beat them.
BLOCKING_HOMES = (
    (
        "com.google.android.apps.tv.launcherx",
        "Google TV home screen. The Home button keeps opening it until this is turned off.",
    ),
    (
        "com.google.android.tvlauncher",
        "Older Android TV home screen. Same Home-button problem as Google TV's launcher.",
    ),
    (
        "com.google.android.tungsten.setupwraith",
        "Setup wizard. It takes the Home button once the Google TV launcher is off. "
        "Turning it off also makes a factory reset harder.",
    ),
)
ANIMATION_KEYS = (
    "window_animation_scale",
    "transition_animation_scale",
    "animator_duration_scale",
)
BATCH = 8


@dataclass
class Transcript:
    lines: list[str] = field(default_factory=list)

    def say(self, text: str = "") -> None:
        print(text, flush=True)
        self.lines.append(text)

    def save(self, path: Path) -> None:
        path.write_text("\n".join(self.lines) + "\n", encoding="utf-8")


def ask(input_fn, prompt: str) -> str:
    try:
        return input_fn(prompt)
    except EOFError:
        return ""


def confirm(prompt: str, input_fn, default_yes: bool = False) -> bool:
    suffix = " [Y/n] " if default_yes else " [y/N] "
    answer = ask(input_fn, prompt + suffix).strip().lower()
    if answer in {"y", "yes"}:
        return True
    if answer in {"n", "no"}:
        return False
    return default_yes


def merged_accessibility_services(current: str, component: str) -> str:
    """Keep every service already on, and add Quiet's sleep service once."""
    component = validate_component(component)
    raw = (current or "").strip()
    if raw.lower() in {"", "null"}:
        parts: list[str] = []
    else:
        parts = [
            part.strip()
            for part in raw.split(":")
            if part.strip() and part.strip().lower() != "null"
        ]
    listed = set(parts)
    if component not in listed and SLEEP_SERVICE_LONG not in listed:
        parts.append(component)
    return ":".join(parts)


def quiet_installed(enabled: set[str]) -> bool:
    return "tv.quiet.home" in enabled


def without_launchers(items: list[Described], installed_quiet: bool) -> tuple[list[Described], list[Described]]:
    if installed_quiet:
        return items, []
    blocked = [item for item in items if item.name in LAUNCHERS]
    allowed = [item for item in items if item.name not in LAUNCHERS]
    return allowed, blocked


class Session:
    def __init__(self, backup: Path, serial: str, previous_home: str | None):
        self.backup = backup
        self.serial = serial
        self.previous_home = previous_home
        self.disabled: list[tuple[str, str]] = []
        self.settings: list[tuple[str, str, str]] = []

    def publish(self) -> Path:
        script = render_restore_script(
            self.serial,
            self.disabled,
            self.settings,
            self.previous_home if self._home_changed() else None,
        )
        path = self.backup / "restore.sh"
        write_restore_script(path, script)
        (self.backup / "changed-packages.txt").write_text(
            "".join(f"{name}\t{description}\n" for name, description in self.disabled),
            encoding="utf-8",
        )
        (self.backup / "setting-changes.tsv").write_text(
            "".join(f"{ns}\t{key}\t{value}\n" for ns, key, value in self.settings),
            encoding="utf-8",
        )
        return path

    def mark_home_changed(self) -> Path:
        (self.backup / "home-changed.txt").write_text(QUIET_ACTIVITY + "\n", encoding="utf-8")
        return self.publish()

    def note_disabled(self, name: str, description: str) -> Path:
        self.disabled.append((name, description))
        return self.publish()

    def _home_changed(self) -> bool:
        marker = self.backup / "home-changed.txt"
        return marker.exists()


def run(
    serial: str | None = None,
    dry_run: bool = False,
    backup_root: Path | None = None,
    apk: Path | None = None,
    input_fn=input,
    catalog: Catalog | None = None,
) -> Path | None:
    log = Transcript()
    adb_bin = find_adb()
    catalog = catalog or load_catalog()
    chosen = _choose_serial(serial, adb_bin, input_fn, log)
    if not chosen:
        return None
    if not _wait_authorized(chosen, adb_bin, input_fn, log):
        log.say("Stopped. The TV has not allowed this computer yet.")
        return None
    adb = Adb(serial=chosen, adb_bin=adb_bin)
    identity = adb.identity()
    model = identity.get("ro.product.model") or "unknown model"
    maker = identity.get("ro.product.manufacturer") or "unknown maker"
    release = identity.get("ro.build.version.release") or "?"
    log.say(f"{maker} {model}, Android {release}")
    log.say(f"Address {chosen}")
    log.say("Nothing has been changed.")
    if not confirm(f"Is this your TV ({maker} {model})?", input_fn):
        log.say("Stopped. No backup, no install, no packages changed.")
        disconnect(chosen, adb_bin)
        return None

    root = backup_root or (ROOT / "backups")
    root.mkdir(parents=True, exist_ok=True)
    backup = new_backup_dir(root)
    log.say(f"Backup folder: {backup}")
    _shot(adb, backup, "01-before-any-change.png", log)
    log.say("Reading packages and settings. This does not change the TV.")
    snapshot = take_backup(adb, backup)
    _shot(adb, backup, "02-after-backup.png", log)
    log.say(
        "Memory before: "
        + ", ".join(f"{key} {value}" for key, value in snapshot["memory"].items())
    )
    session = Session(backup, chosen, snapshot["home"])
    session.publish()

    enabled = set(snapshot["enabled"])
    apk_path = apk or (ROOT / "dist" / "quiet-home.apk")
    if dry_run:
        _print_plan(enabled, catalog, quiet_installed(enabled) or apk_path.exists(), log)
        log.say("Would turn on Quiet's sleep service, leaving other accessibility services on.")
        log.say("Dry run: backup and screenshots only. The TV was not changed.")
        _finish_log(log, backup, session, snapshot["memory"], None)
        return backup

    if apk_path.exists():
        if confirm("Install Quiet, the new home screen?", input_fn):
            _install_quiet(adb, apk_path, log)
            enabled = adb.pm_list("-e")
            _shot(adb, backup, "03-quiet-opened.png", log)
            if confirm("Set Quiet as the home screen?", input_fn):
                ready = True
                if session.previous_home is None:
                    log.say(
                        "Could not read the current home screen, "
                        "so restore cannot select the old home app."
                    )
                    ready = confirm("Continue anyway?", input_fn)
                    if not ready:
                        log.say("Left the current home screen in place.")
                if ready:
                    path = session.mark_home_changed()
                    if session.previous_home:
                        log.say(f"Previous home can be put back with: sh {path}")
                    _set_home(adb, session, log)
                    _shot(adb, backup, "04-after-home.png", log)
        else:
            log.say("Left the current home screen in place.")
    else:
        log.say(f"No APK at {apk_path}. Skipping the home screen install.")

    installed_quiet = quiet_installed(enabled) or (backup / "home-changed.txt").exists()
    # Refresh enabled after a possible install.
    try:
        enabled = adb.pm_list("-e")
    except AdbError as exc:
        log.say(f"Could not re-read packages ({exc}). Using the backup list.")
    installed_quiet = quiet_installed(enabled) or installed_quiet

    if installed_quiet:
        _offer_sleep_service(adb, log, input_fn)

    plan = plan_for(enabled, catalog)
    if plan.ads:
        log.say("")
        log.say("Ad, telemetry, and retail-demo packages that are installed:")
        for index, item in enumerate(plan.ads, 1):
            log.say(f"  {index}. {item.name}")
            log.say(f"     {item.description}")
        log.say("These are disabled for this user only. Each one can be turned back on.")
        if confirm("Disable this ad and telemetry list?", input_fn):
            _disable_in_batches(adb, plan.ads, catalog, backup, session, log, input_fn, "ads")
        else:
            log.say("Left the ad and telemetry packages enabled.")
    else:
        log.say("None of the curated ad or telemetry packages are installed.")

    allowed, blocked = without_launchers(plan.ask, installed_quiet)
    if blocked:
        log.say("")
        log.say("Not offering to disable the stock home screen yet, because Quiet is not installed:")
        for item in blocked:
            log.say(f"  {item.name}")
    if allowed:
        log.say("")
        log.say("These apps and features are still enabled. You might use them.")
        log.say("Press Enter to leave them all on, or type the numbers to disable.")
        for index, item in enumerate(allowed, 1):
            log.say(f"  {index}. {item.name}")
            log.say(f"     {item.description}")
        while True:
            raw = ask(input_fn, "Numbers to disable (Enter leaves them enabled): ")
            try:
                picked = parse_selection(raw, len(allowed))
                break
            except ValueError as exc:
                log.say(str(exc))
        chosen_items = [allowed[i - 1] for i in picked]
        if chosen_items:
            _disable_in_batches(
                adb, chosen_items, catalog, backup, session, log, input_fn, "optional"
            )
        else:
            log.say("Left those apps and features enabled.")

    if confirm("Speed up animations and trim cached files? Both are reversible or rebuild on their own.", input_fn):
        _speed(adb, session, log)
        session.publish()

    _shot(adb, backup, "05-after-changes.png", log)
    memory_after = None
    if session.disabled or session.settings:
        if confirm("Reboot the TV and take a final screenshot?", input_fn):
            log.say("Rebooting. This takes a minute.")
            try:
                adb.shell("reboot", timeout=15)
            except AdbError:
                pass
            if _wait_authorized(chosen, adb_bin, input_fn, log, tries=60):
                _shot(adb, backup, "06-after-reboot.png", log)
                try:
                    memory_after = parse_meminfo(adb.shell("dumpsys", "meminfo"))
                    (backup / "meminfo-after.txt").write_text(
                        adb.shell("dumpsys", "meminfo"),
                        encoding="utf-8",
                    )
                except AdbError as exc:
                    log.say(f"Could not read memory after reboot ({exc}).")
    path = session.publish()
    _finish_log(log, backup, session, snapshot["memory"], memory_after)
    log.say("")
    log.say(f"Restore with: sh {path}")
    log.say("Or: python3 -m tvtool restore " + str(backup))
    return backup


def _choose_serial(serial: str | None, adb_bin: str, input_fn, log: Transcript) -> str | None:
    if serial:
        if ":" not in serial:
            serial = serial + ":5555"
        log.say(f"Connecting to {serial}")
        log.say(connect(serial, adb_bin))
        return serial
    attached = [item for item in list_devices(adb_bin) if item["state"] in {"device", "unauthorized"}]
    if len(attached) == 1:
        log.say(f"Already attached: {attached[0]['serial']} ({attached[0]['state']})")
        return attached[0]["serial"]
    if len(attached) > 1:
        log.say("More than one ADB device is attached:")
        for index, item in enumerate(attached, 1):
            log.say(f"  {index}. {item['serial']} ({item['state']})")
        raw = ask(input_fn, "Which number is the TV? ")
        if raw.strip().isdigit() and 1 <= int(raw) <= len(attached):
            return attached[int(raw) - 1]["serial"]
        log.say("Stopped. Pass the address with --serial.")
        return None
    log.say("No ADB device yet. Looking on the local network for a Google TV or Chromecast.")
    from tvtool.discover import discover, local_ipv4

    origin = local_ipv4()
    if not origin:
        log.say("This computer does not look like it is on a home network.")
        log.say("Run this from a computer on the same Wi-Fi as the TV.")
        return None
    log.say(f"Scanning {origin.rsplit('.', 1)[0]}.0/24")
    found = discover(origin)
    if not found:
        log.say("Nothing answered on ports 8008, 8009, or 5555.")
        _enable_instructions(log)
        return None
    for item in found:
        label = item.name or item.model or "unnamed device"
        adb = f"ADB {item.adb_port}" if item.adb_port else "ADB closed"
        cast = f"Cast {item.cast_port}" if item.cast_port else "no Cast port"
        log.say(f"  {item.ip}  {label}  {cast}  {adb}")
    candidates = [item for item in found if item.adb_port]
    if not candidates:
        log.say("")
        log.say("The TV is on the network, and wireless debugging is not open.")
        _enable_instructions(log)
        return None
    target = candidates[0]
    if len(candidates) > 1:
        raw = ask(input_fn, "Which IP should be used? ")
        match = [item for item in candidates if item.ip == raw.strip()]
        if not match:
            log.say("Stopped.")
            return None
        target = match[0]
    serial = f"{target.ip}:{target.adb_port}"
    log.say(connect(serial, adb_bin))
    return serial


def _enable_instructions(log: Transcript) -> None:
    log.say("On the TV:")
    log.say("  Settings → System → About → Android TV OS build")
    log.say("  Press OK seven times until developer options turn on.")
    log.say("  Settings → System → Developer options → USB debugging: on")
    log.say("  Wireless debugging: on. If it shows a pairing code, run:")
    log.say("    python3 -m tvtool pair IP:PAIR_PORT CODE")
    log.say("    python3 -m tvtool connect IP:CONNECT_PORT")
    log.say("  If there is no pairing screen, run python3 -m tvtool connect IP")
    log.say("  The TV will ask you to allow this computer. Allow it.")


def _wait_authorized(serial: str, adb_bin: str, input_fn, log: Transcript, tries: int = 30) -> bool:
    for attempt in range(tries):
        states = {item["serial"]: item["state"] for item in list_devices(adb_bin)}
        state = states.get(serial)
        if state == "device":
            return True
        if state == "unauthorized" and attempt == 0:
            log.say("The TV is showing an “Allow debugging?” prompt. Choose Allow.")
        if attempt == 8:
            log.say("Still waiting for the TV to allow debugging.")
            answer = ask(input_fn, "Press Enter after you allow it, or q to stop: ")
            if answer.strip().lower() == "q":
                return False
        time.sleep(2)
    return False


def _shot(adb: Adb, backup: Path, name: str, log: Transcript) -> None:
    dest = backup / "shots" / name
    try:
        capture(adb, dest)
        log.say(f"Screenshot {dest}")
    except AdbError as exc:
        log.say(f"Screenshot {name} failed: {exc}")


def _offer_sleep_service(adb: Adb, log: Transcript, input_fn) -> None:
    try:
        current = adb.shell("settings", "get", "secure", "enabled_accessibility_services").strip()
    except AdbError as exc:
        log.say(f"Could not read accessibility services ({exc}).")
        return
    merged = merged_accessibility_services(current, SLEEP_SERVICE)
    listed = {part.strip() for part in current.split(":") if part.strip()}
    already = SLEEP_SERVICE in listed or SLEEP_SERVICE_LONG in listed
    if already:
        try:
            adb.shell("settings", "put", "secure", "accessibility_enabled", "1")
        except AdbError as exc:
            log.say(f"Could not leave accessibility on ({exc}).")
            return
        log.say("Quiet's sleep service is already on.")
        return
    if not confirm(
        "Turn on Quiet so the sleep timer can put the TV in standby?",
        input_fn,
    ):
        log.say("Left accessibility services as they are.")
        return
    _enable_sleep_service(adb, log, merged)


def _enable_sleep_service(adb: Adb, log: Transcript, merged: str) -> None:
    try:
        adb.shell("settings", "put", "secure", "enabled_accessibility_services", merged)
        adb.shell("settings", "put", "secure", "accessibility_enabled", "1")
    except AdbError as exc:
        log.say(f"Could not turn on Quiet's sleep service ({exc}).")
        return
    log.say("Quiet's sleep service is on. Other accessibility services were left as they were.")


def _install_quiet(adb: Adb, apk: Path, log: Transcript) -> None:
    log.say(f"Installing {apk.name}")
    try:
        output = adb.install(apk)
    except AdbError as exc:
        log.say(f"adb install did not finish ({exc}). Trying install from the TV's temp folder.")
        remote = "/data/local/tmp/quiet-home.apk"
        adb.push(apk, remote)
        output = adb.shell("pm", "install", "-r", remote)
    log.say(output.strip())
    if "success" not in output.lower():
        raise SystemExit("Quiet did not install. Nothing else was changed.")
    log.say("Opening Quiet.")
    log.say(adb.shell("am", "start", "-n", QUIET_ACTIVITY).strip())


def blocker_for_home(resolve_text: str) -> str | None:
    winner = home_package(resolve_text)
    if winner in {name for name, _description in BLOCKING_HOMES}:
        return winner
    return None


def _set_home(adb: Adb, session: Session, log: Transcript) -> None:
    """Make Quiet the screen the Home button opens."""
    component = validate_component(QUIET_ACTIVITY)
    reasons = dict(BLOCKING_HOMES)
    try:
        output = adb.shell("cmd", "package", "set-home-activity", component)
        log.say(output.strip() or "Home activity set.")
    except AdbError as exc:
        log.say(f"Could not set the home activity ({exc}).")
        log.say("Press Home on the remote and choose Quiet when the TV asks.")
        return
    for _ in range(len(BLOCKING_HOMES)):
        try:
            resolved = adb.shell(*HOME_INTENT)
        except AdbError as exc:
            log.say(f"Could not check which app owns Home ({exc}).")
            break
        blocker = blocker_for_home(resolved)
        if blocker is None:
            winner = home_package(resolved)
            if winner and winner != "tv.quiet.home":
                log.say(f"Home still opens {winner}.")
                log.say("Press Home on the remote and choose Quiet when the TV asks.")
            break
        log.say(f"{blocker} still owns the Home button. Turning it off for this user.")
        session.note_disabled(blocker, reasons[blocker])
        try:
            output = adb.disable_user(blocker)
        except AdbError as exc:
            log.say(f"Could not turn off {blocker} ({exc}).")
            break
        if not disable_succeeded(output):
            log.say(f"Could not turn off {blocker}: {output.strip()}")
            break
        log.say(f"disabled {blocker}")
        log.say(f"  {output.strip()}")
        try:
            adb.shell("am", "force-stop", blocker)
        except AdbError as exc:
            log.say(f"Could not close {blocker} ({exc}).")
    try:
        adb.shell("input", "keyevent", "KEYCODE_HOME")
    except AdbError as exc:
        log.say(f"Could not press Home ({exc}).")


def _disable_in_batches(adb, items, catalog, backup, session, log, input_fn, label: str) -> None:
    step = 1
    for batch in chunks(items, BATCH):
        noted = []
        for item in batch:
            session.note_disabled(item.name, item.description)
            noted.append(item.name)
        try:
            changed = disable_packages(adb, batch, catalog)
        except AdbError as exc:
            log.say(f"Stopped disabling: {exc}")
            log.say("Anything from this batch that did change has been turned back on.")
            session.disabled = [item for item in session.disabled if item[0] not in set(noted)]
            session.publish()
            return
        for name, _description, output in changed:
            log.say(f"disabled {name}")
            log.say(f"  {output}")
        _shot(adb, backup, f"05-{label}-{step:02d}.png", log)
        names = ", ".join(name for name, _, _ in changed)
        if not confirm(f"Look at the TV. Still working after disabling {names}?", input_fn):
            log.say("Turning that batch back on and stopping.")
            enable_packages(adb, [name for name, _, _ in changed])
            session.disabled = [item for item in session.disabled if item[0] not in {n for n, _, _ in changed}]
            session.publish()
            return
        step += 1


def _speed(adb: Adb, session: Session, log: Transcript) -> None:
    current = {}
    for key in ANIMATION_KEYS:
        current[key] = adb.shell("settings", "get", "global", key).strip() or "null"
        session.settings.append(("global", key, current[key]))
    session.publish()
    for key in ANIMATION_KEYS:
        adb.shell("settings", "put", "global", key, "0.5")
        log.say(f"animation {key}: {current[key]} -> 0.5")
    log.say(adb.shell("pm", "trim-caches", "999G").strip() or "Trimmed caches.")


def _print_plan(enabled: set[str], catalog: Catalog, installed_quiet: bool, log: Transcript) -> None:
    plan = plan_for(enabled, catalog)
    log.say(f"Would offer to disable {len(plan.ads)} ad/telemetry packages.")
    for item in plan.ads:
        log.say(f"  {item.name}")
    allowed, blocked = without_launchers(plan.ask, installed_quiet)
    log.say(f"Would ask before touching {len(allowed)} apps or features.")
    if blocked:
        log.say(f"Would hide {len(blocked)} home-screen packages until Quiet is installed.")


def _finish_log(log, backup, session, memory_before, memory_after) -> None:
    lines = ["# Quiet TV log", ""]
    lines.extend(log.lines)
    lines.append("")
    lines.append("## Memory")
    lines.append("")
    for key, value in memory_before.items():
        after = ""
        if memory_after and key in memory_after:
            after = f" → {memory_after[key]}"
        lines.append(f"- {key}: {value}{after}")
    lines.append("")
    lines.append("## Disabled")
    lines.append("")
    if session.disabled:
        for name, description in session.disabled:
            lines.append(f"- `{name}` — {description}")
            lines.append(f"  `adb shell pm enable --user 0 {name}`")
    else:
        lines.append("Nothing was disabled.")
    lines.append("")
    lines.append("Play Services, the Play Store, location, HDMI inputs, the remote, and keyboards were not changed.")
    (backup / "LOG.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    log.save(backup / "transcript.txt")
