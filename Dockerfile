# Multi-stage build for High-Precision Bond Pricing Engine (Java 21, Spring Boot 3.5.16)
# All base images pinned by exact multi-architecture OCI index digest (no floating tags).

# Stage 1: Builder — eclipse-temurin:21.0.6_7-jdk-noble
FROM eclipse-temurin@sha256:b7f230c341620610f0a0aa21f629870e167956cd89ab5dcd192fbeb237a2b5f7 AS build

WORKDIR /workspace

# Cache Maven Wrapper and offline dependencies before copying sources
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN tr -d '\r' < mvnw > mvnw.tmp && mv mvnw.tmp mvnw && chmod +x mvnw \
    && ./mvnw dependency:go-offline -B -q

# Build Spring Boot executable JAR (tests run via `make test` to keep cold image builds under 3 minutes)
COPY src/ src/
RUN ./mvnw package -Dmaven.test.skip=true -Dmaven.javadoc.skip=true -B -q

# Stage 2: Minimal JRE 21 runtime — eclipse-temurin:21.0.6_7-jre-noble
FROM eclipse-temurin@sha256:c42ef675fc9ff8a662a03eec2e6719133c736681068d474f96bc1a6139f99904 AS runtime

RUN groupadd --system --gid 10001 bondengine \
    && useradd --system --uid 10001 --gid 10001 --home-dir /app --create-home bondengine

WORKDIR /app

COPY --from=build --chown=10001:10001 /workspace/target/bond-pricing-engine-1.0.0.jar /app/app.jar
COPY --chown=10001:10001 data/ /app/data/
RUN mkdir -p /app/out && chown -R 10001:10001 /app

USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=3s --start-period=15s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
CMD ["--spring.profiles.active=demo"]
