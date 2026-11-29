# 执瓷 PC 管理后台（admin-web）

平台运营端前端工程，独立于后端 Maven 构建：本目录自带 `package.json` 与 pnpm 锁文件，
不参与 Spring Boot 打包，不是 Git 子模块。

- 当前阶段：**U12-W0 工程骨架**（不迁移五个业务页面，不改后端）
- 后端仓库：`D:\project\zhichi-backend`（本目录位于其根下的 `admin-web/`）
- 接口前缀：`/api/v1`

## 1. W0 范围

已交付：

| 项 | 说明 |
| --- | --- |
| 独立工程 | Vue 3 + TS(strict) + Vite + Element Plus + Pinia + Axios |
| 认证 | 手机号 + 短信验证码登录，`/auth/session` 校验角色，非管理员立即退出 |
| step-up | `/auth/admin-verify` 服务端状态驱动，全局弹窗，40302 自动唤起并单次重放 |
| 请求层 | 单一 Axios 实例，业务码分流（401x / 40301 / 40302 / 40401 / 40901 / 5xx / 50100） |
| 布局路由 | 侧边栏 / 顶部栏 / 面包屑 / 退出 / step-up 状态提示 |
| 通用表格 | `DataTable`：分页、加载、空数据、错误与重试 |
| 第一条真实接口 | `GET /admin/products` 只读列表 |

**不在 W0 范围**：五个业务页面迁移、作品审核写操作（通过 / 驳回）、店铺审核、入驻申请、
公告、运营活动、平台设置、账号管理。未接入的模块不登记路由、不显示菜单——避免"看起来能用"。

## 2. 技术栈与版本

| 依赖 | 版本 |
| --- | --- |
| Node.js | 22.22.2（要求 `>=22 <23`） |
| pnpm | 10.34.9（`packageManager` 已锁定） |
| Vue | 3.5.45 |
| Vue Router | 4.6.5 |
| Pinia | 3.0.4 |
| Element Plus | 2.14.8 |
| Axios | 1.21.1 |
| Vite | 7.3.8 |
| TypeScript | 5.9.3（`strict` + `noUncheckedIndexedAccess`） |
| vue-tsc | 3.3.14 |
| ESLint / Prettier | 9.39.5 / 3.10.1 |

依赖版本在 `package.json` 中**精确锁定**（无 `^` / `~`），并提交 `pnpm-lock.yaml`。

## 3. 目录结构

```
admin-web/
├── .env.development            # 开发：/api/v1 + Vite proxy 目标（入库）
├── .env.example                # 部署模板：复制为 .env.production（不入库）
├── eslint.config.js            # ESLint 9 扁平配置（含 vue/no-v-html: error）
├── index.html
├── package.json
├── pnpm-lock.yaml
├── tsconfig.json
├── vite.config.ts              # 构建配置 + VITE_ 敏感名护栏
├── vitest.config.ts            # 测试配置（jsdom，离线）
├── README.md
├── docs/
│   └── production-sms-readiness.md   # 生产短信接入需求（W1-5）
└── src/
    ├── main.ts                 # 应用装配：pinia → HTTP 事件接线 → router → Element Plus
    ├── App.vue                 # router-view + 全局 step-up 弹窗
    ├── env.d.ts
    ├── api/
    │   ├── http.ts             # 唯一 Axios 实例、ApiError、业务码分流、step-up 单次重放
    │   ├── __tests__/http.spec.ts
    │   └── modules/
    │       ├── auth.ts
    │       └── product.ts
    ├── bootstrap/
    │   └── httpHandlers.ts     # 请求层事件 → 路由跳转 / 消息提示
    ├── components/
    │   ├── DataTable.vue       # 通用分页表格（加载 / 空 / 错误 / 重试）
    │   ├── DevSmsCodeHint.vue  # 开发验证码回显（仅 vite dev 加载，生产构建剔除）
    │   └── StepUpDialog.vue    # 全局二次验证弹窗
    ├── layouts/
    │   └── AdminLayout.vue
    ├── router/
    │   ├── index.ts
    │   ├── routes.ts           # 静态路由表 = 菜单唯一事实来源
    │   ├── guard.ts
    │   └── __tests__/guard.spec.ts
    ├── stores/
    │   ├── auth.ts
    │   ├── app.ts
    │   └── __tests__/auth.spec.ts
    ├── styles/
    │   └── main.css
    ├── types/
    │   ├── api.ts
    │   ├── auth.ts
    │   ├── product.ts
    │   ├── router.d.ts
    │   └── table.ts
    ├── utils/
    │   ├── format.ts           # 仅展示格式化，不做业务计算
    │   ├── httpEvents.ts       # 请求层 → UI 的解耦事件通道
    │   ├── session.ts          # 唯一持久化项：JWT
    │   ├── stepUpGate.ts       # 并发去重的 step-up 闸门
    │   └── __tests__/stepUpGate.spec.ts
    └── views/
        ├── dashboard/DashboardView.vue
        ├── error/NotFoundView.vue
        ├── forbidden/ForbiddenView.vue
        ├── login/LoginView.vue
        └── product-audit/ProductAuditListView.vue
```

