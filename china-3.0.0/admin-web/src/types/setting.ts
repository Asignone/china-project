/**
 * 平台设置（管理端）类型。
 *
 * 事实来源（当前后端代码）：
 * - `module/setting/vo/SettingSnapshotVO.java`
 * - `module/setting/vo/SettingItemVO.java`
 * - `module/setting/vo/SettingAuditVO.java`
 * - `module/setting/controller/AdminSettingController.java`
 * - `module/setting/service/SettingSchema.java`（键白名单与分组顺序）
 *
 * 语义边界（页面必须如实区分，不能混为一谈）：
 * - `source = db`：库里有该键的覆盖值；
 * - `source = default`：库里还没有，展示的是**代码里的出厂默认值**（未落库）；
 * - 两者都**不代表**业务逻辑已经按该值执行——"配置存在"≠"功能已生效"。
 */

/** 参数分组码（后端 GROUP_ORDER 的六组）。 */
export type SettingGroupCode = 'trade' | 'settle' | 'audit' | 'risk' | 'notice' | 'ops'

/** 值类型。 */
export type SettingValueType = 'number' | 'boolean' | 'string' | 'enum'

export interface SettingItemVO {
  key: string
  groupCode: SettingGroupCode | string
  valueType: SettingValueType | string
  /** 生效值：48 / true / "T+1" / 0.06；类型由 valueType 决定 */
  value: string | number | boolean | null
  /** db | default */
  source: string
  label: string
  updatedAt: string | null
  updatedBy: number | null
  /** 数值型范围 */
  min: number | null
  max: number | null
  /** 枚举型可选值 */
  options: string[] | null
}

export interface SettingSnapshotVO {
  /** 扁平 map（key → 生效值） */
  values: Record<string, unknown>
  items: SettingItemVO[]
  /** 参数总数（含仅存在于代码默认值的键） */
  total: number
  /** 已落库（source=db）的条数 */
  persisted: number
}

/** 单键变更记录（只读）。 */
export interface SettingAuditVO {
  id: number
  key: string
  /** 变更前 JSON 文本；首次写入为 null */
  oldValue: string | null
  newValue: string | null
  actorUserId: number | null
  createdAt: string | null
}
