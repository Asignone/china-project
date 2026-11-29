# P3-B 平台商品审核 · 前端接口需求与契约对齐

> 用途：在写 repository 之前，把前端**需要什么**、A 线**已经给了什么**逐字段对齐。
> 原则：前端不猜测、不编造接口；A 线代码里不存在的路径一律不请求。
>
> 事实来源（2026-11-13 读取 A 线工作区，均为未提交改动）：
> - `src/main/java/com/zhichi/zhichibackend/module/admin/controller/AdminProductAuditController.java`
> - `src/main/java/com/zhichi/zhichibackend/module/admin/service/ProductAuditService.java`
> - `src/main/java/com/zhichi/zhichibackend/module/admin/dto/ProductAuditQuery.java`
> - `src/main/java/com/zhichi/zhichibackend/module/admin/dto/ProductAuditRequest.java`
> - `src/main/java/com/zhichi/zhichibackend/module/product/vo/ProductManageVO.java`
> - `src/main/java/com/zhichi/zhichibackend/module/product/service/ProductManageService.java`（`detailForAdmin` / `toVO`）
> - `src/main/resources/mapper/ProductWriteMapper.xml`（`selectAuditPage` / `countAudit` / `selectStatusLogs`）

---

## 1. 页面需要的三件事 → 三条接口

| 页面能力 | 接口 | 说明 |
| --- | --- | --- |
| 待审核列表（分页 + 状态/关键词筛选） | `GET /api/v1/admin/products` | 跨店铺队列，默认按 `updated_at DESC` |
| 审核详情（资料 + 图片 + 视频 + 媒体 + 审核历史） | `GET /api/v1/admin/products/{id}` | 比列表多 `gallery/introImgs/video/auditLogs/material/spec` |
| 通过 / 驳回 | `POST /api/v1/admin/products/{id}/audit` | `decision=approve\|reject`，驳回 `note` 必填 |

权限：三条均在 `/api/v1/admin/**` 下，由既有「ADMIN 角色门 + `AdminStepUpInterceptor`」保护，
**不需要新增 `SecurityPaths` 条目**；前端也不需要传任何身份参数。

---

## 2. `GET /api/v1/admin/products`

### 请求参数（query）

| 参数 | 类型 | 必填 | 前端取值 | 后端行为 |
| --- | --- | --- | --- | --- |
| `status` | string | 否 | `pending`（默认）/ `draft` / `on_sale` / `off_shelf` / `rejected`；不传=全部 | 非白名单值 → 400/40001 |
| `keyword` | string | 否 | 标题 / 作品编号 / 店铺名 模糊匹配 | 空串按未传处理 |
| `shopId` | long | 否 | 暂不做 UI（见 §6-Q4） | 可选，只看某店 |
| `page` | int | 否 | 从 1 开始 | `<1` 归一到 1 |
| `page_size` | int | 否 | 20 | 夹在 1–100 |

