# Build stage
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /app

# Copy all POMs and sources for internal modules
COPY banking-parent-pom/pom.xml ./banking-parent-pom/
COPY banking-dependencies-bom/pom.xml ./banking-dependencies-bom/
COPY banking-models/pom.xml ./banking-models/
COPY banking-models/src ./banking-models/src
COPY banking-common-utils/common-core/pom.xml ./banking-common-utils/common-core/
COPY banking-common-utils/common-core/src ./banking-common-utils/common-core/src
COPY banking-common-utils/common-logging/pom.xml ./banking-common-utils/common-logging/
COPY banking-common-utils/common-logging/src ./banking-common-utils/common-logging/src
COPY banking-common-utils/common-observability/pom.xml ./banking-common-utils/common-observability/
COPY banking-common-utils/common-observability/src ./banking-common-utils/common-observability/src
COPY banking-common-utils/common-webflux/pom.xml ./banking-common-utils/common-webflux/
COPY banking-common-utils/common-webflux/src ./banking-common-utils/common-webflux/src
COPY banking-common-utils/common-response-webflux/pom.xml ./banking-common-utils/common-response-webflux/
COPY banking-common-utils/common-response-webflux/src ./banking-common-utils/common-response-webflux/src
COPY banking-common-utils/common-resilience/pom.xml ./banking-common-utils/common-resilience/
COPY banking-common-utils/common-resilience/src ./banking-common-utils/common-resilience/src
COPY banking-api-gateway/pom.xml ./banking-api-gateway/

# Install all dependencies in order
RUN mvn -B install -f banking-dependencies-bom/pom.xml -DskipTests && \
    mvn -B install -N -f banking-parent-pom/pom.xml -DskipTests && \
    mvn -B install -f banking-models/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-core/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-logging/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-observability/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-webflux/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-response-webflux/pom.xml -DskipTests && \
    mvn -B install -f banking-common-utils/common-resilience/pom.xml -DskipTests

# Download service dependencies
RUN mvn -B dependency:go-offline -f banking-api-gateway/pom.xml

# Copy service source
COPY banking-api-gateway/src ./banking-api-gateway/src

# Build service
RUN mvn -B clean package -DskipTests -f banking-api-gateway/pom.xml

# Runtime stage
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Create non-root user
RUN addgroup -g 1000 -S appgroup && \
    adduser -u 1000 -S appuser -G appgroup

# Copy built jar
COPY --from=builder /app/banking-api-gateway/target/*.jar app.jar

# Change ownership
RUN chown -R appuser:appgroup /app

USER appuser

# Expose port
EXPOSE 8080

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:8080/actuator/health/liveness || exit 1

# Run
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]