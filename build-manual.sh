#!/bin/bash
# Manual APK build for Muse Auto Call (Gradle does not work in this sandbox).
# Usage: KEYSTORE_PASS=<debug keystore password> ./build-manual.sh
#   (run from the project folder)
# Output: muse-auto-call.apk in the project folder, signed with debug.keystore.
set -euo pipefail

# The keystore password comes from the environment, never inline, so
# this script is safe to share.
if [ -z "${KEYSTORE_PASS:-}" ]; then
  echo "KEYSTORE_PASS is not set. Export it first, then run the build." >&2
  exit 1
fi

export JAVA_HOME="$HOME/jdk-17"
export PATH="$JAVA_HOME/bin:$HOME/Android/sdk/build-tools/34.0.0:$PATH"

SDK="$HOME/Android/sdk"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AAPT2="$SDK/build-tools/34.0.0/aapt2"
# R8 (v1.15) replaces d8: it dexes AND obfuscates (renames private
# methods/fields, strips debug info) in one step. The keep rules are
# in proguard-rules.pro. R8 has no main-class manifest, so it runs
# via its main class on the classpath.
R8_JAR="$SDK/cmdline-tools/latest/lib/r8.jar"
ZIPALIGN="$SDK/build-tools/34.0.0/zipalign"
APKSIGNER="$SDK/build-tools/34.0.0/apksigner"

VC=$(grep -oP 'versionCode \K[0-9]+' app/build.gradle)
VN=$(grep -oP "versionName '\K[^']+" app/build.gradle)
echo "Building versionCode $VC / versionName $VN"

rm -rf build/manual
mkdir -p build/manual/gen build/manual/classes build/manual/dex

# 1. Compile resources
"$AAPT2" compile --dir app/src/main/res -o build/manual/res.zip

# 2. Temp manifest: the project manifest is namespace-only (Gradle),
# so add package + versions here for the manual link.
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.pascal.museautocall" android:versionCode="'"$VC"'" android:versionName="'"$VN"'">|' \
  app/src/main/AndroidManifest.xml > build/manual/AndroidManifest.xml

# 3. Link resources + manifest (min/target SDK set here, not in the manifest)
"$AAPT2" link -o build/manual/app-unsigned.apk \
  --manifest build/manual/AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  --java build/manual/gen \
  --min-sdk-version 26 --target-sdk-version 34 \
  build/manual/res.zip --auto-add-overlay

# 4. Compile Java (R.java from the link step + the sources)
# Source level 17 matches app/build.gradle (JavaVersion.VERSION_17).
javac -source 17 -target 17 -nowarn \
  -cp "$ANDROID_JAR" -d build/manual/classes \
  build/manual/gen/com/pascal/museautocall/R.java \
  app/src/main/java/com/pascal/museautocall/MainActivity.java \
  app/src/main/java/com/pascal/museautocall/MuseCallService.java \
  app/src/main/java/com/pascal/museautocall/MuseCallRedirectionService.java \
  app/src/main/java/com/pascal/museautocall/AutoCallWidgetProvider.java \
  app/src/main/java/com/pascal/museautocall/ConsentManager.java \
  app/src/main/java/com/pascal/museautocall/SafetyConsentActivity.java app/src/main/java/com/pascal/museautocall/ScheduleReceiver.java \
  app/src/main/java/com/pascal/museautocall/ScheduleReceiver.java

# 5. Dex + obfuscate with R8 (v1.15). --release strips debug info
# and renames private members per proguard-rules.pro; the two app
# class names and the framework lifecycle methods are kept (the
# manifest and the system reference them by name). The mapping file
# records what was renamed - keep it in the project folder only,
# never ship it (it maps obfuscated names back to the originals).
java -cp "$R8_JAR" com.android.tools.r8.R8 \
  --release --dex --min-api 26 \
  --lib "$ANDROID_JAR" --lib "$JAVA_HOME" \
  --pg-conf proguard-rules.pro \
  --pg-map-output build/manual/mapping.txt \
  --output build/manual/dex \
  build/manual/classes/com/pascal/museautocall/*.class

# 6. Add classes.dex to the APK
(cd build/manual/dex && jar uf ../app-unsigned.apk classes.dex)

# 7. Align + sign with the project keystore (same key as v1.0, so this
# installs as an update over the existing app)
"$ZIPALIGN" -f 4 build/manual/app-unsigned.apk build/manual/app-aligned.apk
"$APKSIGNER" sign --ks debug.keystore --ks-pass "pass:$KEYSTORE_PASS" \
  --key-pass "pass:$KEYSTORE_PASS" --out muse-auto-call.apk build/manual/app-aligned.apk

# 8. Verify
"$APKSIGNER" verify --verbose muse-auto-call.apk
"$AAPT2" dump badging muse-auto-call.apk | grep -E "package:|sdkVersion|targetSdkVersion"
ls -l muse-auto-call.apk
