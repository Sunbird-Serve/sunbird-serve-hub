# syntax=docker/dockerfile:1

# ---- Build stage ----------------------------------------------------------------------------
FROM eclipse-temurin:17-jdk AS build
WORKDIR /workspace

# Resolve dependencies first so this layer is cached until the build files change.
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon --console=plain dependencies > /dev/null

COPY src src
# Tests run in CI (they need Docker for Testcontainers). The image build only packages.
RUN ./gradlew --no-daemon --console=plain bootJar -x test

# ---- Runtime stage --------------------------------------------------------------------------
FROM eclipse-temurin:17-jre-alpine AS runtime

RUN addgroup -g 10001 -S servehub && adduser -u 10001 -S -G servehub -H -s /sbin/nologin servehub
WORKDIR /app
COPY --from=build --chown=servehub:servehub /workspace/build/libs/serve-hub.jar /app/serve-hub.jar

USER 10001:10001

ENV SERVER_PORT=9080 \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

EXPOSE 9080

# Liveness only: it does not depend on the database, Keycloak or Serve RC.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -q -O /dev/null "http://127.0.0.1:${SERVER_PORT}/api/v1/serve-hub/actuator/health/liveness" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/serve-hub.jar"]