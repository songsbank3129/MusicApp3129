Muzi • Android + Windows

Use a new billing-enabled project in Google Cloud with permission to deploy Cloud Run, create service accounts, enable APIs and manage IAM. Google may require granting Cloud Run Builder to the project's build identity. Hosting and bandwidth can cost money. Drive has download quotas.

Open https://shell.cloud.google.com and upload MuziLive.zip using the Cloud Shell menu. In the terminal run

unzip MuziLive.zip
bash MuziLive/setup.sh

Enter your Google Cloud project ID. When prompted share the selected Drive folder as Viewer with the displayed muzi-reader email. Keep general access Restricted. Only place audio licensed for public distribution directly inside that folder. Keep downloads enabled. Subfolders are excluded. The script checks the private server before offering public access. All direct audio including future additions will be accessible and downloadable by anyone once public.

After publishing, send the printed URL to listeners. Open in Edge or Chrome on Windows or Android. The Windows HTML download also accepts this URL under Connect Muzi server. In the existing Muzi Android APK tap the gear, paste that same HTTPS URL and save. Tap the track count to refresh. To stop new Drive requests remove the reader's Viewer access. Delete the Cloud Run service and generated build artifacts when no longer required to avoid ongoing costs.
