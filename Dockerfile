               # first approach
#FROM eclipse-temurin:21-jre
#WORKDIR /app
#COPY target/*.jar app.jar
#EXPOSE 8080
#ENTRYPOINT ["java", "-jar", "app.jar"]

                #second approach
# Stage 1: Build the Spring Boot application
#FROM maven:3.9-eclipse-temurin-21 AS build
#
#WORKDIR /app
#
#COPY pom.xml .
#COPY src ./src
#
#RUN mvn -B -U -Dmaven.wagon.http.retryHandler.count=5 -DskipTests package

## Stage 2: Run the packaged application, under default user root.
#FROM eclipse-temurin:21-jre
#
#WORKDIR /app
#
#COPY --from=build /app/target/*.jar app.jar
#
#EXPOSE 8080
#
#ENTRYPOINT ["java","-jar","app.jar"]


#this was working separately and independent
# Stage 2: Run the packaged application, user created(docker production hardening)
#FROM eclipse-temurin:21-jre
#
#WORKDIR /app
#
#RUN groupadd --system spring && useradd --system --gid spring spring #groupadd and useradd create the dedicated user and group.
#
#COPY --chown=spring:spring target/*.jar app.jar
#
#USER spring
#EXPOSE 8080
#
#ENTRYPOINT ["java","-jar","app.jar"]


#Single-stage runtime, runs as a non-root user, but expects the JAR to already exist in target/.
# Stage 1: Build the Spring Boot application
FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

COPY src/ src/

RUN ./mvnw -B -DskipTests package

# Stage 2: Run the packaged application
FROM eclipse-temurin:21-jre

WORKDIR /app

RUN groupadd --system spring && useradd --system --gid spring spring

COPY --from=build --chown=spring:spring /app/target/*.jar app.jar

USER spring

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]



