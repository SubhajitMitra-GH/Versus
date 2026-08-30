# One Dockerfile for every Java service — they differ only in which jar goes in.
# Build with:  docker build -f deploy/Dockerfile --build-arg SERVICE=duel-service .
FROM eclipse-temurin:21-jre-alpine

ARG SERVICE
RUN test -n "$SERVICE" || (echo "SERVICE build-arg is required" && false)

# Never run as root. If something escapes the JVM, it lands as an unprivileged user
# with no ability to touch the rest of the container.
RUN addgroup -S versus && adduser -S -G versus versus
USER versus
WORKDIR /app

COPY --chown=versus:versus ${SERVICE}/target/${SERVICE}.jar app.jar

# The app box is a 2 GB t3.small running four JVMs plus Postgres. Left alone, each JVM
# claims a quarter of visible RAM as heap and together they overcommit the machine.
# MaxRAMPercentage makes each one size itself against its *container* limit instead.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"

EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
