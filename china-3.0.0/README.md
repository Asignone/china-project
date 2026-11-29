# zhichi-backend · 执瓷后端

Spring Boot 4 + MyBatis-Plus + MySQL 8。数据库是唯一事实来源，当前实现三端真实读写链路。

- 业务库：`china`（本机 3306）；接口前缀 `/api/v1`；端口 `8080`
- 响应体：`{ code, message, data, timestamp }`，`code = 0` 成功
- 接口字段与路由：`docs/01-接口契约.md`
- 部署资料：`docs/deployment/`

## 快速开始

```bash
# 1. 配置：复制模板并填写（.env 不入库，不在此文档写任何密钥/验证码）
cp .env.example .env

# 2. 初始化数据库（唯一入口；空库/已有库均可，已有库会先备份到仓库外）
bash scripts/db-init.sh

# 3. 启动（推荐：带环境预检）
./scripts/start-dev.sh

# 或者直接用 Maven Wrapper
./mvnw spring-boot:run
```

`scripts/start-dev.sh` 是本地开发的启动入口：自动补齐 JDK 到 PATH、预检端口占用、提示 Redis 连通性（`.env` 里的 Redis 若指向虚拟机不通，可 `--redis-host 127.0.0.1` 临时覆盖，不改配置文件）。参数见 `./scripts/start-dev.sh --help`。

`scripts/db-init.sh` 只执行 `db/init.sql`：79 张表 + 字典/账号/店铺/作品/平台设置/交易演示数据。重复执行安全；备份目录默认为仓库父目录下的 `zhichi-db-backup`。

## 鉴权

- 公开读接口免鉴权；私有接口带 `Authorization: Bearer <token>`。
- 登录：`POST /auth/sms-code` → `POST /auth/login/phone`；本地短信为 mock，固定码由 `.env` 的 `DEV_LOGIN_CODE` 提供。
- `/admin/**` 需先 `POST /auth/admin-verify` 完成 step-up，固定码由 `DEV_STEP_UP_CODE` 提供。
- 金额、库存、状态只由服务端与数据库决定，不接受前端传值参与判定。

## 配置入口

| 进程 | 唯一入口 |
| --- | --- |
| 后端 | `src/main/resources/application.properties` + 根目录 `.env`（只放口令/密钥） |
| 管理后台 | `admin-web/.env.development`（本地）、`admin-web/.env.example` → `.env.production`（部署，不入库） |
| 小程序 | 独立仓库 `config/env.js` 的 `API_BASE_URL` |

关键变量见 `.env.example`、`docs/deployment/部署说明.md`。不存在 dev/test/prod 三套配置，也不切 Profile。真实支付、短信、微信登录、物流均未接入，当前只有 mock 通道。

## 部署

客户环境只改配置值，不切配置/Profile。`scripts/start-prod.sh` 在启动前检查数据库地址、密钥和 CORS；容器内由 `docs/deployment/compose.yaml` 注入关闭后门的开关。

```bash
./mvnw -DskipTests package
DB_URL=... DB_USERNAME=... DB_PASSWORD=... \
JWT_SECRET=... PII_PEPPER=... PHONE_ENCRYPTION_KEY_V1=... \
CORS_ALLOWED_ORIGINS=https://admin.example.com \
./scripts/start-prod.sh
```

Docker：`docker compose -f docs/deployment/compose.yaml up -d --build`（构建上下文为仓库根）。

## 验证

```bash
./mvnw test
node scripts/smoke-test.mjs
node scripts/e2e-chain.mjs          # 会新增 1 条真实订单，仅在需要时运行
node scripts/contract-check.mjs     # 135 条路由巡检
cd admin-web && pnpm test && pnpm build
```

脚本输出写入 `var/`（已忽略）。E2E 数据用 `client_request_id = e2e-*` 标识，核对用只读 `scripts/e2e-audit.sql`。

## 目录

```
src/                     Java 源码、Mapper XML、单测
db/init.sql              唯一数据库初始化脚本
scripts/                 初始化/启动/必要验证/维护脚本
docs/01-接口契约.md       接口权威定义
docs/deployment/         Dockerfile / Compose / Nginx / 部署说明
admin-web/               Vue3 管理后台
var/（忽略）             backup 外部化后的运行缓存、上传媒体
```
