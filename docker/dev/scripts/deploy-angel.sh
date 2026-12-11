#!/usr/bin/env bash
set -euo pipefail

IMAGE_URI="${1:?ECR image URI required}"
COMPOSE_DIR="${2:-/opt/ish-dev/oncourse/docker/dev}"
COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.oncourse.yml}"
ENV_FILE="${ENV_FILE:-.env}"
AWS_REGION="${AWS_REGION:-ap-southeast-2}"

if [[ ! -d "$COMPOSE_DIR" ]]; then
  echo "compose dir not found: $COMPOSE_DIR" >&2
  exit 1
fi
cd "$COMPOSE_DIR"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "missing $COMPOSE_DIR/$ENV_FILE" >&2
  exit 1
fi

ACCOUNT_ID="$(aws sts get-caller-identity --query Account --output text)"
REGISTRY="${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com"
aws ecr get-login-password --region "$AWS_REGION" \
  | docker login --username AWS --password-stdin "$REGISTRY"

if grep -q '^ANGEL_IMAGE=' "$ENV_FILE"; then
  tmp="$(mktemp)"
  sed "s|^ANGEL_IMAGE=.*|ANGEL_IMAGE=${IMAGE_URI}|" "$ENV_FILE" >"$tmp"
  mv "$tmp" "$ENV_FILE"
else
  printf '\nANGEL_IMAGE=%s\n' "$IMAGE_URI" >>"$ENV_FILE"
fi

echo "Deploying ANGEL_IMAGE=${IMAGE_URI}"
docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" pull oncourse
docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" up -d --no-build
docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" ps
echo "Deploy complete"
