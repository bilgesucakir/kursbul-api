# syntax=docker/dockerfile:1
# Build stage: Maven wrapper, dependencies cached in their own layer.
FROM eclipse-temurin:21.0.12_8-jdk-noble AS build
WORKDIR /build
COPY mvnw pom.xml ./
COPY .mvn .mvn
# Git on Windows may also turn line endings into CRLF.
RUN sed -i 's/[[:cntrl:]]$//' mvnw && chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -DskipTests package && mv target/*.jar app.jar

# Run stage: JRE only, non-root, just the jar.
FROM eclipse-temurin:21.0.12_8-jre-noble
RUN useradd --system --uid 10001 --no-create-home kursbul
WORKDIR /app
COPY --from=build --chown=kursbul:kursbul /build/app.jar app.jar
USER kursbul
EXPOSE 8080
# Sized for Render Starter (512 MB, measured 2026-12-08: ~410 MB in use under load). Override with JAVA_OPTS.
# Every part is capped: heap 160 MB (live data ~80 MB), class metadata, compiled code and direct buffers; Serial GC
# suits one CPU. MaxRAMPercentage=75 let the heap reach 384 MB, which with ~250 MB outside the heap went over 512 MB.
ENV JAVA_OPTS="-Xms64m -Xmx160m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
# Fewer glibc malloc arenas: less native memory on small containers.
ENV MALLOC_ARENA_MAX=2
# Render sets PORT; application.yml reads it (server.port: ${PORT:8080}).
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
