# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build

COPY pom.xml .
COPY vexor-domain/pom.xml vexor-domain/pom.xml
COPY vexor-analysis/pom.xml vexor-analysis/pom.xml
COPY vexor-api/pom.xml vexor-api/pom.xml
RUN mvn -B -q dependency:go-offline

COPY vexor-domain/src vexor-domain/src
COPY vexor-analysis/src vexor-analysis/src
COPY vexor-api/src vexor-api/src
RUN mvn -B -pl vexor-api -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S vexor && adduser -S vexor -G vexor
USER vexor:vexor

COPY --from=builder /build/vexor-api/target/*.jar /app/vexor-api.jar

EXPOSE 8080

ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-jar", "/app/vexor-api.jar"]
