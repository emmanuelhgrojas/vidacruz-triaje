# syntax=docker/dockerfile:1.7
# Imagen multi-modulo: docker build --build-arg MODULE=triage-service -t vidacruz/triage-service .
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
ARG MODULE
COPY pom.xml .
COPY platform-commons/pom.xml platform-commons/
COPY triage-service/pom.xml triage-service/
COPY asistente-service/pom.xml asistente-service/
COPY alertas-service/pom.xml alertas-service/
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${MODULE} -am dependency:go-offline -DskipTests || true
COPY platform-commons/src platform-commons/src
COPY ${MODULE}/src ${MODULE}/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${MODULE} -am package -DskipTests \
 && mkdir -p /app \
 && cp ${MODULE}/target/${MODULE}-*.jar /app/app.jar \
 && cd /app && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app app
WORKDIR /app
COPY --from=build /app/extracted/dependencies/ ./
COPY --from=build /app/extracted/spring-boot-loader/ ./
COPY --from=build /app/extracted/snapshot-dependencies/ ./
COPY --from=build /app/extracted/application/ ./
USER 10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
