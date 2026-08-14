# ──────────── Stage 1: Build ────────────
FROM maven:3.9-eclipse-temurin-17-alpine AS build

WORKDIR /build

# Copy parent POM and modules (needed for multi-module build)
COPY pom.xml .
COPY shorturl-common/pom.xml shorturl-common/
COPY shorturl-common/src shorturl-common/src/
COPY shorturl-idgen/pom.xml shorturl-idgen/
COPY shorturl-idgen/src shorturl-idgen/src/
COPY shorturl-server/pom.xml shorturl-server/
COPY shorturl-server/src shorturl-server/src/

# Build only the server module (skipping tests for faster build)
RUN mvn clean package -pl shorturl-server -am -DskipTests -q

# ──────────── Stage 2: Runtime ────────────
FROM eclipse-temurin:17-jre-alpine

RUN addgroup -S app && adduser -S app -G app
USER app

COPY --from=build /build/shorturl-server/target/shorturl-server-*.jar /app/app.jar

# Graceful shutdown
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
