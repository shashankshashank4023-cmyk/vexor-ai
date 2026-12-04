# syntax=docker/dockerfile:1

FROM node:20-alpine AS ui-builder
WORKDIR /ui
COPY vexor-ui/package.json vexor-ui/package-lock.json ./
RUN npm ci
COPY vexor-ui/ ./
RUN npm run build

FROM maven:3.9.9-eclipse-temurin-21-alpine AS backend-builder
WORKDIR /build

COPY pom.xml .
COPY vexor-domain/pom.xml vexor-domain/pom.xml
COPY vexor-analysis/pom.xml vexor-analysis/pom.xml
COPY vexor-api/pom.xml vexor-api/pom.xml
RUN mvn -B -q dependency:go-offline

COPY vexor-domain/src vexor-domain/src
COPY vexor-analysis/src vexor-analysis/src
COPY vexor-api/src vexor-api/src
COPY --from=ui-builder /ui/dist vexor-api/src/main/resources/static
RUN mvn -B -pl vexor-api -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S vexor && adduser -S vexor -G vexor
USER vexor:vexor

COPY --from=backend-builder /build/vexor-api/target/*.jar /app/vexor-api.jar

EXPOSE 8080

ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-jar", "/app/vexor-api.jar"]
