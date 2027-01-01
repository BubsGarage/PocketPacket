#!/usr/bin/env bash
# Build, sign-check and publish a PocketPacket release on GitHub. Works on Linux and macOS.
# Before running: bump versionCode/versionName in app/build.gradle, add a "## X.Y.Z"
# section to CHANGELOG.md, and commit, on the main branch.
set -euo pipefail
cd "$(dirname "$0")/.."

REPO=BubsGarage/PocketPacket
KEY_SHA=8035b5f8217ab5b195b519774833f1bd8ccc82da6f1d1009234f0c28a5a14212
die() { echo "$*"; exit 1; }

VER=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle)
[ -n "$VER" ] || die "Can't find versionName in app/build.gradle"
TAG="v$VER"
NOTES=$(awk -v v="## $VER" '$0==v{f=1;next} /^## /{if(f)exit} f' CHANGELOG.md)

[ -s app/src/main/assets/nodes.txt ] || die "No node list - run: java -cp build MakeNodes"
[ -n "$NOTES" ] || die "No '## $VER' section in CHANGELOG.md"
BRANCH=$(git rev-parse --abbrev-ref HEAD)
[ "$BRANCH" = main ] || die "You're on branch '$BRANCH'. Releases go out from main"
[ -z "$(git status --porcelain)" ] || { git status --short; die "Uncommitted changes - commit them first"; }
[ -f keystore.properties ] || die "No keystore.properties here, so this computer can't sign a release. See RELEASING.md"
command -v gh >/dev/null || die "GitHub's gh tool isn't installed (Mac: brew install gh, then gh auth login)"
gh auth status >/dev/null 2>&1 || die "Not logged in to GitHub - run: gh auth login"
if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then die "Release $TAG already exists"; fi

# apksigner from the newest build tools: ~/Android/Sdk on Linux, ~/Library/Android/sdk on a Mac
APKSIGNER=""
for sdk in "${ANDROID_HOME:-}" "$HOME/Android/Sdk" "$HOME/Library/Android/sdk"; do
    [ -n "$sdk" ] && [ -z "$APKSIGNER" ] || continue
    for a in "$sdk"/build-tools/*/apksigner; do
        if [ -x "$a" ]; then APKSIGNER=$a; fi
    done
done
[ -n "$APKSIGNER" ] || die "Can't find apksigner in the Android SDK's build-tools"

echo "== Building PocketPacket $VER"
./gradlew clean assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || die "No signed APK came out of the build: check keystore.properties"
SHA=$("$APKSIGNER" verify --print-certs "$APK" | sed -n 's/.*certificate SHA-256 digest: *\([0-9a-fA-F]*\).*/\1/p' | head -1)
[ "$SHA" = "$KEY_SHA" ] || die "APK is NOT signed with the release key ($SHA)"
echo "== Signature OK"

OUT=$(mktemp -d)/PocketPacket-$VER.apk
cp "$APK" "$OUT"

git push origin main
git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || git tag "$TAG"
git push origin "$TAG"

gh release create "$TAG" "$OUT" --repo "$REPO" --title "PocketPacket $VER" --notes "$NOTES" --latest
echo "== Published: https://github.com/$REPO/releases/tag/$TAG"
