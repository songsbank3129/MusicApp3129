#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
folder=YOUR_FOLDER_ID
read -rp "Google Cloud project ID (billing required): " project
[[ "$project" =~ ^[a-z][a-z0-9-]{4,28}[a-z0-9]$ ]] || exit 1
export CLOUDSDK_CORE_PROJECT="$project"
region=asia-south1
service=muzi-${folder:0:6}
service=${service,,}
api=muzi-api@$project.iam.gserviceaccount.com
reader=muzi-reader@$project.iam.gserviceaccount.com
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com drive.googleapis.com iamcredentials.googleapis.com iam.googleapis.com
for account in muzi-api muzi-reader; do
 gcloud iam service-accounts describe "$account@$project.iam.gserviceaccount.com" >/dev/null 2>&1 || gcloud iam service-accounts create "$account"
done
gcloud iam service-accounts add-iam-policy-binding "$reader" --member="serviceAccount:$api" --role=roles/iam.serviceAccountTokenCreator
echo "Share only https://drive.google.com/drive/folders/$folder as Viewer with $reader"
read -rp "Keep general access Restricted. After sharing press Enter. "
gcloud run deploy "$service" --source server --region "$region" --service-account "$api" --set-env-vars "FOLDER_ID=$folder,DRIVE_READER=$reader" --no-allow-unauthenticated --max-instances 2 --timeout 900
url=$(gcloud run services describe "$service" --region "$region" --format='value(status.url)')
token=$(gcloud auth print-identity-token)
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
curl -fsS -H "Authorization: Bearer $token" "$url/songs" > "$tmp"
id=$(python3 -c 'import sys,json; songs=json.load(open(sys.argv[1]));assert songs,"No audio found";print(songs[0]["id"])' "$tmp")
curl -fsS -H "Authorization: Bearer $token" --range 0-1023 "$url/stream/$id" -o "$tmp"
test -s "$tmp"
echo "Private stream check passed. Public listeners can copy songs. Bandwidth can cost money."
read -rp "Type PUBLIC to publish all direct audio files you have rights to share: " confirm
[[ "$confirm" == PUBLIC ]] || exit 0
gcloud run services add-iam-policy-binding "$service" --region "$region" --member=allUsers --role=roles/run.invoker
curl --retry 5 --retry-all-errors -fsS "$url/songs" -o /dev/null
echo "Windows and Android web player: $url"
echo "Use the same URL in the Android app gear menu."
