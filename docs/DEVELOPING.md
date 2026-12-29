[← Glassio Yahsun](../README.md)

# Developing

## Build
```sh
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
```

To release: bump `versionCode` / `versionName` in `app/build.gradle.kts`, add the version's section at the top of
[CHANGELOG.md](../CHANGELOG.md), commit and push, then run `tools/release.sh` (needs the GitHub CLI, signed in). Releases are
signed with Glassio Yahsun's release key, set in `local.properties` (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`; never committed); the script checks the APK's certificate. Without that
key a release build is signed with the debug key, which installs fine but can't update a published release.

## Tools
- `tools/appletv_icons.py <out>` — builds the Apple TV icon library from Apple's public iTunes Search API (the tvOS
  home-screen icon of each app, 1280×768) and renders dark / white / clear looks. The icons belong to their owners and are
  not included in this repository.
- `TV=<tv-ip>:5555 tools/push_appletv_icons.sh <out>` — copies the library to the TV
  (`Android/data/com.glassioyahsun.tv/files/appletv/`).
- `tools/release.sh [--dry-run]` — builds the release APK and publishes it on GitHub with its CHANGELOG.md section as
  the release notes (it stops when the version has none). See [Build](#build).
- `TV=<tv-ip>:5555 tools/screencheck.py [out-dir]` — with Live TV open on a channel, walks its screens on the TV, checks
  each one drew and nothing crashed, and saves a sheet of them to look over (needs Pillow; changes nothing on the TV).
- `tools/framestats.py` — summarises `adb shell dumpsys gfxinfo com.glassioyahsun.tv framestats` per frame stage.

Terminal helpers (`adb shell am start -n com.glassioyahsun.tv/com.glasslauncher.tv.MainActivity …`): `--ez open_folder true`,
`--ei open_settings <tab>`, `--es icon_pack <pkg|none>`, `--es tile_style …`, `--es dock_style …`, `--ei blur <n>`,
`--es saver_mode aerial|slideshow|system`, `--ez start_saver true`, `--ez show_setup true` (the landing page as on a first run), `--es landing_test LIVE,HOME` (as if those checks had stopped working; `NONE` for none), `--es whats_new <version>`, `--es continue_mode first|mixed|off`, `--ez dump_settings true`.
