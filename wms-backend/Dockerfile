# syntax=docker/dockerfile:1

# ============================================
# WMS 后端 Dockerfile（多阶段构建）
# 阶段 1：用 Maven 镜像编译出可执行 jar
# 阶段 2：用 JRE 镜像运行，产物更小、更安全
# ============================================

# ---- 阶段 1：builder ----
FROM maven:3.9-eclipse-temurin-17 AS builder

WORKDIR /build

# 先复制 pom.xml 并下载依赖，利用 Docker 缓存层
COPY pom.xml .
RUN mvn dependency:go-offline -B

# 再复制源码并打包（跳过测试，测试在 CI/本地已跑）
COPY src ./src
RUN mvn clean package -DskipTests -B

# ---- 阶段 2：runtime ----
FROM eclipse-temurin:17-jre

LABEL maintainer="Hylfyyexu"

WORKDIR /app

# 从 builder 阶段复制 jar（通配符避免写死版本号）
COPY --from=builder /build/target/*.jar app.jar

# 暴露后端端口（与 application.yml 一致）
EXPOSE 8080

# 生产环境激活 prod profile，读取环境变量连接 mysql/redis
ENV SPRING_PROFILES_ACTIVE=prod

ENTRYPOINT ["java", "-jar", "app.jar"]
