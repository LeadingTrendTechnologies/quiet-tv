# Quiet

A small home screen for a Google TV you own, and a backup tool that turns off manufacturer ads and telemetry without uninstalling anything.

Quiet is a clock, a rotating nature photograph, and a dock. The dock stays empty until you pick the apps. Nothing on the television is removed. Every package this tool turns off can be turned back on.

Version 1.15.10. Everything for the TV lives in `code/tv`. Run the commands below from that directory.

![Quiet, a clock and a dock over an alpine lake. This is a design preview, not a photograph of a TV.](design/home-preview.png)

The picture above is a design preview drawn from one of the wallpapers. It is not a screenshot from a television. This project was built on a machine that is not on your home Wi-Fi, so no TV was contacted, backed up, or changed.

## What you do on the TV first

1. Settings → System → About → **Android TV OS build**. Press OK seven times, until developer options turn on.
2. Settings → System → Developer options → **USB debugging** on. If there is a **Wireless debugging** switch, turn that on too.
3. Settings → Network & internet → Status. Note the IP address, usually `192.168.…`.

The computer you run this from has to be on the same network as the TV. Install `adb` there (`sudo apt install adb`, or `brew install android-platform-tools`).

## Already left on

These stay enabled. They are listed in `tvtool/lists/keep.txt`, and the debloat will not offer to turn them off:

- YouTube and YouTube TV
- Netflix, Prime Video, Disney+, Hulu, HBO Max, Peacock, and Twitch
- The Apple TV app
- Casting from a phone
- Ambient mode, the photos that play when the TV is idle

YouTube Music, Spotify, and Google Assistant were not on that list, so `./quiet run` still asks before those. Press Enter and they stay too. The stock Google TV home is also still a question: it is where the sponsored rows live, and disabling it before Quiet is installed can boot the TV to a blank screen. The script hides that choice until Quiet is installed.

## Run it

From `code/tv`:

```sh
./quiet discover
./quiet run
```

`run` stops until you confirm the make and model. Then, in order:

1. Saves a screenshot and a full backup under `backups/<timestamp>/`.
2. Asks, then installs Quiet and opens it. Another screenshot.
3. Asks before making Quiet the home screen. Press Home on the remote if the TV wants you to pick it.
4. Lists the ad, telemetry, and store-demo packages that are actually installed. One yes disables that list with `pm disable-user --user 0`. It does not uninstall them.
5. Shows the apps and features you might use. Enter keeps them. Numbers disable only those.
6. After each small batch, takes a screenshot and asks if the TV still works. No turns that batch back on.
7. Optionally sets system animations to half speed and trims caches.
8. Optionally reboots, then takes a final screenshot.
9. Writes `backups/<timestamp>/restore.sh` and `LOG.md`.

A dry run backs up and prints the plan, and changes nothing:

```sh
./quiet run --dry-run
```

Android 11 and newer often show a pairing code instead of port 5555:

```sh
./quiet pair 192.168.1.20:37123 123456
./quiet connect 192.168.1.20:34567
./quiet run --serial 192.168.1.20:34567
```

The TV will ask to allow this computer. Choose Allow. If a USB speaker or drive loses power while USB debugging is on, turn USB debugging off when you are done.

## Restore

```sh
sh backups/<timestamp>/restore.sh
```

or:

```sh
sh scripts/restore.sh backups/<timestamp>
./quiet restore backups/<timestamp>
```

The script asks again, then re-enables every package that was disabled, puts the animation settings back, and returns the previous home screen. It does not uninstall Quiet or anything else. One package by hand:

```sh
adb shell pm enable --user 0 com.example.app
```

## What it will not turn off

Play Services, the Play Store, fused location (disabling `com.android.location.fused` can boot-loop a TV), HDMI and antenna inputs, TCL's Inputs button (`com.tcl.suspension`), TCL system updates (`com.tcl.ttvs`), the remote, on-screen keyboards, TalkBack, and text-to-speech.

