# Muzi contributor guide

## Repo architecture map

Paths are relative to this Git root.

| Variant | Entry points and data flow |
| --- | --- |
| Personal web OAuth + service worker | `Muzi/index.html` loads `Muzi/app.js` and links `Muzi/manifest.json`. `Muzi/sw.js` forwards same-scope media and byte-range requests to Drive using a short-lived token supplied by the controlling tab. Local songs use browser object URLs. See `Muzi/README.md`. |
| Native Android + Cloud Run | `MuziAndroid/AndroidManifest.xml` registers `MuziAndroid/Main.java` (library and controls) `MuziAndroid/LaunchIntro.java` (launch animation and sound) and `MuziAndroid/PlaybackService.java` (player, session, notification). `MuziAndroid/AppUpdater.java`, `MuziAndroid/ReleaseInfo.java` and `MuziAndroid/InstallReceiver.java` check the latest release, stream the APK and handle Android confirmation. `MuziAndroid/build.sh` packages `MuziAndroid/res/drawable/icon.xml` and demo tracks from `MuziAndroid/synth.py`. The Flask server in `MuziAndroid/server/main.py` exposes `/songs` and `/stream/<song>` using a Drive reader identity. See `MuziAndroid/server/Procfile`, `MuziAndroid/server/requirements.txt` and `MuziAndroid/README.md`. |
| Apps Script invite player | `Muzi-Setup.html` generates a standalone Code.gs and invite locally. Alternatively use one of `apps-script/DriveApp.gs` or `apps-script/OAuth.gs` with Script Properties. They embed the web player and validate the invite on the server. |
| Static HTML playlist | `Muzi-Playlist.html` saves a portable list of file links and plays Drive previews in an iframe. Listeners still need file access. |

Keep these distinct from `demo/index.html`, `MuziLive/server/main.py` and its Windows player in `MuziLive/server/static/index.html`, the folder player in `MuziFolder/player.html`, and the Render/Go implementation in `MuziCloud/host.go` and `MuziCloud/android/Main.java`. Release artifacts on the `muzi-android-releases` branch in `android-release/` have their own workflow.

## Build, run & test commands

- From `Muzi/` run `python3 -m http.server 8123 --bind 127.0.0.1`. Open `http://localhost:8123/` and register that exact OAuth origin. Run `node --check app.js && node --check sw.js`. Test local playback, reconnect, rapid skipping and OS media controls.
- The Android packaging command from `MuziAndroid/` is `bash build.sh`. It writes a signed APK and may generate a key. Reserve it for a human release build outside the working tree. Use SDK 35, build-tools 35.0.0, JDK 17, zip and ANDROID_HOME. On a clean build copy, create `assets/` and run `python synth.py` with NumPy and ffmpeg for demo tracks. For agent checks run `bash build.sh --check` from `MuziAndroid/` to compile all Java sources, run D8 and validate the manifest and resources without signing or packaging.
- From `MuziAndroid/` install `python -m pip install -r server/requirements.txt` in a virtual environment, then run `python server/test_server.py`. The mocks require no live Drive. Repeat from `MuziLive/` for that separate backend.
- Open `Muzi-Setup.html` locally with dummy values to check that code and invite agree. Test `Muzi-Playlist.html` separately. Do not publish a deployment as part of verification.

## Agent role boundaries

- **android-player** owns `MuziAndroid/` except `server/` and protected files. Preserve the package, platform API compatibility and server contract.
- **web-pwa** owns `Muzi/`, `Muzi-Setup.html` and `Muzi-Playlist.html`. Coordinate invite and token protocol changes with backend-server.
- **backend-server** owns `MuziAndroid/server/`, `MuziLive/server/`, `apps-script/` and the Apps Script server code embedded in the setup helper. Preserve folder checks, ranges and access boundaries.
- **qa-debugger** owns test cases, including both `server/test_server.py` files, and reproduction notes. Use temporary test fixtures and report failures to the relevant owner. Keep unrelated variants and releases out of scope.

## Hard security rules

- Never modify or commit `.env*`, `*.jks`, `*.keystore`, `*.b64`, `*.apk*`, `client_secret*.json`, `credentials*.json`, `token*.json` or `.clasprc.json`. Do not print secrets, access tokens, invite links or signing material in logs or test output.
- Keep credentials out of client code and source control. Store web access tokens in memory only. Never cache authenticated audio or send credentials to unrelated origins. Keep Drive folders restricted. Publishing the Cloud Run endpoints can expose playable music to anyone with the service URL.
- Use platform APIs and plain JavaScript. Add no external JS libraries, CDNs, AndroidX or support packages. Keep the existing Google Identity integration limited to OAuth.

## Native Android CI and update checks

- `.github/workflows/build-apk.yml` builds `com.songsbank.muzi` on main pushes affecting `MuziAndroid/**`, version tags and manual dispatch. It generates the demo assets. Keep the `android-release/` Studio workflow separate. Both publishers share the repository's latest release.
- Set GitHub Actions secrets `KEYSTORE_BASE64` (base64 of the original single-key signing keystore) and `SIGN_PASS` (matching store and key password). Set optional `SERVER` as an Actions variable or secret. The variable wins. The HTTPS base URL is readable inside the app. Never put a token in it.
- Only CI may decode production signing material into the runner's temporary directory. Preserve unconditional keystore cleanup, temporary manifest versioning and the artifact path `MuziAndroid/Muzi.apk`. Never commit generated output. Keep release package and version-code metadata in sync with the signed APK.
- If signing secrets are unavailable, branch builds check sources only. Tag builds verify the externally signed native APK on a draft targeting the exact commit. Follow `MuziAndroid/README.md` and keep the native signer pin and Studio asset naming intact.
- Run `actionlint .github/workflows/build-apk.yml` and `bash build.sh --check` for verification. Test on-device consent, cancellation, signature conflict and a successful same-key upgrade before rollout. Publishing a release requires explicit authorization.
