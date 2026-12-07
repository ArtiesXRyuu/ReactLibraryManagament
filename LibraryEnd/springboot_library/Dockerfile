FROM eclipse-temurin:21-jdk-alpine@sha256:c07bb82e004a166b5d3d63b84ad70e2e822f228505e2e0c0b8dfdc2890d22f13 AS build
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN --mount=type=cache,target=/root/.m2 sh mvnw -B -ntp dependency:go-offline
COPY src/main src/main
RUN --mount=type=cache,target=/root/.m2 sh mvnw -B -ntp -DskipTests package && \
    cp target/library-backend.jar /app.jar

FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
RUN apk upgrade --no-cache
RUN addgroup -S -g 10001 library && adduser -S -D -H -u 10001 -G library library
WORKDIR /app
COPY --from=build --chown=10001:10001 /app.jar /app/library.jar
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --start-period=35s --interval=10s --timeout=4s --retries=6 \
    CMD wget -Y off -q -T 3 -O /dev/null http://127.0.0.1:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "/app/library.jar"]
