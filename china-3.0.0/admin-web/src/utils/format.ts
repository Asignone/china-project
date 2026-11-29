/**
 * 展示层格式化工具。
 *
 * 边界：只做"把后端已给的数字/时间变成可读文本"，**不**计算佣金、结算金额、
 * 折扣或任何业务派生值——那些属于服务端职责。
 */

const moneyFormatter = new Intl.NumberFormat('zh-CN', {
  style: 'currency',
  currency: 'CNY',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})

/** 金额展示；null 用占位符，绝不显示 ¥0.00 掩盖空值。 */
export function formatMoney(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return '—'
  }
  return moneyFormatter.format(value)
}

/** 后端时间已是 `yyyy-MM-dd HH:mm` 字符串，直接展示；null/空串给占位符。 */
export function formatText(value: string | null | undefined, fallback = '—'): string {
  if (value === null || value === undefined) {
    return fallback
  }
  const trimmed = value.trim()
  return trimmed === '' ? fallback : trimmed
}

/** `2026-11-14T15:30:00` → `2026-11-14 15:30`（仅截断，不做时区换算）。 */
export function formatServerDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—'
  }
  const normalized = value.replace('T', ' ')
  return normalized.length >= 16 ? normalized.slice(0, 16) : normalized
}

/** 库存模式展示：只用后端两个取值，不自造状态。 */
export function formatStockMode(mode: string | null | undefined, inventory: number | null): string {
  if (mode === 'spot') {
    return inventory === null ? '现货' : `现货 · ${inventory}`
  }
  if (mode === 'custom') {
    return '定制'
  }
  return formatText(mode)
}
