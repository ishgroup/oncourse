# syntax=docker/dockerfile:1.7
#
# Dev / nonprod image: build onCourse from THIS repo checkout (not a release tarball).
# Does not replace the root Dockerfile used by the release → ECR workflow.
#
# Build from repo root:
#   docker build -f docker/dev/Dockerfile -t angel:dev .
#
# Optional BuildKit secret for commercial plugins:
#   --secret id=oncourse_secret_pat,env=ONCOURSE_SECRET_PAT
#   --build-arg PLUGINS_VERSION=1.100.1

ARG PLUGINS_VERSION=

# ---------------------------------------------------------------------------
# 1. Build server distribution from source in the build context
# ---------------------------------------------------------------------------
FROM node:24.5.0-bookworm AS nodebin

FROM eclipse-temurin:11-jdk AS builder
# node-gradle 3.x needs a system Node (download defaults to false)
COPY --from=nodebin /usr/local /usr/local
RUN node -v && npm -v

WORKDIR /src/oncourse
COPY . .

ENV NODE_OPTIONS=--max-old-space-size=4096
RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew \
    && ./gradlew --no-daemon -x types:test -x server:test -x client-html:test server:distTar \
    && git rev-parse HEAD > /tmp/BUILD_COMMIT 2>/dev/null || echo "unknown" > /tmp/BUILD_COMMIT

RUN mkdir -p /out \
    && tar xzf "$(ls /src/oncourse/server/build/distributions/onCourseServer-*.tgz | head -n 1)" --strip-components=1 -C /out \
    && cp /tmp/BUILD_COMMIT /out/BUILD_COMMIT

# ---------------------------------------------------------------------------
# 2. Optional commercial plugins (same set as release ECR workflow)
# ---------------------------------------------------------------------------
FROM eclipse-temurin:11-jdk AS plugins
ARG PLUGINS_VERSION

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl jq ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /plugins

RUN --mount=type=secret,id=oncourse_secret_pat \
    set -eu; \
    if [ -z "${PLUGINS_VERSION}" ]; then \
        echo "PLUGINS_VERSION not set: building without commercial plugins"; \
        exit 0; \
    fi; \
    PAT="$(cat /run/secrets/oncourse_secret_pat)"; \
    REPO="ishgroup/oncourse-secret"; \
    TAG="v${PLUGINS_VERSION}"; \
    curl -sSfL -H "Authorization: Bearer ${PAT}" -H "Accept: application/vnd.github+json" \
        "https://api.github.com/repos/${REPO}/releases/tags/${TAG}" -o /tmp/release.json; \
    for p in cloud-assess myob replication service-nsw tcsi xero; do \
        f="${p}-${PLUGINS_VERSION}.jar"; \
        id="$(jq -r --arg n "$f" '.assets[]? | select(.name==$n) | .id' /tmp/release.json)"; \
        if [ -z "$id" ]; then echo "plugin asset not found: $f" >&2; exit 1; fi; \
        curl -sSfL -H "Authorization: Bearer ${PAT}" -H "Accept: application/octet-stream" \
            "https://api.github.com/repos/${REPO}/releases/assets/${id}" -o "/plugins/$f"; \
    done; \
    rm -f /tmp/release.json; \
    ls -l /plugins

# ---------------------------------------------------------------------------
# 3. Runtime
# ---------------------------------------------------------------------------
FROM eclipse-temurin:11-jdk

WORKDIR /app

RUN mkdir -p logs finance-export fonts plugins /usr/local/onCourseServer/fonts

COPY --from=builder /out/ /app/
COPY --from=plugins /plugins/ /app/plugins/
COPY --from=builder /src/oncourse/scripts-fonts/ /usr/local/onCourseServer/fonts/
COPY --from=builder /src/oncourse/scripts-fonts/ /app/fonts/

EXPOSE 8182

ENTRYPOINT ["/bin/sh", "-c", "\
  exec java \
    ${JAVA_OPTS:--Xms256m -Xmx1536m} \
    -server -Djava.awt.headless=true \
    -Duser.timezone=Australia/Sydney \
    -Dlog4j2.configurationFile=/app/logSetup.xml \
    -Dfile.encoding=UTF-8 \
    -Dsun.jnu.encoding=UTF-8 \
    -classpath lib/onCourseServer.jar:plugins/* \
    ish.oncourse.server.AngelServer HEADLESS=true"]
