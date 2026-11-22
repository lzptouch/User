# ① 构建阶段：只带 pom + 源码，利用分层缓存
FROM maven:3.9-eclipse-temurin-8 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
COPY platform/common/pom.xml platform/common/
COPY user-iam/pom.xml user-iam/
RUN mvn -B -pl platform/common,user-iam -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-iam user-iam
RUN mvn -B -pl platform/common,user-iam -am clean package -DskipTests

# ② 运行阶段：只带 JRE + jar（非 root + 容器感知 JVM）
FROM eclipse-temurin:8-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-iam/target/user-iam.jar app.jar
USER app
EXPOSE 8081
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8081/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
