# Muzi for Android 8+
Install Muzi.apk to try two built-in instrumental clips. Use the gear to set the HTTPS server origin. Clear it to return to demo mode. Tap the library count to refresh. Tap the heart during playback to save a favorite locally. Playback runs in a foreground service. Use the notification or lock screen to pause, resume or skip songs. Stop playback from the expanded notification.

## Owner setup
Use a dedicated My Drive folder in OWNER_EMAIL. Put only audio you may publicly distribute directly inside it. No nested folders or shortcuts. Keep Drive sharing restricted. Every listener can copy the audio once you publish the API. Drive quotas can interrupt playback. For scale use licensed media storage and a CDN with rate limits. Cloud hosting and bandwidth may cost money.

With Google Cloud CLI authenticated to a billing-enabled project, run from this directory after replacing the two placeholders. Use separate identities to avoid storing keys. Your account needs Cloud Run deployment, service account creation, service usage and IAM permissions. Grant the build identity Cloud Run Builder if required by the project.

```bash
PROJECT=your-project-id
FOLDER=your-folder-id
gcloud config set project "$PROJECT"
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com drive.googleapis.com iamcredentials.googleapis.com iam.googleapis.com
gcloud iam service-accounts create muzi-api
gcloud iam service-accounts create muzi-reader
API=muzi-api@$PROJECT.iam.gserviceaccount.com
READER=muzi-reader@$PROJECT.iam.gserviceaccount.com
gcloud iam service-accounts add-iam-policy-binding "$READER" --member="serviceAccount:$API" --role=roles/iam.serviceAccountTokenCreator
echo "$READER"
```

Share only the music folder as Viewer with the printed reader email. Leave downloads enabled. The folder ID is the part after /folders/ before any question mark. The following command makes the API public. Run only when ready to publish.

```bash
gcloud run deploy muzi --source server --region asia-south1 --service-account "$API" --set-env-vars "FOLDER_ID=$FOLDER,DRIVE_READER=$READER" --allow-unauthenticated --max-instances 2 --timeout 900
```

Check /songs on the returned URL. Enter the HTTPS base URL in the gear menu. Optional ports and path prefixes are supported. Verify playback and seeking on a device. Remove folder access to stop new streams.

## Build for listeners
Use Linux with Android SDK platform 35, build-tools 35.0.0, JDK 17, zip and ANDROID_HOME. Set SERVER to the Cloud Run origin without trailing slash so listeners need no setup. For distribution create and securely back up a dedicated signing keystore with a single key and matching key and store passwords. Never commit it. The demo uses an ephemeral test key and must be uninstalled before installing a differently signed build.

```bash
export SERVER=https://your-service.run.app
export KEYSTORE=/secure/path/release.jks
read -rs SIGN_PASS
export SIGN_PASS
bash build.sh
unset SIGN_PASS
```

Output is Muzi.apk. Omitting KEYSTORE generates a temporary test key. For mocked server checks install server/requirements.txt into a virtual environment and run python server/test_server.py.

## Automated native releases

In the repository, open **Settings → Secrets and variables → Actions**. Configure the following before enabling the workflow on trusted branches and tags.

| Name | Where | Value |
| --- | --- | --- |
| `KEYSTORE_BASE64` | Required secret | Single-line base64 of the original signing keystore for `com.songsbank.muzi`. Use a single private key. Keep an offline backup. |
| `SIGN_PASS` | Required secret | Password shared by the keystore and its key. |
| `SERVER` | Optional variable or secret | HTTPS server base URL, including an optional port or path. Variables take precedence. Omit for demo playback. This value is embedded in the APK and must contain no credentials. |

The workflow needs permission for its GitHub token to write repository contents. Limit access to branches, tags and manual runs that can use signing secrets. Use unique release tags across both Android projects. Public GitHub releases must be readable without a token for in-app downloads.

- A push to `main` affecting `MuziAndroid/**`, a tag matching `v*`, or **Actions → Build native Muzi APK → Run workflow** starts the build workflow. A tag supplies the version without its initial `v`. Manual runs on branches may set `version_name`. The default is `0.1.<run_number>`. The version code is the workflow run number plus 290. The original manifest code is 1. Keep this counter above all previously distributed native codes if the workflow is replaced.
- When both signing secrets are available, CI generates demo tracks with NumPy and ffmpeg, signs using a temporary key file, verifies the package and versions, uploads the APK artifact and attaches `Muzi.apk` to the latest GitHub release. CI removes the temporary key even after failure. A rerun uses the same code. Start a new run for an upgrade. Existing tags can be updated only for a native release and only if release settings allow overwrites. Use fresh tags for immutable releases.
- Without both secrets, branch runs are compile checks only. For an offline release, build from the exact commit with the existing release key and a higher version code. Stage a GitHub draft targeting the full commit SHA before pushing its tag. Attach `Muzi.apk` and put `Android package: com.songsbank.muzi` and `Android versionCode: <integer>` on separate lines in its notes. The tag job compiles the source, validates the staged APK signature against the pinned public certificate, checks the manifest and archives it. The operator publishes that draft after verification. Never upload a private key in release assets.
- If the release upload host is unavailable, stage each signed APK as an uncommitted Git blob via the GitHub REST API. Include `<!-- native-apk <blob-id> -->` and optionally `<!-- studio-apk <blob-id> -->` on separate draft lines. The tag job verifies each signing certificate, package, version and blob ID before attaching missing files to the draft. Both APKs must have the same version code in this mode. Remove the staging lines before publication.
- A paired release may also include `Muzi-v<version>.apk` signed separately for existing Studio users. Both apps select their own asset by name. Launching from the home screen shows an animated Muzi signature. The chime respects silent mode, Do Not Disturb and active music.
- The Studio publisher uses package `com.songsbank.muzistudio`. It cannot upgrade this native app or vice versa. GitHub has one latest release per repository. When Studio is latest, the native checker skips that release. The next native release becomes discoverable when published as latest.
- For a local check use `VERSION_CODE=2 VERSION_NAME=0.1.1 bash build.sh --check` from this directory with JDK 17 and SDK 35. This compiles to DEX and validates Android resources without creating a signing key or APK. For local packaging, first run `mkdir -p assets` and `python synth.py` in a clean build copy with NumPy and ffmpeg. Export the same version variables before `bash build.sh`. The script edits a temporary copy of the manifest.

## Installing updates inside Muzi

The first installation of a build containing the updater is manual. Open Muzi or choose **⚙ → Check for updates**. Muzi checks GitHub's latest release, compares the native version code in its notes, and falls back to numeric version names for compatible unmarked releases. Preserve the workflow's package and version lines.

Tap **Update**. If prompted, allow installs from Muzi in Android settings and return. Muzi follows HTTPS GitHub redirects and streams into an Android installation session with progress. It verifies the size and any supplied SHA-256 digest. Android checks package identity and signing compatibility and asks you to confirm. Cancelling before commit abandons the session. No browser or file manager is needed. If the signing key differs, obtain a build signed with the original key to keep the existing app data.

Before distributing, test a lower and higher native build signed with the same key on Android 8 and Android 15. Check denied permission, cancellation, interrupted downloads, unchanged versions and a conflicting signature. Store distribution may restrict the install-packages permission.
