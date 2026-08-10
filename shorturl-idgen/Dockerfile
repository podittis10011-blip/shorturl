# ──────────── 运行时镜像（需先本地 mvn package）────────────
FROM eclipse-temurin:17-jre-alpine

RUN addgroup -S app && adduser -S app -G app
USER app

COPY shorturl-idgen/target/shorturl-idgen-*.jar /app/app.jar

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
