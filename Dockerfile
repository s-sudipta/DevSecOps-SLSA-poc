# Stage 1: Build the JAR using Maven and JDK 21
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build

# Copy dependency descriptor first for better Docker layer caching
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

# Copy source code and build the executable JAR
COPY src ./src
RUN mvn -B clean package -DskipTests

# Stage 2: Minimal, non-root runtime image
FROM eclipse-temurin:21-jre-alpine AS runtime

# Create a dedicated non-root user and group (DevSecOps best practice)
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

WORKDIR /app

# Copy only the compiled JAR from the builder stage
COPY --from=builder --chown=appuser:appgroup /build/target/policy-service-*.jar /app/app.jar

USER appuser

EXPOSE 8080

# Built-in health check using Spring Boot Actuator
HEALTHCHECK --interval=30s --timeout=3s --start-period=20s --retries=3 \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
