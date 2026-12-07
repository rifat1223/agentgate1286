# One Dockerfile for both deployables. Build with: --build-arg MODULE=gateway (or demo-tools)
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE=gateway
WORKDIR /src
COPY pom.xml .
COPY gateway/pom.xml gateway/pom.xml
COPY demo-tools/pom.xml demo-tools/pom.xml
RUN mvn -q -B -pl ${MODULE} -am dependency:go-offline -DskipTests || true
COPY gateway/src gateway/src
COPY demo-tools/src demo-tools/src
RUN mvn -q -B -pl ${MODULE} -am package -DskipTests && cp ${MODULE}/target/${MODULE}-*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app && mkdir -p /data && chown app /data
USER app
COPY --from=build /app.jar /app/app.jar
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
