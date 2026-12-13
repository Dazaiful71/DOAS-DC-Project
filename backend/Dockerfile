FROM eclipse-temurin:17-jre

WORKDIR /app

COPY target/distributed-auction-system-1.0.0.jar app.jar

EXPOSE 8080 1100

CMD ["java", "-jar", "app.jar"]