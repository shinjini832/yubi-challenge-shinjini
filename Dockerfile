# Multi-stage build for High-Precision Bond Pricing Engine (Java 21, Spring Boot 3.5.16)
# All base images pinned by exact multi-architecture OCI index digest (linux/amd64 and linux/arm64).

# Stage 1: Builder — maven:3.9.9-eclipse-temurin-21-noble
FROM maven@sha256:2fa8b35172589aafa259fe953f4829859169bb0516f28f2b5a027c7c52017bee AS build

WORKDIR /workspace

# Cache dependencies before copying sources (exclude test-only JMH/jqwik from container build)
COPY pom.xml ./
RUN mvn -B -q -Dmaven.artifact.threads=16 dependency:go-offline -DexcludeGroupIds=org.openjdk.jmh,net.jqwik

# Build Spring Boot executable JAR (sample datasets are packaged on the classpath under src/main/resources/sample/)
COPY src/ src/
RUN mvn -B -q -Dmaven.artifact.threads=16 package -Dmaven.test.skip=true -Dmaven.javadoc.skip=true

# Stage 2: Minimal JRE 21 runtime — eclipse-temurin:21.0.6_7-jre-noble
FROM eclipse-temurin@sha256:c42ef675fc9ff8a662a03eec2e6719133c736681068d474f96bc1a6139f99904 AS runtime

RUN groupadd --system --gid 10001 bondengine \
    && useradd --system --uid 10001 --gid 10001 --home-dir /app --create-home bondengine

WORKDIR /app

COPY --from=build --chown=10001:10001 /workspace/target/bond-pricing-engine-1.0.0.jar /app/app.jar
RUN mkdir -p /app /tmp/demo-output && chown -R 10001:10001 /app /tmp/demo-output

USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=3s --start-period=15s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
CMD ["--spring.profiles.active=demo", "--bondengine.demo.output-file=/tmp/demo-output/results.json"]
