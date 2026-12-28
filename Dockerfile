# syntax=docker/dockerfile:1

FROM eclipse-temurin:23-jdk AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    sh -c "chmod +x gradlew && ./gradlew bootJar :auth-service:bootJar :paste-service:bootJar :notification-service:bootJar -x test --no-daemon --console=plain"

FROM eclipse-temurin:23-jre AS web-bff
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:23-jre AS auth-service
WORKDIR /app
COPY --from=build /workspace/auth-service/build/libs/*.jar /app/app.jar
EXPOSE 9000
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:23-jre AS paste-service
WORKDIR /app
COPY --from=build /workspace/paste-service/build/libs/*.jar /app/app.jar
EXPOSE 9100
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM eclipse-temurin:23-jre AS notification-service
WORKDIR /app
COPY --from=build /workspace/notification-service/build/libs/*.jar /app/app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
