FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# Resolve dependencies in their own layer so code-only changes rebuild fast.
COPY mgpsfren-backend/pom.xml ./
RUN mvn -q -B -DskipTests dependency:go-offline || true

COPY mgpsfren-backend/src ./src
RUN mvn -B -DskipTests package && cp target/*SNAPSHOT.jar /tmp/app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app

COPY --from=build /tmp/app.jar /app/app.jar
RUN mkdir -p /app/uploads /app/logs

EXPOSE 8080
ENV SERVER_PORT=8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