Play Services keeps Google's own telemetry. Turning Play Services off breaks the store, sign-in, and casting. The sponsored rows go away because Quiet replaces that home screen.

Ads inside YouTube, or any other app, belong to that app. This does not remove them.

Packages whose names merely look like ads are put on the checklist. They are not disabled on their own. Anything this tool does not recognize is left alone.

## Using Quiet

OK opens the focused app. Hold OK, or the Menu key, to pin or unpin. Up opens the full list. Back closes it. The dock holds 12 apps, added at the end.

The wallpaper changes on its own, crossfading through twenty landscapes: coast, desert, alpine lake, redwood, tide, snow, canyon, waterfall, meadow, fjord, clouds, autumn, lagoon, glacier, river, rainforest, savanna, lavender, terraces, and island. The default is every 8 minutes. In the app list, focus **Wallpaper** and press left or right (2, 5, 8, 15, 30, or 60 minutes). The clock follows the TV's 12-hour or 24-hour setting.

Menu → **Sleep** starts a timer: Off, 15, 30, 60, 90, or 120 minutes. The countdown keeps running in other apps. When it reaches zero the TV goes to standby. That needs Quiet turned on in Accessibility. `./quiet run` can turn that on and leaves any other accessibility service in place. If it is off, picking a duration opens Accessibility settings.

In that same Sleep list, **Remote button** lets you press a spare button on the remote. After that, the button opens the sleep times on top of whatever is playing. Pick a time and the list goes away. Back closes it without changing the timer. D-pad, OK, Back, Home, volume, mute, and power cannot be assigned.

## Build

From `code/tv`, `dist/quiet-home.apk` is the sideload build. It stays on this machine and is not committed, because the file is too large for GitHub. The published binary comes from the GitHub Release. Rebuilding needs an Android SDK with platform 35:

```sh
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew assembleRelease test
cp app/build/outputs/apk/release/app-release.apk dist/quiet-home.apk
```

`signing/quiet-home.keystore` (password `quiet-home`, alias `quiet`) exists so a later build can install over this one. It is a throwaway sideload key. Do not use it for anything else.

## Updates

A TV on another Wi-Fi installs a newer Quiet by itself once this build is already on it. Saving a file does not push anything. You publish a release, and the TV downloads it over the internet.

Install this version once the way you do now: `./quiet run` from a computer on that TV's Wi-Fi, or sideload `dist/quiet-home.apk`. The first time an update is waiting, the home screen can ask you to press OK so Quiet is allowed to install updates. That switch is once per TV. After it is on, a later release installs when the home screen comes up. Quiet shows "Updating" with a progress bar while it downloads and installs, and the remote waits, except volume. It does not wait for the clock to be alone. Android 12 and newer do that without another button. Older TVs show the system "Update Quiet?" screen; press OK on the remote. The dock and other settings stay, because the new APK is signed with the same key.

To send a build to every TV:

1. Raise `versionName` and `versionCode` in `app/build.gradle.kts`. TVs ignore a release whose code is not higher. Use a minor version for a new feature, a patch for a small change, and a major version for a breaking change.
2. Commit that change and push it to `main`.

That push builds Quiet, tags `v` plus the version name (for example `v1.15.0`), and publishes the release. A later push that leaves the version unchanged still builds, and leaves the existing release in place. If the version name is new but `versionCode` is not higher than the current release, the publish step fails.

From this computer, the same upload is:

```sh
./quiet publish
```

Install the GitHub CLI once if that command says it is missing: `brew install gh`, then `gh auth login`.

The release puts `version.json` and `quiet-home.apk` at `https://github.com/LeadingTrendTechnologies/quiet-tv/releases/latest/download/`. Quiet checks that address when the home screen comes up, then about once a day while it stays open.

Python checks, with no TV required:

```sh
python3 -m unittest tests.test_tvtool
```

The clock and wallpaper timing use [Inter](https://rsms.me/inter/), under the SIL Open Font License. The license is in `third_party/inter/LICENSE.txt`.
# quiet-tv
# quiet-tv
