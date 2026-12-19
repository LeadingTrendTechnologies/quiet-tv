import json
import tempfile
import unittest
from pathlib import Path

from tvtool.adb import (
    Adb,
    AdbError,
    disable_succeeded,
    parse_package_list,
    validate_component,
    validate_package,
)
from tvtool.backup import home_package, parse_home_component, parse_meminfo
from tvtool.catalog import HARD_NEVER, Catalog, Described, classify, is_protected, load_catalog
from tvtool.debloat import chunks, disable_packages, parse_selection
from tvtool.discover import is_private_ip, port_open, scan_targets
from tvtool.flow import (
    SLEEP_SERVICE,
    SLEEP_SERVICE_LONG,
    Session,
    blocker_for_home,
    merged_accessibility_services,
    without_launchers,
)
from tvtool.publish import read_app_version, render_version_json
from tvtool.restore import assert_restore_is_safe, render_restore_script

ROOT = Path(__file__).resolve().parents[1]


class CatalogTests(unittest.TestCase):
    def test_real_lists_do_not_auto_disable_protected_packages(self):
        catalog = load_catalog()
        installed = set(HARD_NEVER) | set(catalog.ads) | set(catalog.ask)
        plan = classify(installed, catalog)
        planned = {item.name for item in plan.ads}
        self.assertTrue(planned.isdisjoint(HARD_NEVER))
        self.assertNotIn("com.android.location.fused", planned)
        self.assertNotIn("com.tcl.suspension", planned)
        self.assertNotIn("com.google.android.gms", planned)
        self.assertIn("com.google.android.tvrecommendations", planned)
        asked = {item.name for item in plan.ask}
        self.assertIn("com.google.android.apps.tv.launcherx", asked)
        self.assertNotIn("com.google.android.apps.tv.launcherx", planned)
        self.assertNotIn("com.netflix.ninja", planned)
        self.assertNotIn("com.netflix.ninja", asked)

    def test_named_apps_and_features_stay_enabled(self):
        catalog = load_catalog()
        wanted = {
            "com.google.android.youtube.tv",
            "com.google.android.apps.youtube.unplugged",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.disney.disneyplus",
            "com.hulu.livingroomplus",
            "com.apple.atve.androidtv.appletv",
            "com.wbd.hbomax",
            "com.wbd.stream",
            "com.google.android.apps.mediashell",
            "com.google.android.apps.tv.dreamx",
            "com.google.android.backdrop",
            "com.peacocktv.peacockandroid",
            "tv.twitch.android.app",
        }
        self.assertTrue(wanted <= set(catalog.keep))
        plan = classify(wanted | set(catalog.ads) | set(catalog.ask), catalog)
        offered = {item.name for item in plan.ads + plan.ask}
        self.assertTrue(wanted.isdisjoint(offered))

    def test_keep_file_wins_over_ads(self):
        catalog = Catalog(
            never=HARD_NEVER,
            ads={"com.example.ads": "ads"},
            ask={},
            keep=frozenset({"com.example.ads"}),
        )
        plan = classify({"com.example.ads"}, catalog)
        self.assertEqual(plan.ads, [])
        self.assertIn("com.example.ads", plan.kept)

    def test_ask_wins_when_listed_twice(self):
        catalog = Catalog(
            never=HARD_NEVER,
            ads={"com.example.app": "ads"},
            ask={"com.example.app": "maybe useful"},
            keep=frozenset(),
        )
        plan = classify({"com.example.app"}, catalog)
        self.assertEqual(plan.ads, [])
        self.assertEqual(plan.ask, [Described("com.example.app", "maybe useful")])

    def test_unknown_packages_are_left_alone(self):
        catalog = load_catalog()
        plan = classify({"com.someone.videoplayer"}, catalog)
        self.assertEqual(plan.ads, [])
        self.assertEqual(plan.ask, [])

    def test_heuristic_asks_instead_of_disabling(self):
        catalog = load_catalog()
        plan = classify({"com.oem.analytics", "com.oem.ad.service"}, catalog)
        asked = {item.name for item in plan.ask}
        self.assertEqual(asked, {"com.oem.ad.service", "com.oem.analytics"})
        self.assertEqual(plan.ads, [])

    def test_android_framework_names_are_not_heuristic(self):
        catalog = load_catalog()
        plan = classify({"com.android.metrics", "com.google.android.gms.analytics"}, catalog)
        self.assertEqual(plan.ask, [])
        self.assertEqual(plan.ads, [])

    def test_input_methods_are_protected(self):
        catalog = load_catalog()
        self.assertTrue(is_protected("com.vendor.inputmethod.pinyin", catalog))
        plan = classify({"com.vendor.inputmethod.pinyin"}, catalog)
        self.assertEqual(plan.ads, [])
        self.assertEqual(plan.ask, [])


