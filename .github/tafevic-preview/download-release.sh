#!/usr/bin/env bash
set -euo pipefail

: "${PAT:?onCourse plugin release credentials are required}"
mkdir -p artifacts/unpack
curl --fail --silent --show-error --location --retry 2 \
  https://github.com/ishgroup/oncourse/releases/download/v124.2.2/onCourseServer-124.2.2.tgz \
  | tar -xz --strip-components=1 -C artifacts/unpack
test -f artifacts/unpack/lib/onCourseServer.jar

plugin_repo="https://api.github.com/repos/ishgroup/oncourse-secret/releases"
release_json=$(curl --fail --silent --show-error --location --retry 2 \
  -H "Accept: application/vnd.github+json" -H "Authorization: Bearer $PAT" \
  "$plugin_repo/tags/v1.103.0")

mkdir -p artifacts/unpack/plugins
for plugin in cloud-assess myob replication service-nsw tcsi xero; do
  filename="$plugin-1.103.0.jar"
  asset_id=$(jq -er --arg name "$filename" '.assets[] | select(.name == $name) | .id' <<< "$release_json")
  curl --fail --silent --show-error --location --retry 2 \
    -H "Accept: application/octet-stream" -H "Authorization: Bearer $PAT" \
    "$plugin_repo/assets/$asset_id" --output "artifacts/unpack/plugins/$filename"
done
