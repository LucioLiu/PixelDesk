#!/bin/sh
set -eu
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
bt="$ANDROID_HOME/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
androidjar="$ANDROID_HOME/platforms/android-${ANDROID_API:-30}/android.jar"
mkdir -p build/classes build/dex
find build/classes build/dex -type f -delete
"$bt/aapt2" compile --dir android/res -o build/res.zip
"$bt/aapt2" link -I "$androidjar" --manifest android/AndroidManifest.xml -A android/assets -o build/base.apk build/res.zip
javac -encoding UTF-8 -source 8 -target 8 -classpath "$androidjar" -d build/classes android/src/home/desk/clock/*.java
"$bt/d8" --min-api 28 --lib "$androidjar" --output build/dex build/classes/home/desk/clock/*.class
cp build/base.apk build/app.apk
(cd build/dex && zip -q ../app.apk classes.dex)
"$bt/zipalign" -f 4 build/app.apk build/aligned.apk
key="${SIGNING_KEYSTORE:-build/local.jks}"
if [ ! -f "$key" ]; then
  [ "$key" = build/local.jks ] || exit 1
  keytool -genkeypair -alias local -keystore "$key" -storepass android -keypass android -keyalg RSA -validity 3650 -dname CN=PixelDeskLocal
fi
export PIXELDESK_STORE_PASS="${PIXELDESK_STORE_PASS:-android}"
"$bt/apksigner" sign --ks "$key" --ks-pass env:PIXELDESK_STORE_PASS --out build/PixelDesk.apk build/aligned.apk
