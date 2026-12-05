# Stage 1: Build Spring Boot JAR with Maven + Java 21
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build

COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package

# Stage 2: Minimal Java 21 JRE runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN apk add --no-cache fontconfig ttf-dejavu \
    && addgroup -S taskmesh && adduser -S taskmesh -G taskmesh
COPY --from=builder /build/target/*.jar /app/app.jar
RUN chown taskmesh:taskmesh /app/app.jar

USER taskmesh
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-Djava.awt.headless=true", "-jar", "/app/app.jar"]
