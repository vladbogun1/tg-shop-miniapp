#!/usr/bin/env bash
# Bucket of the supply reader's pictures (Э6 of the built-in AI): create it and put a 180-day lifetime rule (backstop) on it.
# The app creates the bucket itself at start (MinioAiFileObjects.ensureBucket) and deletes expired files every night
# (AiFileJobs); this script adds the second line of defence — MinIO removes anything older than 180 days on its own (the app keeps 90 days after a supply is accepted, and longer while its draft is open) —
# and makes sure the bucket is private. Run it ONCE per server at release; it is idempotent. NOT run by CI.
#
#   S3_ACCESS_KEY=... S3_SECRET_KEY=... ./infra/ai-files-bucket.sh [bucket] [minio-endpoint]
# Defaults: bucket ai-files (env AI_FILES_BUCKET of the backend), endpoint http://localhost:9000.
# Needs the `mc` client (the image minio/mc from docker-compose.yml works: docker run --rm --network <net> --entrypoint sh ...).
set -euo pipefail

BUCKET="${1:-${AI_FILES_BUCKET:-ai-files}}"
ENDPOINT="${2:-${S3_ENDPOINT:-http://localhost:9000}}"
: "${S3_ACCESS_KEY:?set S3_ACCESS_KEY}"
: "${S3_SECRET_KEY:?set S3_SECRET_KEY}"

mc alias set aifiles "$ENDPOINT" "$S3_ACCESS_KEY" "$S3_SECRET_KEY" >/dev/null
mc mb --ignore-existing "aifiles/$BUCKET"
mc anonymous set none "aifiles/$BUCKET"
# 180 days > AiFile.KEEP (90) in the backend: the app is the clock, this rule only catches what it missed.
# `rule add` always makes a NEW rule (random id) and the shortest one wins, so existing rules are edited, not added to.
ids=$(mc ilm rule ls --json "aifiles/$BUCKET" 2>/dev/null | grep -o '"ID":"[^"]*"' | cut -d'"' -f4 || true)
if [ -z "$ids" ]; then
  mc ilm rule add --expire-days 180 "aifiles/$BUCKET"
else
  for id in $ids; do mc ilm rule edit --id "$id" --expire-days 180 "aifiles/$BUCKET"; done
fi
mc ilm rule ls "aifiles/$BUCKET"
echo "ok: $BUCKET is private, objects expire after 180 days"
