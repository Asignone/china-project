/** 通用表格列定义（DataTable 与业务页共用的最小契约）。 */
export interface DataTableColumn {
  /** 行对象字段名；同时作为自定义插槽名后缀：`cell-{prop}` */
  prop: string
  label: string
  width?: number
  minWidth?: number
  align?: 'left' | 'center' | 'right'
  /** true 时使用 `#cell-{prop}` 插槽渲染单元格 */
  slot?: boolean
}