## 4. 运行

```bash
cd admin-web
pnpm install          # 首次
pnpm dev              # http://127.0.0.1:5173
```

Windows 上可以直接双击 `start-dev.cmd`：它会先自检 Node/pnpm，依赖缺失时自动 `pnpm install`，然后启动开发服务器并打开浏览器。

```bash
start-dev.cmd                # 默认 5173，自动开浏览器
start-dev.cmd --port 5180    # 换端口
start-dev.cmd --no-open      # 启动但不自动开浏览器
start-dev.cmd --check        # 只做环境自检，不启动
```

> `start-dev.cmd` 以 **GBK（代码页 936）** 保存。cmd 在 `chcp` 生效前就按系统代码页逐行解析脚本，存成 UTF-8 会把中文切断、整行错位后被当成命令执行（表现为莫名报错后窗口闪退）。改中文提示后请另存为 GBK，或执行 `iconv -f UTF-8 -t GBK` 转换。
>
> 另外脚本内部用的是 `pnpm exec vite --port …`：`pnpm run dev -- --port …` 在 pnpm 10 下会把 `--` 原样透传给 vite，端口参数会被吞掉。


其他脚本：

```bash
pnpm test             # vitest run（87 个用例，全部离线，不触网/不连库）
pnpm test:watch       # 监听模式
pnpm typecheck        # vue-tsc --noEmit
pnpm lint             # eslint . --max-warnings 0
pnpm build            # 先 typecheck，再 vite build（生产，无 sourcemap）
pnpm preview          # 预览 dist
pnpm format:check     # Prettier 校验
```

## 5. 本地联调

1. 启动后端（仓库根目录）：

   ```bash
   cd D:/project/zhichi-backend
   ./mvnw spring-boot:run
   # 或 java -jar target/zhichi-backend-0.0.1-SNAPSHOT.jar
   ```

   后端监听 `8080`，接口前缀 `/api/v1`。

   > 本机若被宿主注入了 `SERVER__PORT`（如 62718），它会覆盖 `server.port=8080`。
   > 此时用 `SERVER__PORT=8080 java -jar ...` 显式覆盖回 8080，否则 Vite 代理会打到空端口。

2. `.env.development` 中 `VITE_DEV_PROXY_TARGET=http://127.0.0.1:8080`，
   Vite 会把 `/api/v1/**` 反代过去。**不要**把后端 CORS 配置改动当成联调前提。

3. 登录需要一个**开发登录白名单内的管理员手机号**：后端 `.env` 的
   `DEV_LOGIN_ENABLED=true`、`DEV_LOGIN_WHITELIST`、`DEV_ADMIN_PHONE`。
   验证码接口在 dev 会直接返回 `devCode`，登录页会显示出来（该回显组件只在 `vite dev` 加载）。

4. 登录后自动进入 `/auth/admin-verify` 流程：需要 step-up 时弹出验证框，
   验证码同样发给该管理员绑定的手机号（`DEV_STEP_UP_CODE` 为本地固定码）。

5. 发码接口有频控（同号 60s 间隔、每小时 5 次），连续联调时注意等待，不要误判为代码问题。

## 6. 认证与 step-up 的真实语义

流程（严格对应后端现有接口，无自造环节）：

```
手机号 → POST /auth/sms-code → POST /auth/login/phone（拿 JWT）
      → GET /auth/session（account + admin_verified）
      → 角色不含 admin？→ 立即清会话、回登录页
      → GET /auth/admin-verify（required / verified / expiresAt）
      → 需要时弹全局验证框 → POST /auth/admin-verify
```

必须知道的限制（写进代码注释也写在这里）：

- **不是双因素认证**。step-up 验证码发往登录用的**同一个手机号**，属于同一持有因素的限时会话。
  它的价值是"缩短高危操作的授权窗口 + 每次操作留痕"，不能替代管理员专用强认证。
