# 生产短信接入准备（前端视角的接口与配置清单）

> 性质：**需求梳理，只读**。本文不改后端、不选服务商、不产生费用。
> 事实基线：`main @ f35b15b` 的后端代码（U12-W1 期间逐文件核对，非依据 W0 报告推断）。
> 前端侧结论：**若后端保持现有接口契约，前端零改动即可支持生产短信**。

> ## ⚠ W5 Stage 1 更新（2026-11-15）—— 本文部分结论已过期
>
> 后端已完成"通道抽象 + 准入修正"，但**仍未接入真实服务商**：
>
> | 本文原结论 | 当前事实 |
> | --- | --- |
> | "不存在任何可用的生产发码路径" | **已变**：新增 `SmsSender` / `SmsRouter` / `SmsCodeService`，非开发固定码时走通道；本轮唯一实现是 `MockSmsSender`（不真实送达） |
> | "prod 下 `sms-code` 返回 403/40310" | **已变**：改为走短信通道；`SMS_PROVIDER` 未配置时**启动即失败**，不再等到请求才报错 |
> | "step-up 发码 prod 返回 501/50100" | **已变**：改走通道，失败时为 `502/50201`；发送失败会作废刚写入的验证码 |
> | "生产新建账号 is_test=1" | **已修**：开发固定码建测试号、短信通道建正式号；生产拒绝测试号登录 |
>
> 仍然成立的部分：§2 接口清单、§4.2「两个独立模板」、§6「需要负责人提供的信息」全部未变；
> **服务商、密钥、模板 ID 依然一个都没有**，所以 §6 仍是硬阻塞。
> 新增配置项见仓库根目录 `.env.example` 的 `SMS_PROVIDER` / `SMS_ALLOW_MOCK_IN_PRODUCTION`。
> 后端强制校验见 `StartupGuard`（生产缺配置拒绝启动）。

## 1. 现状一句话

后端目前**只有开发登录**：`AuthService.sendCode` / `AuthService.login` 的第一行都是
`devLoginGuard.ensureEnabled()`，非 dev profile 直接 `403/40310`；管理员 step-up 发码在非 dev
时显式抛 `501/50100`。也就是说，**当前代码库里不存在任何可用的生产发码路径**，
不是"通道没接但能发"，而是"根本没有发送实现"。

## 2. 现有接口清单（前端已对接，契约不可擅改）

| 用途 | 方法与路径 | 鉴权 | 当前实现行为 | 生产现状 |
| --- | --- | --- | --- | --- |
| 登录发码 | `POST /api/v1/auth/sms-code` | 公开 | `AuthService.sendCode`：dev 固定码 + 白名单，返回 `{devCode, ttl}` | `403/40310`（开发登录未启用） |
| 手机号登录 | `POST /api/v1/auth/login/phone` | 公开 | `AuthService.login`：同上 + `codeStore.verify` → 签发 JWT | `403/40310` |
| 会话查询 | `GET /api/v1/auth/session` | 可选认证 | `{account, admin_verified}`，`admin_verified` 为服务端实时状态 | 可用（与短信无关） |
| step-up 发码 | `POST /api/v1/auth/admin-verify/sms-code` | ADMIN | `AdminStepUpService.sendCode`：按 userId 回查绑定手机号，dev 固定码 | `501/50100`「管理员二次验证短信尚未接入」 |
| step-up 校验 | `POST /api/v1/auth/admin-verify` | ADMIN | 6 位码 → 写 `admin_step_up_session(user_id, jti, expires_at)` | 依赖上一条，同样不可用 |
| step-up 状态 | `GET /api/v1/auth/admin-verify` | ADMIN | `{required, verified, expiresAt}` | 可用 |
| step-up 撤销 | `DELETE /api/v1/auth/admin-verify` | ADMIN | 撤销当前 `(user_id, jti)` 会话，幂等 | 可用 |
| 登出 | `POST /api/v1/auth/logout` | 已认证 | 撤销 step-up + 记日志；**不吊销 JWT** | 可用 |

关键代码位置：

- `module/auth/service/AuthService.java`：`sendCode` / `login` / `session`
- `module/auth/service/DevLoginGuard.java`：`ensureEnabled()`（40310）、`ensureAllowed()`（40303）、`fixedCode()`
- `common/auth/AdminStepUpService.java:84` `sendCode`、`:228` 附近 `resolveCode`（非 dev 抛 501）
- `module/auth/store/VerificationCodeStore.java`：验证码只存 SHA-256，按 scene 区分
- `config/StartupGuard.java`：启动期硬校验（prod 禁止 dev 登录、`DEV_STEP_UP_CODE` 必须与 `DEV_LOGIN_CODE` 不同）

## 3. 现有开发验证码实现（必须整体替换，不能"打补丁上线"）

