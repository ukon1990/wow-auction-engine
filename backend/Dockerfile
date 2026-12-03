# DB-IP Lite country database for anonymous analytics (CC BY 4.0, https://db-ip.com). Published monthly; falls back to
# last month early in a month, and the image still builds (without countries) if the download fails.
# curl 8.11.1, pinned to the multi-arch index digest verified on 2026-12-03.
FROM docker.io/curlimages/curl:8.11.1@sha256:c1fe1679c34d9784c1b0d1e5f62ac0a79fca01fb6377cdd33e90473c6f9f9a69 AS geoip
RUN mkdir -p /tmp/geoip && cd /tmp/geoip && \
    for month in "$(date +%Y-%m)" "$(date -d "@$(( $(date +%s) - 2678400 ))" +%Y-%m)"; do \
      curl -fsSL "https://download.db-ip.com/free/dbip-country-lite-${month}.mmdb.gz" -o country.mmdb.gz && break; \
    done; \
    if [ -s country.mmdb.gz ] && gunzip country.mmdb.gz; then mv country.mmdb dbip-country-lite.mmdb; \
    else rm -f country.mmdb.gz; echo "WARNING: DB-IP country database not downloaded; analytics will record no countries"; fi

# Temurin 25.0.4.1+1 JRE (Ubuntu 24.04), pinned to the multi-arch index digest verified on 2026-10-09.
# Keep in sync with .github/actions/setup-backend-java/action.yml and backend/.sdkmanrc.
FROM eclipse-temurin:25.0.4.1_1-jre-noble@sha256:d9a39a23634650173f1e2bbc176227af9728587ecf0f4b62d53e9355cd7a19ab

WORKDIR /app

RUN useradd --create-home --shell /bin/bash appuser

COPY app.war /app/app.war
COPY --from=geoip /tmp/geoip/ /app/geoip/

ENV SPRING_PROFILES_ACTIVE=production
ENV WAE_ANALYTICS_GEOIP_DATABASE=/app/geoip/dbip-country-lite.mmdb
ENV JVM_MAX_RAM_PERCENTAGE=65.0
ENV JVM_XMS=
ENV JVM_XMX=
ENV JVM_MAX_METASPACE=192m
ENV JVM_MAX_DIRECT_MEMORY=32m
ENV JVM_RESERVED_CODE_CACHE=64m
# ENV JVM_DEFAULT_TOOL_OPTIONS="--enable-native-access=ALL-UNNAMED -Xlog:gc*:stdout:time,level,tags"

EXPOSE 8080

USER appuser

ENTRYPOINT ["sh", "-c", "heap_flags=\"-XX:MaxRAMPercentage=${JVM_MAX_RAM_PERCENTAGE:-65.0}\"; if [ -n \"${JVM_XMS:-}\" ]; then heap_flags=\"$heap_flags -Xms${JVM_XMS}\"; fi; if [ -n \"${JVM_XMX:-}\" ]; then heap_flags=\"$heap_flags -Xmx${JVM_XMX}\"; fi; java $heap_flags -XX:MaxMetaspaceSize=${JVM_MAX_METASPACE:-192m} -XX:MaxDirectMemorySize=${JVM_MAX_DIRECT_MEMORY:-32m} -XX:ReservedCodeCacheSize=${JVM_RESERVED_CODE_CACHE:-64m} -XX:+ExitOnOutOfMemoryError ${JVM_DEFAULT_TOOL_OPTIONS:-} ${JAVA_TOOL_OPTIONS:-} -jar /app/app.war"]
