# syntax=docker/dockerfile:1
ARG DEPLOYED_ANGEL
FROM ${DEPLOYED_ANGEL} AS deployed

FROM python:3.12-alpine AS preview
ARG PREVIEW_BUILD_ID
COPY --from=deployed /app/lib/onCourseServer.jar /app-base.jar
COPY assets/ /preview-assets/
COPY overlay.py /overlay.py
RUN python /overlay.py /app-base.jar /preview-assets /app-preview.jar

FROM deployed
COPY --from=preview /app-preview.jar /app/lib/onCourseServer.jar
