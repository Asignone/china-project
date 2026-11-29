# ============================================================================
#  执瓷后端 · 多阶段构建镜像
#
#  本文件按项目目录规范归档在 docs/deployment/（部署资料与代码分离）。
#  因此构建上下文必须是【项目根目录】，而非本文件所在目录：
#
#      docker build -f docs/deployment/Dockerfile -t zhichi-backend:latest .
#
#  说明：
#    - 阶段一（builder）用 Maven 打包，产出可执行 jar；
#    - 阶段二（runner）仅保留 JRE，非 root 运行，最小化攻击面；
#    - 单一环境配置体系（W8）：不切 Profile，安全后门（开发登录 / Mock）
#      由 compose 或启动脚本显式关闭（见 compose.yaml / scripts/start-prod.sh）。
# ============================================================================

# ---------- 阶段一：构建 ----------
FROM maven:3.9-eclipse-temurin-17 AS builder

WORKDIR /build

# 先拷 pom 与 wrapper，利用 Docker 层缓存：依赖未变时不重复下依赖
COPY pom.xml ./
COPY .mvn .mvn
COPY mvnw mvnw.cmd ./

# 预下载依赖（离线构建失败也不阻塞，真正的打包在下一步）
RUN ./mvnw -B -q dependency:go-offline || true

# 拷贝源码并打包（跳过测试；测试应在 CI / 本地跑，不进入镜像构建链）
COPY src ./src
RUN ./mvnw -B -q -DskipTests clean package

# ---------- 阶段二：运行 ----------
FROM eclipse-temurin:17-jre

# 非 root 运行
RUN groupadd -r zhichi && useradd -r -g zhichi zhichi

WORKDIR /app

# 可执行 jar（固定产物名，见 pom.xml：zhichi-backend-0.0.1-SNAPSHOT）
COPY --from=builder /build/target/zhichi-backend-0.0.1-SNAPSHOT.jar app.jar

# 媒体上传持久化目录（compose 里挂 volume 覆盖）
RUN mkdir -p /app/var/uploads && chown -R zhichi:zhichi /app

USER zhichi

# 健康检查：Actuator /actuator/health（show-details 保持 when_authorized，匿名只看到 UP/DOWN）
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health || exit 1

# 端口外部化（默认 8080，compose / 启动脚本可用 SERVER_PORT 覆盖）
EXPOSE 8080

# 默认 entrypoint：安全后门开关与必填项校验由 compose / start-prod.sh 在启动前完成，
# 这里提供裸启动命令（compose 已显式注入 DEV_LOGIN_ENABLED=false 等关闭项）。
ENTRYPOINT ["java", "-jar", "app.jar"]
