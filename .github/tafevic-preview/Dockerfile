# syntax=docker/dockerfile:1
ARG DEPLOYED_JDK

FROM python:3.12-alpine AS preview
ARG PREVIEW_BUILD_ID
COPY artifacts/unpack/ /release/
COPY .github/tafevic-preview/assets/ /preview-assets/
COPY .github/tafevic-preview/overlay.py /overlay.py
RUN python /overlay.py /release/lib/onCourseServer.jar /preview-assets /app-preview.jar \
    && mv /app-preview.jar /release/lib/onCourseServer.jar

FROM ${DEPLOYED_JDK}
WORKDIR /app
RUN mkdir -p logs finance-export fonts /usr/local/onCourseServer/fonts
COPY scripts-fonts/* /usr/local/onCourseServer/fonts/
COPY scripts-fonts/* ./fonts/
COPY --from=preview /release/ .
ENTRYPOINT ["/bin/sh", "-c", "exec java -server -Djava.awt.headless=true -Duser.timezone=Australia/Sydney -Dlog4j2.configurationFile=/app/logSetup.xml -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -classpath lib/onCourseServer.jar:plugins/* ish.oncourse.server.AngelServer HEADLESS=true"]
