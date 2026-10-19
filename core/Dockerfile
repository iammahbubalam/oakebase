# Stage 1: Build
FROM eclipse-temurin:25-jdk AS builder
WORKDIR /build

# Copy maven wrapper and pom.xml to cache dependencies
COPY mvnw pom.xml ./
COPY .mvn .mvn/
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy source and compile
COPY src src/
RUN ./mvnw clean package -Dmaven.test.skip=true -B

# Stage 2: Production
FROM eclipse-temurin:25-jre
WORKDIR /app

# Run as non-root user for security (production grade standard).
# /usr/bin/pebble is a Go service manager the Ubuntu base image carries that nothing uses (no package owns it, nothing references it,
# we start java directly). Its Go standard library had three HIGH vulnerabilities in the release scan: remove what we do not run
# rather than accept it.
RUN groupadd -r spring && useradd -r -g spring spring && rm -f /usr/bin/pebble
USER spring:spring

# Copy the built fat jar from the builder stage
COPY --from=builder /build/target/*.jar app.jar

# Explicitly set the timezone to UTC as required by Oakebase architecture
ENV TZ=UTC
ENV SPRING_PROFILES_ACTIVE=prod

EXPOSE 8080

# Size the heap from the container's memory limit (60%), not from the host: on a shared 121 GB machine the default is a
# quarter of the HOST. Exit on out-of-memory so the container restarts instead of limping.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
