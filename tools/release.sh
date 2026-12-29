#!/usr/bin/env bash
# Build, sign-check and publish a PocketPacket release on GitHub.
# Before running: bump versionCode/versionName in app/build.gradle, add a "## X.Y.Z"
# section to CHANGELOG.md, and commit.
set -euo pipefail
cd "$(dirname "$0")/.."

KEY_SHA=8035b5f8217ab5b195b519774833f1bd8ccc82da6f1d1009234f0c28a5a14212
APKSIGNER=~/Android/Sdk/build-tools/36.0.0/apksigner

VER=$(grep -oP "versionName '\K[^']+" app/build.gradle)
TAG="v$VER"
NOTES=$(awk -v v="## $VER" '$0==v{f=1;next} /^## /{if(f)exit} f' CHANGELOG.md)

[ -s app/src/main/assets/nodes.txt ] || { echo "No node list - run: java -cp build MakeNodes"; exit 1; }
[ -n "$NOTES" ] || { echo "No '## $VER' section in CHANGELOG.md"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Uncommitted changes - commit them first"; git status --short; exit 1; }
if gh release view "$TAG" >/dev/null 2>&1; then echo "Release $TAG already exists"; exit 1; fi

echo "== Building PocketPacket $VER"
./gradlew clean assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
SHA=$("$APKSIGNER" verify --print-certs "$APK" | grep -oP 'SHA-256 digest: \K\S+' | head -1)
[ "$SHA" = "$KEY_SHA" ] || { echo "APK is NOT signed with the release key ($SHA)"; exit 1; }
echo "== Signature OK"

OUT=$(mktemp -d)/PocketPacket-$VER.apk
cp "$APK" "$OUT"

git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || git tag "$TAG"
git push
git push origin "$TAG"

gh release create "$TAG" "$OUT" --title "PocketPacket $VER" --notes "$NOTES" --latest
echo "== Published: https://github.com/BubsGarage/PocketPacket/releases/tag/$TAG"