- **生产短信通道未接入**。当前依赖后端 dev-code（固定码 + 白名单），生产环境无法发码；
  这是上线的硬阻塞，不是前端可以绕过的。
- **JWT 无 refresh token**。前端不做续期；过期后重新登录。登出时服务端只撤销 step-up，
  旧 token 在原有效期内仍然有效（无状态 JWT 的既定取舍）。
- **step-up 有效期为服务端 `ADMIN_STEP_UP_TTL`**（默认 30m），前端不缓存、不延长；
  每次进页面、每次 40302 都以服务端响应为准。
- 重新登录 = 新 `jti` = 旧 step-up 立即失效。

退出顺序：`DELETE /auth/admin-verify`（撤销 step-up）→ `POST /auth/logout` → 清本地 token → 回登录页。

## 7. 统一请求层与错误码

所有业务请求都走 `src/api/http.ts`，组件内不出现裸 axios。

| 业务码 | 处理 |
| --- | --- |
| 401 / 40101 / 40102 / 40103 / 40105 | 清会话 → 回登录页（带 redirect） |
| 403 / 40301 | 进 `/forbidden` 无权限页 |
| 403 / 40302 | 唤起全局 step-up；成功后**原请求重放一次**，并发请求共用一个弹窗 |
| 404 / 40401 | 提示资源不存在 |
| 409 / 40901 | 提示状态冲突并触发列表重取（`conflict` 事件） |
| 501 / 50100 | 提示"功能尚未上线"，页面显示未上线态而非"加载失败" |
| 5xx | 通用错误提示，页面保留重试入口 |
| 400 类参数错误（40001/40002/40004/40005/40006/40303/40304/40310） | 不上全局提示，由表单就地显示 |

约定：

- 判定以响应体 `code` 为准，HTTP 状态只做兜底；
- **不做**字段名自动转换：请求 `page_size`、响应 `pageSize`，两侧按实际契约声明；
- 重放有 `_stepUpRetried` 标记，最多一次，不会无限循环。

## 8. 第一条真实接口

```
GET /api/v1/admin/products
  ?status=pending|on_sale|off_shelf|rejected|draft   # 空 = 全部
  &keyword=<标题 / 作品编号 / 店铺名>
  &shopId=<可选，店铺 id，注意是驼峰>
  &page=1&page_size=20

→ ApiResponse<PageResult<ProductManageVO>>
   { code, message, data: { list, total, page, pageSize }, timestamp }
```

页面上只提供后端真实支持的三个筛选与分页；不加时间区间、审核人等后端没有的维度。
本轮**只读**，没有本地 Storage 或 mock 兜底；接口不通时页面显示错误与重试。

## 9. 安全约束（已落实）

1. 无 `v-html`（ESLint `vue/no-v-html: error`）。
2. 前端不含任何服务端密钥；`.env*` 只有基址 / 代理目标 / 标题，`.env.local`、`.env.*.local` 已忽略。
3. 生产构建 `sourcemap: false`。
4. 路由与菜单过滤只影响"看得见什么"；权限由后端 `hasRole("ADMIN")` + step-up 拦截器兜底。
5. 不在前端补写审计、不还原脱敏数据、不伪造双人审批。
6. 未改动后端任何代码、安全配置、CORS 或数据库。

## 10. 已知限制 / 待办

- 生产短信通道未接入 → 生产环境管理员无法登录（后端阻塞，详见 `docs/production-sms-readiness.md`）。
- 作品审核写操作（approve / reject）未接入。
- 其余后台模块无前端页面；其中部分模块的后端接口虽已存在，但尚未接入。
- Element Plus 为全量引入（管理端内网使用，优先简单可靠）；未做按需引入与体积优化。
- 无端到端（E2E）测试；W1 以单元测试 + 类型检查 + Lint + 生产构建 + 手工联调作为验收手段。

## 11. 测试

`pnpm test`（Vitest + jsdom，87 个用例，全部离线）：

