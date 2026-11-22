FROM maven:3.9-eclipse-temurin-8 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
COPY platform/common/pom.xml platform/common/
COPY platform/web-starter/pom.xml platform/web-starter/
COPY platform/db-starter/pom.xml platform/db-starter/
COPY user-biz/pom.xml user-biz/
RUN mvn -B -pl platform/common,platform/web-starter,platform/db-starter,user-biz -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-biz user-biz
RUN mvn -B -pl platform/common,platform/web-starter,platform/db-starter,user-biz -am clean package -DskipTests

FROM eclipse-temurin:8-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-biz/target/user-biz.jar app.jar
USER app
EXPOSE 8090
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8090/after/health | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
