# --- build stage ---
FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# --- runtime stage ---
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --no-create-home codelens
WORKDIR /app
COPY --from=build /build/target/codelens-backend-*.jar app.jar
USER codelens
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
