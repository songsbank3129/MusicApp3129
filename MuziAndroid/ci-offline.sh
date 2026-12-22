#!/usr/bin/env bash
# Obtain externally signed artifacts for a draft bound to this exact commit.
# The operator can attach the files or provide temporary Git blob IDs in draft notes.
set -euo pipefail
meta="$RUNNER_TEMP/release.json"
gh api "repos/$GITHUB_REPOSITORY/releases?per_page=100" |
  jq -e --arg tag "$RELEASE_TAG" --arg sha "$GITHUB_SHA" \
    '.[] | select(.tag_name == $tag and .target_commitish == $sha)' > "$meta"
notes="$RUNNER_TEMP/offline-notes"
jq -r .body "$meta" | tr -d '\r' > "$notes"
grep -Fxq 'Android package: com.songsbank.muzi' "$notes"
code=$(sed -nE 's/^Android versionCode: ([0-9]+)$/\1/p' "$notes")
[[ "$code" =~ ^[1-9][0-9]{0,9}$ ]]
echo "VERSION_CODE=$code" >> "$GITHUB_ENV"

fetch_signed() {
  local name=$1 variant=$2 id blob
  id=$(jq -r --arg name "$name" '.assets[] | select(.name == $name) | .id' "$meta")
  if [[ "$id" =~ ^[0-9]+$ ]]; then
    gh api "repos/$GITHUB_REPOSITORY/releases/assets/$id" -H 'Accept: application/octet-stream' > "$name"
  else
    jq -e '.draft == true' "$meta" > /dev/null
    blob=$(awk -v label="$variant" '$1 == "<!--" && $2 == label && $4 == "-->" {print $3}' "$notes")
    [[ "$blob" =~ ^[0-9a-f]{40}$ ]]
    gh api "repos/$GITHUB_REPOSITORY/git/blobs/$blob" --jq .content | base64 -d > "$name"
    [[ "$(git hash-object "$name")" == "$blob" ]]
    touch "$RUNNER_TEMP/$name.upload"
  fi
}

fetch_signed Muzi.apk native-apk
if grep -q '^<!-- studio-apk ' "$notes"; then
  studio="Muzi-$RELEASE_TAG.apk"
  fetch_signed "$studio" studio-apk
  tools="$ANDROID_HOME/build-tools/35.0.0"
  "$tools/apksigner" verify --print-certs "$studio" > "$RUNNER_TEMP/studio-certs"
  signer=$(sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' "$RUNNER_TEMP/studio-certs")
  [[ "$signer" == d91bd91d03537dde69e90f77934a76b94836b244248e814cda99cd86e61c361c ]]
  "$tools/aapt" dump badging "$studio" > "$RUNNER_TEMP/studio-badging"
  grep -F "package: name='com.songsbank.muzistudio' versionCode='$code' versionName='$VERSION_NAME'" "$RUNNER_TEMP/studio-badging"
fi