| 文件 | 覆盖点 |
| --- | --- |
| `src/api/__tests__/http.spec.ts`（17） | 401/40101/40105 清会话、40301 与 40302 分离、40302 单次重放、重放再失败不再弹窗、并发 40302 只弹一次、取消不重放、409 冲突、501 未实现、5xx、网络错误、参数错误不弹全局提示、**50201/50202 短信失败按表单级处理**、Authorization 头 |
| `src/stores/__tests__/auth.spec.ts`（10） | JWT 落盘与清理、非管理员立即退出、会话失败清理、角色判定、step-up 三种状态、登出顺序（撤销→登出→清理）、撤销失败仍清理 |
| `src/router/__tests__/guard.spec.ts`（7） | 未登录跳转带 redirect、public 路由放行、管理员通过、401 清 token、非管理员拒绝、step-up 缺失退回工作台、已验证直接进入 |
| `src/utils/__tests__/stepUpGate.spec.ts`（4） | 并发复用同一 Promise、取消拒绝全部等待者、完成后可再次发起 |
| `src/api/__tests__/adminContracts.spec.ts`（6） | 管理端只读契约：蛇形参数 `page_size` / `is_test` 不被"顺手驼峰化"、URL 编码、只读约束 |
| `src/api/__tests__/adminReadContracts.spec.ts`（10） | 作品/店铺/入驻申请/账号/公告/活动/设置等只读接口的路径与参数形态 |
| `src/api/__tests__/auditContracts.spec.ts`（3） | 审计日志查询参数（action/target_type/actor_user_id/时间范围） |
| `src/composables/__tests__/usePagedList.spec.ts`（7） | 分页组合式：翻页、筛选复位、空态、并发去重 |
| `src/router/__tests__/menu.spec.ts`（5） | 菜单四分组、`meta.group` 映射、详情页父菜单高亮 |
| `src/views/__tests__/dashboard.spec.ts`（4） | 工作台真实指标（total/stats）、每模块只发一次请求、无统计接口时不展示数量 |
| `src/views/__tests__/auditLog.spec.ts`（3） | 审计页渲染、空 IP 占位、动作码筛选与蛇形分页 |
| `src/views/__tests__/adminPages.spec.ts`（11） | 四个基础模块页的渲染、空态、失败文案、**无写操作按钮** |

约定：不发真实请求（HTTP 层用自定义 adapter 注入响应）、不用真实手机号/短信/生产账号、不连数据库。
测试断言的是"给定响应时前端行为正确"，**不代替**真实联调结论。

## 12. 环境隔离与产物检查

| 项 | 开发（`pnpm dev`） | 生产（`pnpm build`） |
| --- | --- | --- |
| 开发验证码回显 | 有（`DevSmsCodeHint.vue` 异步加载） | **无**：`import.meta.env.DEV` 为 false，动态导入与文案一起被摇树删除 |
| 开发阶段提示文案 | 有 | 无（`import.meta.env.MODE !== 'production'` 分支被静态折叠） |
| sourcemap | 默认 | `sourcemap: false`，产物无 `.map` |
| 密钥 | 无 | 无；`vite.config.ts` 有护栏：`VITE_*` 变量名命中 `SECRET/PASSWORD/TOKEN/KEY/...` 直接构建失败 |

`VITE_` 变量的语义：**会被注入浏览器产物**，因此只允许放基址、标题、环境名这类公开值。
任何密钥、口令、短信服务商配置一律留在后端。

产物复扫命令（W1 已执行，结果全部为"无"）：

```bash
grep -rl "devCode\|开发环境固定验证码\|123456" dist || echo "无"
grep -roE "JWT_SECRET|DEV_STEP_UP|DB_PASSWORD|PII_PEPPER" dist || echo "无"
find dist -name "*.map" | wc -l   # 0
```

> 注意：`dist` 中出现形如 11 位手机号的数字串来自 Element Plus 内部数据，非项目数据；
> 复扫时按上下文确认，不要把第三方库的误报当成泄露。

## 13. JWT 登出边界（已知风险，未修复）

后端实测（本地 dev，`main @ f35b15b`）：

| 步骤 | 结果 |
| --- | --- |
| 登录后 JWT 有效期 | 120 分钟（`JWT_TTL=2h`），含 `jti` |
| 登出前访问 `/admin/**` | `200` |
| `POST /auth/logout` | `200 / data=true` |
| **登出后用旧 token 取 `/auth/session`** | **`200`（token 仍然有效）** |
| 登出后用旧 token 访问 `/admin/**` | `403/40302`（step-up 被撤销，**不是** token 失效） |
| 登出后用旧 token 访问 `/orders` | `501/50100`（已通过认证到达控制器，说明 token 有效） |

结论：登出只清客户端状态 + 撤销 step-up；**JWT 本身不被吊销**，服务端无黑名单/会话表。
风险影响：token 若泄露，在剩余有效期内（最长 2 小时）仍可以该账号身份访问非管理接口；
管理接口还有 step-up 二道门，风险被压缩，但不等于已解决。
前端只做必要配合（清本地 token、撤销 step-up），不宣称已解决。可选改进方案见 W1 验收报告。

