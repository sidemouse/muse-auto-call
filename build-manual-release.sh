#!/bin/bash
# Unsigned manual APK build for Muse Auto Call (Gradle does not work
# in this sandbox). Same pipeline as build-manual.sh, but it stops
# after zipalign and does NOT sign: Pascal signs the APK himself on
# his box with museautocall-release.jks (release keystore, Dec 6).
# Usage: ./build-manual-release.sh  (run from the project folder)
# Output: muse-auto-call-<version>-unsigned.apk in the project folder.
set -euo pipefail

export JAVA_HOME="$HOME/jdk-17"
export PATH="$JAVA_HOME/bin:$HOME/Android/sdk/build-tools/34.0.0:$PATH"

SDK="$HOME/Android/sdk"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AAPT2="$SDK/build-tools/34.0.0/aapt2"
R8_JAR="$SDK/cmdline-tools/latest/lib/r8.jar"
ZIPALIGN="$SDK/build-tools/34.0.0/zipalign"

VC=$(grep -oP 'versionCode \K[0-9]+' app/build.gradle)
VN=$(grep -oP "versionName '\K[^']+" app/build.gradle)
echo "Building UNSIGNED versionCode $VC / versionName $VN"

rm -rf build/manual-release
mkdir -p build/manual-release/gen build/manual-release/classes build/manual-release/dex

# 1. Compile resources
"$AAPT2" compile --dir app/src/main/res -o build/manual-release/res.zip

# 2. Temp manifest: the project manifest is namespace-only (Gradle),
# so add package + versions here for the manual link.
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.pascal.museautocall" android:versionCode="'"$VC"'" android:versionName="'"$VN"'">|' \
  app/src/main/AndroidManifest.xml > build/manual-release/AndroidManifest.xml

# 3. Link resources + manifest (min/target SDK set here, not in the manifest)
"$AAPT2" link -o build/manual-release/app-unsigned.apk \
  --manifest build/manual-release/AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  --java build/manual-release/gen \
  --min-sdk-version 26 --target-sdk-version 34 \
  build/manual-release/res.zip --auto-add-overlay

# 4. Compile Java (R.java from the link step + the sources)
# Source level 17 matches app/build.gradle (JavaVersion.VERSION_17).
javac -source 17 -target 17 -nowarn \
  -cp "$ANDROID_JAR" -d build/manual-release/classes \
  build/manual-release/gen/com/pascal/museautocall/R.java \
  app/src/main/java/com/pascal/museautocall/MainActivity.java \
  app/src/main/java/com/pascal/museautocall/MuseCallService.java \
  app/src/main/java/com/pascal/museautocall/MuseCallRedirectionService.java \
  app/src/main/java/com/pascal/museautocall/AutoCallWidgetProvider.java \
  app/src/main/java/com/pascal/museautocall/ConsentManager.java \
  app/src/main/java/com/pascal/museautocall/SafetyConsentActivity.java app/src/main/java/com/pascal/museautocall/ScheduleReceiver.java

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
  --pg-map-output build/manual-release/mapping.txt \
  --output build/manual-release/dex \
  build/manual-release/classes/com/pascal/museautocall/*.class

# 6. Add classes.dex to the APK
(cd build/manual-release/dex && jar uf ../app-unsigned.apk classes.dex)

# 7. Align only - NO signing. Pascal signs it himself.
"$ZIPALIGN" -f 4 build/manual-release/app-unsigned.apk build/manual-release/app-aligned.apk
cp build/manual-release/app-aligned.apk "muse-auto-call-$VN-unsigned.apk"
cp build/manual-release/mapping.txt "mapping-$VN.txt"

# 8. Verify (badging only - apksigner verify is expected to fail on
# an unsigned APK, so it is not run here).
"$AAPT2" dump badging "muse-auto-call-$VN-unsigned.apk" | grep -E "package:|sdkVersion|targetSdkVersion"
ls -l "muse-auto-call-$VN-unsigned.apk" "mapping-$VN.txt"
sha256sum "muse-auto-call-$VN-unsigned.apk"
