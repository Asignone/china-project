import 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 面包屑与浏览器标题 */
    title?: string
    /** 无需登录即可访问（登录页、无权限页、404） */
    public?: boolean
    /** 是否出现在侧边栏（只认静态路由表） */
    menu?: boolean
    /** 允许看到该菜单的角色码；空表示不限制。当前只有 admin 一个后台角色 */
    roles?: string[]
    /** 进入该页前需要有效的 step-up 会话 */
    requiresStepUp?: boolean
    /** 侧边栏分组键（overview / business / content / platform） */
    group?: string
    /** 非菜单页（如详情）高亮哪个菜单项，值为目标路由的 path */
    activeMenu?: string
    /** 详情页的上级列表，用于面包屑层级与返回 */
    parent?: { name: string; title: string }
  }
}
