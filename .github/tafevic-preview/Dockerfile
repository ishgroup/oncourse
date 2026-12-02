# syntax=docker/dockerfile:1
ARG DEPLOYED_JDK

FROM ${DEPLOYED_JDK} AS preference
COPY artifacts/unpack/lib/ /release/lib/
COPY .github/tafevic-preview/preference-schema/PreferenceEnumDTO.groovy /PreferenceEnumDTO.groovy
COPY gradle/groovyConfig.groovy /groovyConfig.groovy
COPY .github/tafevic-preview/verify-preference.groovy /verify-preference.groovy
RUN java -cp '/release/lib/*' org.codehaus.groovy.tools.FileSystemCompiler \
        --configscript=/groovyConfig.groovy --encoding=UTF-8 -d=/preference-classes /PreferenceEnumDTO.groovy \
    && java -cp '/release/lib/*' groovy.ui.GroovyMain /verify-preference.groovy /release/lib /preference-classes

FROM python:3.12-alpine AS preview
ARG PREVIEW_BUILD_ID
COPY artifacts/unpack/ /release/
COPY .github/tafevic-preview/assets/ /preview-assets/
COPY .github/tafevic-preview/overlay.py /overlay.py
COPY .github/tafevic-preview/overlay-preference.py /overlay-preference.py
COPY --from=preference /preference-classes/ /preference-classes/
RUN python /overlay.py /release/lib/onCourseServer.jar /preview-assets /app-preview.jar \
    && mv /app-preview.jar /release/lib/onCourseServer.jar \
    && python /overlay-preference.py /release/lib/server-api-124.2.2.jar /preference-classes /server-api-preview.jar \
    && mv /server-api-preview.jar /release/lib/server-api-124.2.2.jar

FROM ${DEPLOYED_JDK}
WORKDIR /app
RUN mkdir -p logs finance-export fonts /usr/local/onCourseServer/fonts
COPY scripts-fonts/* /usr/local/onCourseServer/fonts/
COPY scripts-fonts/* ./fonts/
COPY --from=preview /release/ .
ENTRYPOINT ["/bin/sh", "-c", "exec java -server -Djava.awt.headless=true -Duser.timezone=Australia/Sydney -Dlog4j2.configurationFile=/app/logSetup.xml -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -classpath lib/onCourseServer.jar:plugins/* ish.oncourse.server.AngelServer HEADLESS=true"]
