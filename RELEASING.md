# Releasing PocketPacket

## One time: make a signing key

Android only installs updates signed with the same key as the version already on the phone, so
make one key and keep it safe forever. **Back it up**: if it's lost, people will have to uninstall
PocketPacket (and lose their settings and mail) to install a new version.

```
mkdir -p ~/keys
keytool -genkeypair -v -keystore ~/keys/pocketpacket-release.jks -alias pocketpacket \
        -keyalg RSA -keysize 4096 -validity 36500
```

Then create `keystore.properties` in the project folder (it's in .gitignore; never commit it):

```
storeFile=/home/YOU/keys/pocketpacket-release.jks
storePassword=the store password
keyAlias=pocketpacket
keyPassword=the key password
```

## Each release

1. Bump `versionCode` (always up by 1) and `versionName` in `app/build.gradle`.
2. Add the changes to `CHANGELOG.md`.
3. Refresh the gateway list the app carries, then run the tests (see README):
   ```
   java -cp build MakeGateways
   java -cp build MakeNodes
   ```
   MakeNodes prints what it kept and left out. Look over `git diff app/src/main/assets/nodes.txt` before
   committing. Phones get the new node list as soon as it's pushed to `main`, with no app release needed.
4. Build and check the signed APK:
   ```
   ./gradlew assembleRelease
   ~/Android/Sdk/build-tools/*/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   cp app/build/outputs/apk/release/app-release.apk PocketPacket-1.0.apk
   ```
5. Commit, tag and publish:
   ```
   git add -A && git commit -m "PocketPacket 1.0"
   git tag v1.0 && git push && git push --tags
   gh release create v1.0 PocketPacket-1.0.apk --title "PocketPacket 1.0" --notes-file CHANGELOG.md
   ```
   (Or on github.com: Releases, Draft a new release, pick the tag, attach the APK.)

## Note on debug builds

A phone with a debug build (installed with `assembleDebug`) can't update to a release build, or
the other way round, because they're signed with different keys. Uninstall first when switching.
