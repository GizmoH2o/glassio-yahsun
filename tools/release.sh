#!/usr/bin/env bash
# tools/release.sh [--dry-run] [--beta] : builds the release APK and publishes it on GitHub (GizmoH2o/glassio-yahsun) as
# v<versionName>, with that version's section of CHANGELOG.md as the release notes (the in-app update banner shows
# them). Stops when CHANGELOG.md has no section for the version, so every release says what changed.
#
# Before running: bump versionCode and versionName in app/build.gradle.kts, add "## <versionName> — <date>" at the top
# of CHANGELOG.md, commit and push. The APK is signed with Glassio Yahsun's release key (RELEASE_STORE_FILE and the rest
# in local.properties); the script checks the APK's certificate and stops when it's any other key. Keep the keystore
# and its password backed up: without them, the TVs that have Glassio Yahsun can't install another update over it.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO=GizmoH2o/glassio-yahsun
# The release key's certificate (SHA-256), public: every published APK must carry it.
RELEASE_CERT=99a1d555c070a447a4e5d5e592425024e15523bee73f3da2705be0883ae94dda
DRY=0; BETA=()
for a in "$@"; do
  [ "$a" = "--dry-run" ] && DRY=1
  [ "$a" = "--beta" ] && BETA=(--prerelease)     # a test build: only TVs with Beta updates on are offered it
done

VERSION=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
[ -n "$VERSION" ] || { echo "No versionName in app/build.gradle.kts" >&2; exit 1; }
TAG="v$VERSION"

NOTES=$(mktemp)
trap 'rm -f "$NOTES"' EXIT
# The lines after "## <version>" up to the next "## ".
awk -v v="$VERSION" '
  /^## / { if (on) exit; if ($2 == v) { on = 1; next } }
  on { print }
' CHANGELOG.md | sed -e '/./,$!d' > "$NOTES"
if ! grep -q '[^[:space:]]' "$NOTES"; then
  echo "CHANGELOG.md has no section for $VERSION: add \"## $VERSION — $(date +%F)\" with what changed." >&2
  exit 1
fi

if [ "$DRY" = 0 ]; then
  [ -z "$(git status --porcelain)" ] || { echo "Commit your changes first (git status isn't clean)." >&2; exit 1; }
  if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    echo "$TAG is already released: bump versionName first." >&2; exit 1
  fi
fi

# The tests first (the backup's lock): no release when one fails.
./gradlew testReleaseUnitTest assembleRelease
# The signing key: Glassio Yahsun's release key, not the debug one (a build without local.properties' key gets that).
SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties | sed -e 's#\\:#:#' -e 's#\\\\#/#g')}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
CERT=$(java -jar "$BT/lib/apksigner.jar" verify --print-certs app/build/outputs/apk/release/app-release.apk \
  | sed -n 's/^.*[Ss]igner.* certificate SHA-256 digest: //p' | sort -u)
if [ "$CERT" != "$RELEASE_CERT" ]; then
  echo "The APK isn't signed with Glassio Yahsun's release key (got ${CERT:-none}): check RELEASE_STORE_FILE in local.properties." >&2
  exit 1
fi
# The full guide's fast reader (rust/guide), for both kinds of processor: a computer without Rust builds without it.
for ABI in armeabi-v7a arm64-v8a; do
  if ! python -c "import sys, zipfile; sys.exit('lib/$ABI/libglassio_guide.so' not in zipfile.ZipFile(sys.argv[1]).namelist())" app/build/outputs/apk/release/app-release.apk; then
    echo "The APK has no guide reader for $ABI: install Rust with its Android targets, and the Android NDK." >&2
    exit 1
  fi
done
# On a real TV (TV=<ip>:5555): its main screens opened, no release when one crashes or doesn't come up.
if [ -n "${TV:-}" ]; then
  # The first Python that runs: on Windows python3 can be only the Microsoft Store's shortcut.
  PY=""; for p in python3 python; do "$p" -c "" >/dev/null 2>&1 && { PY=$p; break; }; done
  [ -n "$PY" ] || { echo "The TV check needs Python." >&2; exit 1; }
  "$PY" tools/smoke.py --tv "$TV" --install app/build/outputs/apk/release/app-release.apk
else
  echo "Not checked on a TV: TV=<ip>:5555 tools/release.sh does." >&2
fi
mkdir -p releases
APK="releases/GlassioYahsun-$VERSION.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"
# The same APK under one name in every release: .../releases/latest/download/GlassioYahsun.apk is always the newest
# (the link the Downloader code points to). The in-app updater takes the first APK of a release: either is this one.
LATEST="releases/GlassioYahsun.apk"
cp "$APK" "$LATEST"

echo "== $TAG notes =="; cat "$NOTES"; echo "== $APK ($(wc -c < "$APK") bytes) =="
[ "$DRY" = 1 ] && { echo "Dry run: nothing published."; exit 0; }

# Named yahsun/v… here, v… on GitHub: the original Glassio's tags, fetched from upstream, have the same version numbers.
git tag -a "yahsun/$TAG" -m "Glassio Yahsun $VERSION"
git push origin "refs/tags/yahsun/$TAG:refs/tags/$TAG"
gh release create "$TAG" "$APK" "$LATEST" --repo "$REPO" --title "Glassio Yahsun $VERSION" --notes-file "$NOTES" --verify-tag "${BETA[@]}"
