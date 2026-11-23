# 构建用 JDK 21：pom 的 maven.compiler.release=8 需要 JDK9+ 的 --release 参数
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
# 根 pom 声明了全部 6 个模块，dependency:go-offline 前必须齐所有模块 pom
COPY platform/common/pom.xml platform/common/
COPY platform/web-starter/pom.xml platform/web-starter/
COPY platform/db-starter/pom.xml platform/db-starter/
COPY user-gateway/pom.xml user-gateway/
COPY user-iam/pom.xml user-iam/
COPY user-biz/pom.xml user-biz/
RUN mvn -B -pl platform/common,platform/web-starter,platform/db-starter,user-biz -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-biz user-biz
RUN mvn -B -pl platform/common,platform/web-starter,platform/db-starter,user-biz -am clean package -DskipTests

# 运行时升级到 21：8-jre-alpine 无 linux/arm64 变体；Spring 5.3.31 支持 JDK 21
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 1000 app && adduser -S -u 1000 -G app app
WORKDIR /app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-biz/target/user-biz.jar app.jar
USER 1000
EXPOSE 8090
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8090/after/health | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
