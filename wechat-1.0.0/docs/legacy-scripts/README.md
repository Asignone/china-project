# 归档脚本（已不适用于当前架构）

> 建立：2026-11-17｜原因：小程序删除「数据源 local/remote 切换」与「接口地址覆盖」后，
> 这批脚本调用的 `env.setDataSource / setApiBase / apiPresets / resetAll` 已不存在。
> 文件保留在此**只为历史可追溯**，不要再运行，也不要再往这里加脚本。

## 1. 为什么不能简单修好

这些脚本的前提是"同一份代码可以在本地假数据与真实后端之间切换"：

| 脚本 | 原用途 | 为什么失效 |
| --- | --- | --- |
| `.env-switch.js` | 验证数据源优先级、地址规范化、正式版隔离 | 被验证的机制本身已删除，没有可验证对象 |
| `.data-flow.js` | page→service→repository 全链路（含数据源切换段） | 一半用例跑本地假数据，链路已不存在 |
| `.content-flow.js` | 公告/活动走本地数据 | 本地数据不是运行链路 |
| `.settings-flow.js` | 平台设置走本地 `utils/platform` | 同上 |
| `.product-admin-test.js` | 作品审核队列（本地实现） | 同上 |
| `.product-review-test.js` | 审核详情（本地 + `api.test` 假基址） | 同上，且地址覆盖已删除 |
| `.g8-gate.js` | 真实后端门禁，用 argv 指定任意后端地址 | 地址只能来自 `config/env.js`，不能再指向临时实例 |

## 2. 现在用什么替代

| 原来验什么 | 现在验什么 | 命令/入口 |
| --- | --- | --- |
| 环境开关正确性 | 只有一个地址常量，且运行期不存在切换 API | `node .validate.js`（require 路径/语法）+ 代码检索 |
| 全链路（本地假数据） | 真实后端全链路（下单→支付→发货→收货→评价） | 后端仓库 `node scripts/e2e-chain.mjs` |
| 后端连通性 | 小程序内「设置 → 环境自检」 | `pages/debug/debug`，只读探测 `GET /catalog/categories` |
| 页面生命周期 | 未变，仍可用 | `node .pages-smoke.js`、`node .wxml-check.js` |
| 缓存隔离 | 已移除"切换清缓存"用例，其余保留 | `node .t08-cache.js`（33 项） |

## 3. 相关历史文档

- `docs/W6-小程序旧管理入口核查与整改报告.md` 第 344–355 行记录了这批脚本当时的执行结果。
  那是**当时的证据**，不因归档而失效；但"可再次运行"这一属性已不成立。
