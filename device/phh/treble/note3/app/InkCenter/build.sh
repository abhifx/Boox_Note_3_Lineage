#!/bin/sh
# Build Ink Center without Gradle, using the minimal Android SDK tools.
#
#   ./build.sh            -> ink-center.apk (signed with the test key)
#
# Tools: /opt/android-build/android-14 (aapt2, d8, zipalign, apksigner)
#        /opt/android-build/android-35/android.jar
#        /opt/einkui-keys (testkey.pk8, testkey.x509.pem)
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
SDK=${ANDROID_TOOLS:-/opt/android-build/android-14}
ANDROID_JAR=${ANDROID_JAR:-/opt/android-build/android-35/android.jar}
KEYS=${ANDROID_KEYS:-/opt/einkui-keys}
BUILD="$HERE/build"

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

"$SDK/aapt2" compile --dir "$HERE/res" -o "$BUILD/res.zip"
"$SDK/aapt2" link \
    -o "$BUILD/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$HERE/AndroidManifest.xml" \
    --java "$BUILD/gen" \
    "$BUILD/res.zip"

find "$HERE/src" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -source 8 -target 8 -Xlint:-options -nowarn \
    -classpath "$ANDROID_JAR" \
    -d "$BUILD/classes" \
    @"$BUILD/sources.txt"

"$SDK/d8" --min-api 28 --lib "$ANDROID_JAR" \
    --output "$BUILD/dex" \
    $(find "$BUILD/classes" -name '*.class')

( cd "$BUILD/dex" && "$SDK/aapt" add "$BUILD/base.apk" classes.dex >/dev/null )
"$SDK/zipalign" -f 4 "$BUILD/base.apk" "$BUILD/aligned.apk"
"$SDK/apksigner" sign \
    --key "$KEYS/testkey.pk8" \
    --cert "$KEYS/testkey.x509.pem" \
    --out "$HERE/ink-center.apk" \
    "$BUILD/aligned.apk"

echo "built $HERE/ink-center.apk"
