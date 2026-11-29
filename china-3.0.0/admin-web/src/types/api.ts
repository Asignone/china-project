/**
 * 与后端契约对齐的基础类型。
 *
 * 事实来源（当前代码，不是旧快照）：
 * - `common/api/ApiResponse.java`：`{ code, message, data, timestamp }`，code = 0 即成功；
 * - `common/api/PageResult.java`：请求参数 `page` / `page_size`，响应字段 `list` / `total` / `page` / `pageSize`；
 * - `common/exception/ErrorCode.java`：五位业务码，前三位对齐 HTTP 语义。
 *
 * 注意：请求侧和响应侧的大小写**不一致**是后端既有事实（`page_size` 入、`pageSize` 出），
 * 前端不做任何自动驼峰转换，两侧各按实际命名声明，避免静默偏差。
 */

/** 统一响应体。 */
export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  timestamp: number
}

/** 统一分页体（响应侧，字段为驼峰 pageSize）。 */
export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  pageSize: number
}

/** 业务码常量（对应 ErrorCode 枚举，只登记前端需要分支处理的项）。 */
export const BIZ_CODE = {
  OK: 0,
  /** 参数不合法 */
  INVALID_PARAM: 40001,
  /** 验证码错误 / 未申请 / 已使用 */
  CODE_WRONG: 40002,
  /** 未认证或登录已过期 */
  UNAUTHORIZED: 40101,
  /** 登录凭证无效 */
  TOKEN_INVALID: 40102,
  /** 登录已过期 */
  TOKEN_EXPIRED: 40103,
  /** 账号被禁用或注销 */
  ACCOUNT_DISABLED: 40105,
  /** 已认证但角色不足 */
  FORBIDDEN: 40301,
  /** 管理员二次验证缺失 / 过期 / 已撤销 */
  STEP_UP_REQUIRED: 40302,
  /** 资源不存在 */
  NOT_FOUND: 40401,
  /** 状态冲突 */
  CONFLICT: 40901,
  /** 短信发送失败（W5 Stage 1）：明确失败，不提示"重试"以外的东西 */
  SMS_SEND_FAILED: 50201,
  /** 短信服务暂不可用（未配置/无实现） */
  SMS_PROVIDER_UNAVAILABLE: 50202,
  /** 接口尚未实现 */
  NOT_IMPLEMENTED: 50100,
  /** 服务端内部错误 */
  INTERNAL_ERROR: 50000,
} as const