### 响应

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "list": [ ProductManageVO ],
    "total": 12,
    "page": 1,
    "pageSize": 20
  }
}
```

列表里的 `ProductManageVO`（`withMedia=false`，只回封面）：

`id, productNo, shopId, sid, shopName, title, description, price, originalPrice,`
`scene, sceneName, craft, craftName, craftSub, region, regionName,`
`stockMode, inventory, salesCount, sizeNote, status, statusText, rejectReason, submittedAt,`
`hue[2], cover, coverKey, vessels[], tags[], spec{}, material{}, publishedAt, createdAt, updatedAt`

> 前端列表消费：`id / productNo / title / cover / hue / price / status / statusText / shopName / sid / submittedAt / rejectReason / stockMode / inventory`。

---

## 3. `GET /api/v1/admin/products/{id}`

无 query。响应 `data` 为完整 `ProductManageVO`（`withMedia=true`），在列表字段之外增加：

| 字段 | 类型 | 用途 |
| --- | --- | --- |
| `cover` / `coverKey` | string | 封面渲染地址 / 写回 key |
| `gallery[]` / `galleryKeys[]` | string[] | 画廊地址与 key（**按下标一一对应**） |
| `introImgs[]` / `introKeys[]` | string[] | 介绍图地址与 key |
| `video` | object | `{ key, url, posterKey, posterUrl, durationSeconds, duration }`；无视频时为各字段空串/0 |
| `videoKey` | string | 视频写回 key（与 `video.key` 同义） |
| `material` | object | `{ body, firing, surface, pigment }`（胎质/烧成/釉面/色釉） |
| `spec` | object | 规格键值对 |
| `vessels` / `tags` | string[] | 器形 / 标签 |
| `auditLogs` | array | 审核流转，**仅本接口返回**（列表为 null） |

`auditLogs[]`：

| 字段 | 说明 |
| --- | --- |
| `actorUserId` | 操作人账号 id（字符串） |
| `fromStatus` / `toStatus` | `draft/pending/on_sale/off_shelf/rejected` |
| `note` | 流转文案；驳回时为商家可见的驳回原因 |
| `createdAt` | `yyyy-MM-dd HH:mm` |

排序：`created_at DESC, id DESC`，最多 50 条。

---

## 4. `POST /api/v1/admin/products/{id}/audit`

### 请求体（只认这两个字段）

```json
{ "decision": "approve" }
{ "decision": "reject", "note": "主图与实物色差过大，请重新拍摄" }
```

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `decision` | string | 是 | `approve` / `reject`（兼容 `approved` / `rejected`） |
| `note` | string | 驳回必填 | trim 后非空；≤ **512** 字（`VARCHAR(512)`） |

服务端忽略 `status / shopId / actorUserId` 等白名单外字段。

### 状态机

```
pending --approve--> on_sale   （published_at 首次置位）
pending --reject --> rejected  （note 写入 product_review_status_log）
```

非 `pending` 源状态 → `409 / 40901`，包括：重复审核、并发审核、草稿未经提审、下架件未重提。

### 响应

`data` 为审核后的完整 `ProductManageVO`（含 `auditLogs`），前端据此展示结果态，不再额外请求详情。

---

## 5. 错误码与前端处置

| HTTP / code | 含义 | 前端处置 |
| --- | --- | --- |
| 401 / 40101 | 未登录或 token 失效 | `core/http` 清会话；页面提示重新登录 |
| 403 / 40301 | 非管理员 | 守卫已拦截；接口层仍提示「无权限」 |
| 403 / 40302 | step-up 缺失/过期/撤销 | `core/http` 统一提示并退回上一页，页面不再二次弹窗 |
| 400 / 40001 | 参数不合法（含驳回原因为空、note 超长、status 非白名单） | 就地显示服务端 message |
| 404 / 40401 | 作品不存在 | 详情页失败态 + 返回队列 |
| 409 / 40901 | 状态已变化 / 重复审核 | 提示「该作品已被处理，请刷新」并刷新详情 |
| 501 / 50100 | 接口未就绪 | 明确告知「审核接口尚未就绪」，**不显示成功** |
| 网络失败 | 超时/断网 | 失败态 + 重试，**绝不回退本地假数据** |

---

## 6. 待 A 线确认事项（不阻塞前端，但需在联调前拍板）

| 编号 | 事项 | 前端当前假设 |
| --- | --- | --- |
| Q1 | 三条路由目前是**工作区未提交**代码（`AdminProductAuditController` 等 4 个新文件 + `ProductManageService/VO/Mapper` 改动） | 以工作区实现为准对接；A 线提交后如有字段调整，只改 repository/decorate 一处 |
| Q2 | 列表 `page_size` 上限 100 | 前端固定 20，翻页累加 |
| Q3 | 列表是否始终返回 `sid/shopName` | 是；缺失时前端显示「店铺 #shopId」兜底 |
| Q4 | 是否需要「按店铺筛选」UI | 接口已支持 `shopId`，本期不做 UI（避免无店铺字典可选项） |
| Q5 | `note` 在 `approve` 时是否允许填写 | 允许；前端通过时默认不填，留空 |
| Q6 | 媒体 `url` 是否长期有效（本地媒体 / 对象存储签名） | 详情页按返回 url 直接渲染；若后续改签名 URL，需 A 线保证详情返回时即时有效 |
| Q7 | `auditLogs` 是否需要分页 | 本期取前 50 条，前端不做分页 |
| Q8 | 审核通过后 C 端可见性 | 依赖 `status=on_sale` 过滤，前端不做额外同步 |

---

## 7. 前端不做什么（边界）

- 不新增/改名任何后端路由，不请求 `/merchant/**` 代替审核接口。
- 不在本地数据源下伪造审核列表或审核成功：`local` 仓储一律抛 `UNSUPPORTED_LOCAL`。
- 不复制 `pages/workmanage`（匠人商品管理）：审核端只读 + 两个决策动作，状态机独立。
- 不修改 `SecurityPaths`、`contract-routes.json`、数据库与后端代码。

---

## 8. A 线自验证据（2026-11-13 15:43，隔离实例 18085）

来源：后端仓库 `docs/p3-product-audit-run.json`，27 PASS / 0 FAIL。与本前端假设直接相关的用例：

| 用例 | 结果 | 对前端的含义 |
| --- | --- | --- |
| A-01 未登录 / A-02 顾客 / A-03 匠人 | 401·403/40301 | 页面必须由 `adminGuard` 先挡，不能靠接口报错兜底 |
| A-04 管理员未 step-up | 403/40302 | `core/http` 统一提示并退回，页面不重复弹 |
| B-01 默认只返回 pending | total=3 | 列表默认 `status=pending` 正确 |
| B-02 不带 status 返回全部状态 | total=25 | 前端「全部」必须**不传** status（不能传 `all`） |
| B-05 分页不重复 | p1/p2 不同 id | `page` 从 1 开始、追加式加载可行 |
| B-06 非法状态 | 400/40001 | 前端状态白名单与后端一致 |
| C-03 重复通过 | 409/40901 | 重复操作防护必须有服务端兜底，前端预检只是少发请求 |
| C-04 驳回缺原因 | 400/40001 | 前端 trim 后非空校验与后端同口径 |
| C-10 并发审核 | 成功 1 / 冲突 5 | 前端在途锁 + 409 提示后刷新是正确处置 |
| C-09 作品不存在 | 404/40401 | 详情失败态文案 |

> 说明：以上是 A 线对**后端**的自验，不是本前端的联调结果；前端联调仍待 A 线提交代码、
> 提供可用环境后执行（见 §6-Q1）。

