FROM maven:3.10.2-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml ./
RUN mvn -q dependency:go-offline
COPY src src
RUN mvn -q -DskipTests package && cp target/*.jar /app.jar

FROM eclipse-temurin:25-jre
COPY --from=build /app.jar /app/app.jar
# Non-root; matches runAsUser in the pod spec.
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
