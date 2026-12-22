#!/bin/bash
set -euo pipefail
B=${TOOLS:-$ANDROID_HOME/build-tools/35.0.0}
A=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
D=$(mktemp -d)
trap 'rm -rf -- "$D"' EXIT
mkdir "$D/classes"
VERSION_CODE=${VERSION_CODE:-1}
VERSION_NAME=${VERSION_NAME:-0.1}
if ! [[ "$VERSION_CODE" =~ ^[1-9][0-9]{0,9}$ && "$VERSION_CODE" -le 2100000000 &&
        "$VERSION_NAME" =~ ^[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}$ ]]; then
 echo "Invalid VERSION_CODE or VERSION_NAME" >&2
 exit 1
fi
sed -E "s/android:versionCode=\"[^\"]*\"/android:versionCode=\"$VERSION_CODE\"/; s/android:versionName=\"[^\"]*\"/android:versionName=\"$VERSION_NAME\"/" AndroidManifest.xml > "$D/AndroidManifest.xml"
sources=("$D/Main.java" PlaybackService.java LaunchIntro.java AppUpdater.java ReleaseInfo.java InstallReceiver.java)
# Restrict the value interpolated into Java source. Main checks the parsed URI.
server_pattern='^https://(\[[0-9A-Fa-f:.]+\]|[A-Za-z0-9.-]+)(:[0-9]{1,5})?(/[A-Za-z0-9._~%/+@:=,;-]*)?$'
[[ -z "${SERVER:-}" || "$SERVER" =~ $server_pattern ]]
sed "/String DEFAULT_SERVER=/s|DEFAULT_URL|${SERVER:-}|" Main.java > "$D/Main.java"
if [[ -n "${ECJ:-}" ]]; then
 java -jar "$ECJ" -proc:none -1.8 -classpath "$A" -d "$D/classes" "${sources[@]}"
else
 javac -encoding UTF-8 --release 8 -classpath "$A" -d "$D/classes" "${sources[@]}"
fi
"$B/d8" --min-api 26 --lib "$A" --output "$D" "$D"/classes/com/songsbank/muzi/*.class
if [[ "${1:-}" == --check ]]; then
 "$B/aapt" package -m -M "$D/AndroidManifest.xml" -S res -I "$A" -J "$D"
 echo "Verified Java, DEX and Android resources for $VERSION_NAME ($VERSION_CODE)"
 exit 0
fi
"$B/aapt" package -f -M "$D/AndroidManifest.xml" -S res -A assets -I "$A" -F "$D/app.apk" -0 mp3
(cd "$D"; zip -q app.apk classes.dex)
"$B/zipalign" -f 4 "$D/app.apk" "$D/aligned.apk"
if [[ -z "${KEYSTORE:-}" ]]; then
 if [[ "${GITHUB_ACTIONS:-}" == true ]]; then echo "CI requires KEYSTORE" >&2; exit 1; fi
 KEYSTORE="$D/test.jks"
 SIGN_PASS=$(openssl rand -hex 24)
 export SIGN_PASS
 keytool -genkeypair -noprompt -alias test -keystore "$KEYSTORE" -keyalg RSA -keysize 2048 -validity 3650 -dname CN=MuziTest -storepass:env SIGN_PASS -keypass:env SIGN_PASS
fi
"$B/apksigner" sign --ks "$KEYSTORE" --ks-pass env:SIGN_PASS --out Muzi.apk "$D/aligned.apk"
"$B/apksigner" verify Muzi.apk
