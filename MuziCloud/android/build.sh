#!/bin/bash
set -eu
B=${TOOLS:-$ANDROID_HOME/build-tools/35.0.0}
A=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
D=$(mktemp -d)
mkdir "$D/classes"
[[ -z "${SERVER:-}" || "$SERVER" =~ ^https://[a-zA-Z0-9.-]+$ ]]
sed "s|DEFAULT_URL|${SERVER:-}|" Main.java > "$D/Main.java"
if [[ -n "${ECJ:-}" ]]; then
 java -jar "$ECJ" -proc:none -1.8 -classpath "$A" -d "$D/classes" "$D/Main.java"
else
 javac -source 8 -target 8 -classpath "$A" -d "$D/classes" "$D/Main.java"
fi
"$B/d8" --min-api 26 --lib "$A" --output "$D" "$D"/classes/com/songsbank/muzi/*.class
"$B/aapt" package -f -M AndroidManifest.xml -S res -A assets -I "$A" -F "$D/app.apk" -0 mp3
(cd "$D"; zip -q app.apk classes.dex)
"$B/zipalign" -f 4 "$D/app.apk" "$D/aligned.apk"
if [[ -z "${KEYSTORE:-}" ]]; then
 KEYSTORE="$D/test.jks"
 keytool -genkeypair -alias test -keystore "$KEYSTORE" -keyalg RSA -validity 3650 -dname CN=MuziTest -storepass android
 export SIGN_PASS=android
fi
"$B/apksigner" sign --ks "$KEYSTORE" --ks-pass env:SIGN_PASS --out Muzi.apk "$D/aligned.apk"
"$B/apksigner" verify Muzi.apk
