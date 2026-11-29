# syntax=docker/dockerfile:1
# Build stage: Maven wrapper, tests skipped (CI runs them in tests-and-crap).
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /builder
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw
# Dependency layer: cached until pom.xml changes.
RUN ./mvnw -B -ntp -q dependency:go-offline
COPY src/main src/main
# maven.test.skip skips compiling and running tests.
RUN ./mvnw -B -ntp -q -Dmaven.test.skip=true package \
    && mv target/lactoledger-backend-*.jar application.jar \
    && java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# Runtime stage: JRE only, non-root.
FROM eclipse-temurin:21-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 app \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=builder --chown=10001:10001 /builder/extracted/dependencies/ ./
COPY --from=builder --chown=10001:10001 /builder/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=10001:10001 /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=10001:10001 /builder/extracted/application/ ./
# Proof of Payment files: infrastructure mounts a persistent volume here (writable by UID 10001).
RUN mkdir -p /app/proofs && chown 10001:10001 /app/proofs
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS "http://localhost:${SERVER_PORT:-8080}/api/v1/health" || exit 1
ENTRYPOINT ["java", "-jar", "application.jar"]
