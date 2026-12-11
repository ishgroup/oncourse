# Dev Docker (Angel / onCourse)

Compose layout for the **Dev** EC2 (`ish-dev`) on the `ish-nonprod` VPC.  
MariaDB is a **separate** stack so Willow can share the same DB host later.

The root `Dockerfile` (release tarball → ECR) is unchanged. This tree builds from **source**.

## Layout

| File | Purpose |
|---|---|
| `Dockerfile` | Multi-stage Gradle build → runtime image |
| `docker-compose.mariadb.yml` | Standalone MariaDB 10.11 |
| `docker-compose.oncourse.yml` | nginx (80/443) + onCourse + Mailpit |
| `config/onCourse.yml.example` | Template — copy to `onCourse.yml` |
| `.env.example` | Template — copy to `.env` |

## Quick start

```bash
# once
docker network create ish-nonprod-net

cd docker/dev
cp .env.example .env
cp config/onCourse.yml.example config/onCourse.yml
# edit .env and onCourse.yml (DB password must match)

./nginx/generate-self-signed.sh   # PoC TLS; replace with real certs later

docker compose -f docker-compose.mariadb.yml --env-file .env up -d
docker compose -f docker-compose.oncourse.yml --env-file .env up -d --build
```

- App: https://localhost (self-signed warning expected)  
- Mailpit: https://localhost/mailpit/

## Build image only

From repo root:

```bash
docker build -f docker/dev/Dockerfile -t angel:dev .
```

## Optional commercial plugins

Default compose build skips plugins. To include them (needs `ONCOURSE_SECRET_PAT`):

```bash
DOCKER_BUILDKIT=1 docker build -f docker/dev/Dockerfile \
  --secret id=oncourse_secret_pat,env=ONCOURSE_SECRET_PAT \
  --build-arg PLUGINS_VERSION=1.100.1 \
  -t angel:dev .
```

## Notes

- Public ports should be **80/443 only** (nginx). Do not publish 8182/11080 on the host SG.
- Secrets stay in `.env` / `onCourse.yml` (gitignored) or later Secrets Manager / GitHub Environments.
- Root `Dockerfile` (release → ECR) is untouched.
