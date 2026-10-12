    # ========== Stage 1: Build jar ==========
    FROM maven:3.9.11-amazoncorretto-21-al2023 AS builder
    WORKDIR /app
    COPY pom.xml .
    COPY src ./src
    RUN mvn clean package -DskipTests

    # ========== Stage 2: Run jar ==========
    FROM eclipse-temurin:21-jdk-alpine-3.22
    WORKDIR /app
    # Copy jar từ stage build
    COPY --from=builder /app/target/*.jar roadmap-service.jar

    # Cổng Spring Boot
    EXPOSE 8083 8099

    # Chạy app
    ENTRYPOINT ["java","-jar","/app/roadmap-service.jar"]
