# One image recipe for every service. Build the jars first (mvn -DskipTests package), then:
#   docker build --build-arg MODULE=account-service -t account-service .
# Docker Compose and the week 8 pipeline both build this way.
FROM eclipse-temurin:21.0.13_9-jre-alpine

ARG MODULE
RUN test -n "$MODULE" || (echo "Pass --build-arg MODULE=<service folder>" && exit 1)

# Never run as root inside the container.
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --chown=app:app ${MODULE}/target/${MODULE}.jar app.jar
USER app

ENV PORT=8080
EXPOSE 8080
# The JVM sizes its heap from the container's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -qO- "http://localhost:${PORT}/actuator/health" | grep -q '"status":"UP"' || exit 1
