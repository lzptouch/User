FROM maven:3.9-eclipse-temurin-8 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
COPY platform/common/pom.xml platform/common/
COPY user-gateway/pom.xml user-gateway/
RUN mvn -B -pl platform/common,user-gateway -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-gateway user-gateway
RUN mvn -B -pl platform/common,user-gateway -am clean package -DskipTests

FROM eclipse-temurin:8-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-gateway/target/user-gateway.jar app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
