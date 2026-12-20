# Muzi for Android 8+
Install Muzi.apk to try two built-in instrumental clips. Use the gear to set the HTTPS server origin. Clear it to return to demo mode. Tap the library count to refresh. Tap the heart during playback to save a favorite locally. Playback is activity-based and can stop when Android closes the app.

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

Check /songs on the returned URL. Enter just the HTTPS origin in the gear menu. Verify playback and seeking on a device. Remove folder access to stop new streams.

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