class DiscoverTests(unittest.TestCase):
    def test_public_addresses_are_not_scanned(self):
        self.assertEqual(scan_targets("8.8.8.8"), [])
        self.assertEqual(scan_targets("1.1.1.1"), [])
        self.assertFalse(is_private_ip("172.15.0.1"))
        self.assertFalse(is_private_ip("172.32.0.1"))
        self.assertFalse(port_open("8.8.8.8", 80, timeout=0.1))

    def test_scan_stays_inside_one_private_24(self):
        targets = scan_targets("192.168.4.20")
        self.assertEqual(len(targets), 253)
        self.assertNotIn("192.168.4.20", targets)
        self.assertNotIn("192.168.4.0", targets)
        self.assertNotIn("192.168.4.255", targets)
        self.assertTrue(all(is_private_ip(host) for host in targets))
        self.assertTrue(all(host.startswith("192.168.4.") for host in targets))

    def test_cloud_sized_private_net_is_still_only_a_24(self):
        targets = scan_targets("10.1.2.3")
        self.assertEqual(len(targets), 253)
        self.assertTrue(all(host.startswith("10.1.2.") for host in targets))


class AdbParseTests(unittest.TestCase):
    def test_package_list_with_paths(self):
        text = "package:/system/app/Foo.apk=com.foo.bar\npackage:com.foo.baz\nnoise\n"
        self.assertEqual(parse_package_list(text), {"com.foo.bar", "com.foo.baz"})

    def test_disable_output(self):
        self.assertTrue(disable_succeeded("Package com.foo new state: disabled-user"))
        self.assertFalse(disable_succeeded("SecurityException: Shell cannot change component state"))

    def test_home_component(self):
        text = (
            "priority=2 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n"
            "com.google.android.apps.tv.launcherx/.HomeActivity\n"
        )
        self.assertEqual(
            parse_home_component(text),
            "com.google.android.apps.tv.launcherx/.HomeActivity",
        )
        validate_component("tv.quiet.home/.MainActivity")
        resolved = (
            "  name=com.google.android.apps.tv.launcherx.home.HomeActivity\n"
            "  packageName=com.google.android.apps.tv.launcherx\n"
        )
        self.assertEqual(
            parse_home_component(resolved),
            "com.google.android.apps.tv.launcherx/com.google.android.apps.tv.launcherx.home.HomeActivity",
        )
        self.assertEqual(home_package(resolved), "com.google.android.apps.tv.launcherx")
        self.assertEqual(blocker_for_home(resolved), "com.google.android.apps.tv.launcherx")
        quiet = "  name=tv.quiet.home.MainActivity\n  packageName=tv.quiet.home\n"
        self.assertIsNone(blocker_for_home(quiet))

    def test_rejects_weird_package_names(self):
        with self.assertRaises(AdbError):
            validate_package("com.foo;reboot")
        with self.assertRaises(AdbError):
            validate_package("com.foo bar")

    def test_meminfo(self):
        text = "Total RAM: 1,800,000K (status normal)\nFree RAM: 700,000K\nUsed RAM: 1,000,000K\n"
        parsed = parse_meminfo(text)
        self.assertEqual(parsed["Total RAM"], "1,800,000K (status normal)")


class DebloatTests(unittest.TestCase):
    def test_disable_sends_disable_user_and_rolls_back(self):
        calls = []

        def runner(cmd, timeout, binary):
            calls.append(cmd)
            package = cmd[-1]
            if "disable-user" in cmd and package == "com.example.second":
                return "SecurityException: denied"
            if "disable-user" in cmd:
                return f"Package {package} new state: disabled-user"
            return "Package new state: enabled"

        adb = Adb(serial="192.168.1.9:5555", runner=runner, adb_bin="adb")
        catalog = load_catalog()
        items = [
            Described("com.example.first", "first"),
            Described("com.example.second", "second"),
        ]
        with self.assertRaises(AdbError):
            disable_packages(adb, items, catalog)
        flat = [" ".join(cmd) for cmd in calls]
        self.assertTrue(any("pm disable-user --user 0 com.example.first" in line for line in flat))
        self.assertTrue(any("pm enable --user 0 com.example.first" in line for line in flat))
        self.assertFalse(any("uninstall" in line for line in flat))

    def test_refuses_protected_package_before_any_command(self):
        calls = []

        def runner(cmd, timeout, binary):
            calls.append(cmd)
            return "Package new state: disabled-user"

        adb = Adb(serial="192.168.1.9:5555", runner=runner, adb_bin="adb")
        with self.assertRaises(AdbError):
            disable_packages(
                adb,
                [Described("com.android.location.fused", "would boot-loop")],
                load_catalog(),
            )
        self.assertEqual(calls, [])

    def test_selection_defaults_to_nothing(self):
        self.assertEqual(parse_selection("", 4), [])
        self.assertEqual(parse_selection("none", 4), [])
        self.assertEqual(parse_selection("2, 4", 4), [2, 4])
        self.assertEqual(parse_selection("all", 3), [1, 2, 3])
        with self.assertRaises(ValueError):
            parse_selection("9", 2)

    def test_batches_are_small(self):
        groups = list(chunks(list(range(17)), 8))
        self.assertEqual([len(group) for group in groups], [8, 8, 1])


