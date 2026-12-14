# ---- build -------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml lombok.config ./
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -B dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -B -DskipTests package

# ---- run ---------------------------------------------------------------
FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && apt-get clean \
    && useradd --system --uid 10001 --home /app doas && mkdir -p /app/uploads && chown -R doas /app
WORKDIR /app
COPY --from=build /src/target/doas-backend.jar app.jar
USER doas
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+UseZGC -XX:+ZGenerational"
EXPOSE 8081 1101
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=5 \
  CMD curl -fs http://localhost:${SERVER_PORT:-8081}/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
