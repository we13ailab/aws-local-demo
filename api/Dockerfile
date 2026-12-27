FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY commerce-core/pom.xml commerce-core/pom.xml
COPY commerce-core/src commerce-core/src
COPY api/pom.xml api/pom.xml
COPY api/src api/src
RUN mvn -B -pl api -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --home-dir /app app \
    && mkdir -p /app/logs \
    && chown 10001:10001 /app/logs
COPY --from=build --chown=10001:10001 /workspace/api/target/api-0.1.0-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