| 项 | 现状 | 生产要求 |
| --- | --- | --- |
| 验证码来源 | `DEV_LOGIN_CODE` 固定 6 位 | 随机 6 位，服务端生成，落库只存哈希 |
| 送达方式 | 无。直接回显 `devCode` 给调用方 | 通过服务商 API 下发；**接口不得回显验证码** |
| 准入 | `DEV_LOGIN_WHITELIST` 手机号白名单 | 生产需改为"账号存在 + 状态正常"判定，白名单必须为空 |
| step-up 验证码 | `DEV_STEP_UP_CODE` 固定码 | 独立随机码，scene 与登录隔离（现已隔离） |
| 频控 | `SMS_INTERVAL=60s`、`SMS_HOURLY_LIMIT=5`、`SMS_IP_HOURLY_LIMIT=20` | 保留，建议按服务商配额复核 |

## 4. 后端需要新增的能力（本次不实施，仅列出）

1. **发码适配层**：新增 `SmsSender` 接口 + 服务商实现，替换 `AuthService.sendCode` 与
   `AdminStepUpService.resolveCode` 中"取固定码"的位置；dev 实现保留给本地开发。
2. **两个短信场景**：登录验证码、管理员 step-up 验证码**必须是两个独立模板**（否则无法区分用途）。
3. **失败语义**：发送失败必须返回明确业务码（如 502/503 语义），不能吞掉当成功；前端已能按
   非 0 业务码在表单就地提示。
4. **限流与风控**：同号、同 IP、同设备维度；失败重试与降级策略；命中上限返回 429 语义。
5. **审计**：发码/校验成功与失败都要留痕（现有 `AdminOperationLogger` 可复用），日志只打手机号掩码。
6. **profile 闸门调整**：现在 `ensureEnabled()` 在 prod 恒拒。生产改造后要区分
   "dev 固定码通道"与"生产短信通道"两条路径，而不是简单删掉这个判断。

配置项（`application.properties` 已有，新增的需同步 `StartupGuard`）：

| 配置 | 用途 | 生产取值 |
| --- | --- | --- |
| `DEV_LOGIN_ENABLED` | 开发登录总开关 | `false`（必须） |
| `DEV_LOGIN_CODE` / `DEV_STEP_UP_CODE` | 固定码 | 留空；SG-3 要求两者不同 |
| `DEV_LOGIN_WHITELIST` | 开发白名单 | 空 |
| `ADMIN_STEP_UP_TTL` | step-up 有效期 | 建议 15–30m |
| `ADMIN_STEP_UP_REQUIRED` | 是否强制 | `true`（prod 下 false 会被拒绝启动） |
| `SMS_INTERVAL` / `SMS_HOURLY_LIMIT` / `SMS_IP_HOURLY_LIMIT` | 频控 | 按服务商配额复核 |
| `SMS_PROVIDER_*`（**尚不存在**） | 服务商密钥、签名、模板 ID | 由负责人提供后新增 |

## 5. 前端需要适配的接口变化

**契约不变则零改动**。以下变化会触发前端小改：

| 若后端变化 | 前端改动 |
| --- | --- |
| `sms-code` 响应去掉 `devCode` | 无需改动（生产构建已不含该字段读取，dev 分支才有） |
| 新增 `retryAfter` / `nextSendAt`（秒） | 可选：用服务端冷却替代前端固定 60s 倒计时 |
| 新增业务码（如发送失败 5020x） | 需在前端 `FORM_LEVEL_CODES` 或分流表登记文案 |
| 登录改为微信扫码 / 口令 | 需新增页面与流程（当前明确不支持管理员口令登录） |

前端不需要、也不允许持有任何短信服务商密钥。

## 6. 需要负责人提供的信息（阻塞项）

1. 短信服务商与账号主体（不得由开发自行选定或采购）。
2. AccessKey / Secret 的交付与存放方式（只进后端环境变量，禁止进前端 `.env`）。
3. 短信签名（需与主体资质一致）与**两个**模板 ID（登录、step-up）。
4. 配额与预算：日发送量、单号码日上限、失败重试策略。
5. 测试号码白名单（联调用，仍需允许开发固定码回显，但只在非生产环境）。
6. 合规材料：短信签名备案、隐私政策中"短信验证"用途说明（小程序侧已有协议文案需同步核）。

## 7. 验收判据（后端接通后由谁验、怎么验）

1. `prod` profile 下 `POST /auth/sms-code` 不再返回 40310，且响应体**不含** `devCode`。
2. 未在白名单的真实手机号能收到验证码，且验证码 5 分钟内单次有效。
3. 同号 60s 内重复申请返回 429 语义；1 小时超过 5 次返回 429 语义。
4. `POST /auth/admin-verify/sms-code` 不再返回 501；验证码只发往账号绑定手机号（不接受请求体手机号）。
5. 管理员登录后未 step-up 访问 `/api/v1/admin/**` 仍返回 `403/40302`（不因接入短信而放松）。
6. 前端生产构建（`dist`）复扫：不含 `devCode`、固定码、手机号、密钥字符串。

## 8. 未决问题

- 短信服务商未定 → 模板审核周期通常 1–3 个工作日，需计入排期。
- 生产是否保留"开发白名单 + 固定码"作为应急通道：**建议不保留**，它会成为绕过短信的后门。
- step-up 是否升级为真正的第二因素（如 TOTP / 硬件密钥）：本文不涉及，属安全方案决策。
