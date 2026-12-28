# syntax=docker/dockerfile:1
# The application image. Base images are pinned by digest, so a moved tag cannot change what is
# built on; Dependabot keeps the digests up to date. Tests do not run here: CI runs them before.

# Maven downloads from outside, to not fetch everything again: empty here, replaced by CI with
#   docker build --build-context maven-cache=<a copy of ~/.m2> .
FROM scratch AS maven-cache

FROM eclipse-temurin:25-jdk-noble@sha256:4b8048a40721206a8880e8cd3a6a699fb3d94be4afb5c8ff587bbd8b303149a1 AS build
# unzip, or the Maven wrapper fetches the .tar.gz, which fails the checksum it has for the .zip.
RUN apt-get update && apt-get install --yes --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=bind,from=maven-cache,target=/maven-cache \
    cp --recursive --update=none /maven-cache/. /root/.m2/ && \
    ./mvnw --batch-mode --no-transfer-progress package -Dmaven.test.skip=true
# Splits the jar into layers that change at different rates, so a new version of the code alone
# does not resend the dependencies.
RUN cp target/acerto-*.jar acerto.jar && java -Djarmode=tools -jar acerto.jar extract --layers --destination /extracted

FROM eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
# Security fixes released after the base image was built. The base stays pinned, but these packages
# come from Ubuntu at build time: without them the image scan fails until temurin rebuilds.
RUN apt-get update && apt-get upgrade --yes --no-install-recommends && rm -rf /var/lib/apt/lists/*
# Runs as a user of its own, never as root.
RUN groupadd --system acerto && useradd --system --gid acerto --no-create-home --shell /usr/sbin/nologin acerto
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER acerto
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
# Readiness, through bash alone: the image has no curl or wget, and starting a JVM for a check
# would cost more than the check.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --start-interval=5s --retries=3 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health/readiness HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "acerto.jar"]
