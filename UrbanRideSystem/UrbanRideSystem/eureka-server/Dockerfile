FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/eureka-server-1.0-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
