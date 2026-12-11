#!/usr/bin/env bash
# PoC TLS until ACM / Let's Encrypt hostname is ready.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)/certs"
mkdir -p "$DIR"
if [[ -f "$DIR/fullchain.pem" && -f "$DIR/privkey.pem" ]]; then
  echo "certs already exist in $DIR"
  exit 0
fi
openssl req -x509 -nodes -newkey rsa:2048 -days 825 \
  -keyout "$DIR/privkey.pem" \
  -out "$DIR/fullchain.pem" \
  -subj "/CN=ish-dev/O=ISH/C=AU"
chmod 644 "$DIR/fullchain.pem"
chmod 600 "$DIR/privkey.pem"
echo "wrote self-signed cert to $DIR"