class RestoreTests(unittest.TestCase):
    def test_script_reenables_and_does_not_remove(self):
        script = render_restore_script(
            "192.168.1.20:5555",
            [("com.google.android.tvrecommendations", "ads")],
            [("global", "window_animation_scale", "1.0")],
            "com.google.android.apps.tv.launcherx/.HomeActivity",
        )
        assert_restore_is_safe(script)
        self.assertIn("pm enable --user 0 com.google.android.tvrecommendations", script)
        self.assertIn("settings put global window_animation_scale 1.0", script)
        self.assertIn("set-home-activity com.google.android.apps.tv.launcherx/.HomeActivity", script)
        self.assertNotIn("pm uninstall", script)
        path = ROOT / "build" / "restore-syntax.sh"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(script, encoding="utf-8")
        import subprocess

        subprocess.run(["sh", "-n", str(path)], check=True)

    def test_rejects_shell_metacharacters_in_settings(self):
        with self.assertRaises(ValueError):
            render_restore_script("192.168.1.20:5555", [], [("global", "window_animation_scale", "$(reboot)")], None)

    def test_sources_do_not_issue_uninstall(self):
        for path in (ROOT / "tvtool").rglob("*.py"):
            text = path.read_text(encoding="utf-8").lower()
            self.assertNotIn("pm uninstall", text)
            self.assertNotIn("adb uninstall", text)
            self.assertNotIn("cmd package uninstall", text)


class FlowGuardTests(unittest.TestCase):
    def test_sleep_service_is_appended_without_dropping_others(self):
        talkback = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
        merged = merged_accessibility_services(talkback, SLEEP_SERVICE)
        self.assertEqual(merged, f"{talkback}:{SLEEP_SERVICE}")
        again = merged_accessibility_services(merged, SLEEP_SERVICE)
        self.assertEqual(again, merged)
        self.assertEqual(merged_accessibility_services("null", SLEEP_SERVICE), SLEEP_SERVICE)
        self.assertEqual(merged_accessibility_services("", SLEEP_SERVICE), SLEEP_SERVICE)
        kept = merged_accessibility_services(SLEEP_SERVICE_LONG, SLEEP_SERVICE)
        self.assertEqual(kept, SLEEP_SERVICE_LONG)

    def test_stock_launcher_is_hidden_until_quiet_is_installed(self):
        items = [
            Described("com.google.android.apps.tv.launcherx", "home"),
            Described("com.netflix.ninja", "netflix"),
        ]
        allowed, blocked = without_launchers(items, installed_quiet=False)
        self.assertEqual([item.name for item in blocked], ["com.google.android.apps.tv.launcherx"])
        self.assertEqual([item.name for item in allowed], ["com.netflix.ninja"])
        allowed, blocked = without_launchers(items, installed_quiet=True)
        self.assertEqual(blocked, [])
        self.assertEqual(len(allowed), 2)


class SessionRestoreTests(unittest.TestCase):
    def test_publish_before_home_change_puts_previous_home_back(self):
        previous = "com.google.android.apps.tv.launcherx/.HomeActivity"
        with tempfile.TemporaryDirectory() as tmp:
            session = Session(Path(tmp), "192.168.1.20:5555", previous)
            early = session.publish().read_text(encoding="utf-8")
            self.assertNotIn("set-home-activity", early)
            self.assertIn("Nothing to restore", early)
            script = session.mark_home_changed().read_text(encoding="utf-8")
        assert_restore_is_safe(script)
        self.assertIn(f"set-home-activity {previous}", script)
        self.assertNotIn("uninstall", script)

    def test_noting_a_package_before_disable_enables_it_on_restore(self):
        with tempfile.TemporaryDirectory() as tmp:
            session = Session(Path(tmp), "192.168.1.20:5555", None)
            path = session.note_disabled("com.example.launcher", "stock home")
            script = path.read_text(encoding="utf-8")
        assert_restore_is_safe(script)
        self.assertIn("pm enable --user 0 com.example.launcher", script)
        self.assertNotIn("uninstall", script)


class PublishTests(unittest.TestCase):
    def test_version_json_matches_the_gradle_fields(self):
        code, name = read_app_version(
            """
            versionCode = 37
            versionName = "1.15.0"
            """
        )
        self.assertEqual((37, "1.15.0"), (code, name))
        body = json.loads(render_version_json(code, name))
        self.assertEqual(body, {"versionCode": 37, "versionName": "1.15.0"})

    def test_real_gradle_file_has_a_version(self):
        text = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")
        code, name = read_app_version(text)
        self.assertGreater(code, 0)
        self.assertTrue(name)

    def test_missing_version_is_rejected(self):
        with self.assertRaises(ValueError):
            read_app_version("versionName = \"1.15.0\"")
        with self.assertRaises(ValueError):
            render_version_json(0, "1.15.0")


if __name__ == "__main__":
    unittest.main()
