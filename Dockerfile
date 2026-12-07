FROM maven:3.10.2-eclipse-temurin-25-noble AS build

WORKDIR /workspace
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline

COPY src ./src
RUN mvn -B -ntp package

FROM eclipse-temurin:25-jre-noble

WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/target/pay-flow-*.jar /app/app.jar
USER 10001:10001

EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
