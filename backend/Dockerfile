# syntax=docker/dockerfile:1

# ---- build stage: Maven wrapper + JDK 25 ----------------------------------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Dependencies first: this layer is rebuilt only when the pom or the wrapper changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -q -DskipTests package

# ---- runtime stage: JRE only, non-root -------------------------------------
FROM eclipse-temurin:25-jre
RUN groupadd --system --gid 10001 optibuy \
    && useradd --system --uid 10001 --gid optibuy --no-create-home --shell /usr/sbin/nologin optibuy
WORKDIR /app
COPY --from=build --chown=optibuy:optibuy /workspace/target/optibuy-backend.jar /app/app.jar
USER optibuy

# 8080: API, 8081: management (health only; never publish it to the internet)
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
