
FROM eclipse-temurin:17-jdk-jammy AS build

WORKDIR /app

COPY pom.xml .
COPY mvnw .
COPY .mvn/wrapper/maven-wrapper.properties .mvn/wrapper/
COPY src/main ./src/main

RUN sed -i 's/\r$//' mvnw && sh ./mvnw -B -ntp package -Dmaven.test.skip=true

FROM eclipse-temurin:17-jre-jammy

WORKDIR /app

RUN groupadd --gid 10001 gjn && useradd --uid 10001 --gid 10001 --no-create-home gjn
COPY --from=build /app/target/*.jar /app/app.jar

ENV SPRING_PROFILES_ACTIVE=staging
ENV JAVA_TOOL_OPTIONS="-Xms64m -Xmx192m -Xss512k -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -XX:+ExitOnOutOfMemoryError"

EXPOSE 3000
USER 10001:10001

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
