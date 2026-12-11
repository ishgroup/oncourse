# Dev Docker (Angel)

Source build for `ish-dev`. MariaDB is a separate compose stack. Root release `Dockerfile` unchanged.

## Quick start

```bash
docker network create ish-nonprod-net
cd docker/dev
cp .env.example .env
cp config/onCourse.yml.example config/onCourse.yml
./nginx/generate-self-signed.sh
docker compose -f docker-compose.mariadb.yml --env-file .env up -d
docker compose -f docker-compose.oncourse.yml --env-file .env up -d --build
```

```bash
# image only (repo root)
docker build -f docker/dev/Dockerfile -t angel:dev .
```

Plugins (optional):

```bash
DOCKER_BUILDKIT=1 docker build -f docker/dev/Dockerfile \
  --secret id=oncourse_secret_pat,env=ONCOURSE_SECRET_PAT \
  --build-arg PLUGINS_VERSION=1.100.1 \
  -t angel:dev .
```

Expose only 80/443. Keep secrets in `.env` / `onCourse.yml` (gitignored).
