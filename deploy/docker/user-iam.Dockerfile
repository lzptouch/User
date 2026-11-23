# ① 构建阶段：只带 pom + 源码，利用分层缓存
# 构建用 JDK 21：pom 的 maven.compiler.release=8 需要 JDK9+ 的 --release 参数，JDK8 无法编译
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
# 根 pom 声明了全部 6 个模块，dependency:go-offline 前必须齐所有模块 pom（否则报 Child module does not exist）
COPY platform/common/pom.xml platform/common/
COPY platform/web-starter/pom.xml platform/web-starter/
COPY platform/db-starter/pom.xml platform/db-starter/
COPY user-gateway/pom.xml user-gateway/
COPY user-iam/pom.xml user-iam/
COPY user-biz/pom.xml user-biz/
RUN mvn -B -pl platform/common,user-iam -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-iam user-iam
RUN mvn -B -pl platform/common,user-iam -am clean package -DskipTests

# ② 运行阶段：只带 JRE + jar（非 root + 容器感知 JVM）
# 注：eclipse-temurin:8-jre-alpine 无 linux/arm64 变体，Apple Silicon 无法运行；
# 运行时升级到 21（Spring Boot 2.7.18 / Spring 5.3.31 支持 JDK 21，target 1.8 字节码兼容）
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 1000 app && adduser -S -u 1000 -G app app
WORKDIR /app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-iam/target/user-iam.jar app.jar
# 必须用数字 UID：K8s runAsNonRoot 校验无法解析用户名形式的 USER
USER 1000
EXPOSE 8081
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8081/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
