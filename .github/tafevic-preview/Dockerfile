# syntax=docker/dockerfile:1
ARG DEPLOYED_JDK

FROM ${DEPLOYED_JDK}
WORKDIR /app
RUN mkdir -p logs finance-export fonts /usr/local/onCourseServer/fonts
COPY scripts-fonts/* /usr/local/onCourseServer/fonts/
COPY scripts-fonts/* ./fonts/
COPY artifacts/unpack/ .
ENTRYPOINT ["/bin/sh", "-c", "exec java -server -Djava.awt.headless=true -Duser.timezone=Australia/Sydney -Dlog4j2.configurationFile=/app/logSetup.xml -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -classpath lib/onCourseServer.jar:plugins/* ish.oncourse.server.AngelServer HEADLESS=true"]
