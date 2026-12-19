# syntax=docker/dockerfile:1
# One Dockerfile for every module of the Maven multi-module project.
# Build with:  --build-arg MODULE=sale-api   (or order-worker)

# ---------- Build stage ----------
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -pl ${MODULE} -am -DskipTests package && \
    cp ${MODULE}/target/*.jar /app.jar

# ---------- Runtime stage ----------
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 1001 app
WORKDIR /app
COPY --from=build /app.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
