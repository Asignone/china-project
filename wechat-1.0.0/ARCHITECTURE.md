# 执瓷小程序 · 前端数据层改造说明

> 目标：把「页面直接读 `data/`、直接调 `utils/*`（读写 Storage）」改为
> **page → service → repository**，本地模拟数据与正式后端接口按运行模式自动切换。
> WXML 结构与视觉样式保持不变，页面 JS 只保留渲染与交互。

## 1. 分层

```
pages/            只做渲染 + 交互；不出现 Storage、不出现 wx.request、不出现种子数据
  ↓
services/         业务编排：金额口径、状态机、券可用性、推荐打分、跨域聚合（我的页 / 详情页）
  ↓
repositories/     数据访问：一个领域一份契约，local / remote 两套实现
  ↓
config + core/    数据源开关、请求封装、本地存储、模拟网络语义、格式化、提示
```

### 目录

| 路径 | 职责 |
| --- | --- |
| `config/env.js` | 运行模式 → 数据源映射、API Base、超时、调试开关 |
| `core/http.js` | `wx.request` 封装：baseURL、Bearer token、统一错误码、401 处理 |
| `core/storage.js` | 本地存储统一入口（深拷贝、默认值、异常兜底） |
| `core/mock.js` | 本地实现的"网络语义"：统一返回 Promise，可配置模拟延迟 |
| `core/format.js` | 日期 / 金额 / 万级数字格式化 |
| `core/feedback.js` | 统一 toast 与错误提示 |
| `repositories/*.repository.js` | 领域仓储，导出 `{ local, remote }` |
| `repositories/index.js` | 装配层：按当前数据源返回实现（getter 惰性取值） |
| `services/*.service.js` | 业务服务，页面唯一依赖 |

### 为什么本地实现也返回 Promise

`repository` 的读接口一律返回 Promise（本地用 `core/mock.js` 包一层）。
这样从 `local` 切到 `remote` 时，service 与页面代码零改动，也不需要维护两套写法。

## 2. 数据源切换

`config/env.js` 的判定顺序（先命中先返回）：

0. **正式版隔离**：`release` 下强制 `remote`，本地模拟数据不允许上线上
1. **运行时覆盖**：`wx.setStorageSync('zhichi_data_source', 'local' | 'remote')` —— 优先级最高，改完立即生效
2. 常量写死：`FORCE_DATA_SOURCE`（联调临时用，提交前置空）
3. 运行模式映射：

| 运行模式 `envVersion` | 数据源 | 后端地址 |
| --- | --- | --- |
| `develop`（开发版） | `remote` | `API_BASE_URL`（唯一标准配置，见下） |
| `trial`（体验版） | `remote` | `API_BASE_URL` |
| `release`（正式版） | `remote` | `API_BASE_URL` |

> 一套系统原则（W8）：所有运行模式默认 `remote`，共用同一个 `API_BASE_URL`。
> 本地 mock 仅作为「开发调试」面板里显式开启的调试模式，不进入默认链路。

### 一键切换（推荐）

小程序内 **我的 → 设置 → 开发调试**：

- 分段开关直接切「本地模拟 / 后端接口」，一键生效（切完自动回首页，并清空登录态）；
- 调试面板（`pages/debug/debug`）可切接口地址：本机 `127.0.0.1` / 局域网 / 自定义，
  并存到本机 `zhichi_api_base`；带「连通性检测」（`GET /catalog/categories`）与「恢复默认」；
- 正式版（`release`）下该入口不展示，且 `setDataSource('local')` 会被拒绝。

### 关于后端地址（唯一入口）

`config/env.js` 里的 `API_BASE_URL` 是全项目唯一的后端地址配置入口：

- 本地开发就用它（当前 `http://192.168.1.6:8080/api/v1`，电脑局域网 IP）；
- **部署上线时只改这一行**，替换为客户的正式 HTTPS 域名（如 `https://api.zhichi.com/api/v1`）；
- 所有请求、图片、上传、下载地址统一由 `core/http.js` 从这里取，代码里无其它硬编码地址；
- 开发者工具 / 真机调试可临时改成 `http://127.0.0.1:8080/api/v1`（真机调试走电脑代理）；
- **手机扫码预览**：`127.0.0.1` 指的是手机自己，必须用电脑的局域网 IP；
- 局域网 IP 必须是真实网卡地址，VMware 的 `VMnet1/VMnet8`（192.168.23.1 / 192.168.141.1）手机连不上；
- 手机与电脑同一 WiFi，且 Windows 防火墙放行 8080。

### 注意

- 开发者工具需勾选「不校验合法域名」才能直连 `http://` 本地端口；
- 正式环境必须在小程序后台把域名加入 **request 合法域名**，且为 HTTPS；
- **remote 请求失败不回退 local**：错误直接抛 `ApiError`（`offline: true`），
  页面提示「服务器暂时无法连接，请稍后重试」。本地模拟数据与真实业务数据严格隔离；
- 切换数据源会清空 `zhichi_token` / `zhichi_user`，两个数据源的身份互不通用；
- 本地实现人为延迟默认 0ms，需要看骨架屏/loading 时：
  `wx.setStorageSync('zhichi_mock_latency', 300)`。

## 3. 接口契约（remote 实现）

响应体约定：`{ code: 0|200, message, data }`，`code` 非 0/200 视为业务错误。
鉴权：登录后 `core/http` 自动附加 `Authorization: Bearer <token>`。

| 领域 | 方法与路径 | 对应数据模型 |
| --- | --- | --- |
| 类目 | `GET /catalog/categories` | `catalog_category` / `catalog_tag` |
| 作品 | `GET /products`、`GET /products/{id}`、`GET /products/similar` | `product` / `product_media` / `product_attribute` |
| 店铺 | `GET /shops`、`GET /shops/{sid}`、`GET /shops/{sid}/products` | `shop` / `shop_profile_media` |
| 购物车 | `GET/PUT /cart`、`POST /cart/items`、`PATCH/DELETE /cart/items/{id}` | `user_cart` / `user_cart_item` |
| 订单 | `GET /orders`、`POST /orders`、`GET /orders/{no}`、`POST /orders/{no}/status`、`PATCH /orders/{no}` | `orders` / `shop_orders` / `order_item` |
| 物流 | `GET /orders/{no}/logistics` | `shipment` / `shipment_track` |
| 地址 | `GET/POST /addresses`、`PATCH/DELETE /addresses/{id}`、`POST /addresses/{id}/default` | `user_address` |
| 优惠券 | `GET /coupons/templates`、`GET /coupons/mine`、`POST /coupons/{id}/claim`、`POST /coupons/mine/{id}/consume` | `coupon_template` / `user_coupon` |
| 券范围 | `GET /shops/{sid}/coupon-scopes`、`PUT /shops/{sid}/coupon-scopes/{tplId}` | `shop_coupon_policy` |
| 收藏 | `GET/POST /favorites`、`DELETE /favorites/{type}/{id}` | `user_favorite` |
| 足迹 | `GET/POST/DELETE /history` | `user_browse_history` |
| 会话 | `GET /conversations`、`GET /conversations/{id}`、`POST /conversations/{id}/messages` | `conversation` / `message` |
| 评价 | `GET /products/{id}/reviews`、`POST /reviews` | `product_review` |
| 售后 | `GET/POST /aftersales`、`POST /aftersales/{no}/status` | `aftersale_request` |
| 账号 | `POST /auth/sms-code`、`POST /auth/login/phone`、`POST /auth/login/wechat`、`GET /auth/session`、`POST /auth/logout` | `user_account` / `user_identity` |
| 我的 | `GET /me/profile`、`PATCH /me/profile` | `user_profile` / `user_privacy_setting` |
| 广告 | `GET /ads/home/hero`、`GET /ads/live`、`POST /ads/events` | `ad_campaign` / `ad_event` |
| 店铺装修 | `PATCH /shops/{sid}`、`PATCH /products/{id}` | `shop` / `product_media` |

金额口径（下单）：`goods_amount - discount_amount + shipping_fee = payable_amount`，
一次结算拆成「平台主订单 + N 个店铺子订单 + 商品行快照」，与数据模型第 3.3 节一致。

## 4. 页面改造范围

已改为调用 service（WXML 未动）：

- 顾客端：首页、市集、购物车、作品详情、结算、订单、收藏、优惠券、足迹、地址、消息、客服、售后、评价、物流、登录、入驻、资料、隐私
- 匠人端：店铺管理、作品管理、券范围、经营看板
- 平台端：财务页（仅订单来源改为 service，其余仍是演示基数）

**尚未改造**：`pages/admin-*` 九个后台页仍直接使用 `utils/platform.js`、
`utils/ads.js`、`utils/coupons.js`。原因是这些页对应的是运营后台，
需要先定后台 RBAC 与操作审计接口；当前本地实现与前台共用同一份 Storage，
数据互通不受影响，下一阶段可平移为 `repositories/admin.*` + `services/admin.*`。

`pages/index/index.js` 仍引用 `data/products.js` 的 `heroCards`，仅作为
"后台无投放时的静态兜底素材"，不构成数据源。

## 5. 兼容与迁移说明

- 本地仓储沿用原 `utils/*` 的存储键（`zhichi_cart`、`zhichi_orders`、`zhichi_coupons_*` …），
  因此后台页与前台在同一份数据上读写，不出现"前台下的单后台看不到"。
- 订单记录保留原型字段 `amount` / `address` / `products`，同时新增
  `goodsAmount` / `discountAmount` / `payableAmount` / `shopOrders` / `addressDetail`，
  逐步向数据模型字段靠拢。
- 已知待办（对齐数据模型第 5 节）：
  1. 本地缓存尚未按 `user_id` 隔离（远程由 token 过滤，天然隔离）；
  2. 媒体文件仍存 `tempFilePath`，正式环境需"先上传对象存储、再保存 key"；
  3. 支付为模拟态，正式接入微信支付后由 `requestPayment` 回调驱动订单状态；
  4. 后台运营 9 页待迁移（见上）。

## 6. 自检脚本

```bash
node .validate.js      # 语法 / JSON / 页面文件 / 事件处理函数 / require 路径 / 安全区
node .wxml-check.js    # 44 个 WXML 的绑定表达式与标签闭合
node .pages-smoke.js   # 39 个页面 × 3 个角色，全生命周期 + 关键交互（已支持 async）
node .t08-cache.js     # 缓存按用户/公共/dev 分区隔离（登录态、step-up 不落公共缓存）
node .w6-1-user-writes-test.js  # 用户侧两条写（撤回申请、删除素材）的前端契约
```

**环境自检不再用脚本：** 数据源 local/remote 切换与「接口地址覆盖」已在 2026-11-17 全端整改中删除，
小程序只有 `config/env.js` 的 `API_BASE_URL` 一个地址、只有真实后端一种数据源。
运行期连通性请用小程序内「设置 → 环境自检」页（只读，发起 `GET /catalog/categories` 探测）。

历史脚本（`.env-switch.js`、`.data-flow.js`、`.content-flow.js`、`.settings-flow.js`、
`.product-admin-test.js`、`.product-review-test.js`、`.g8-gate.js`）已归档到
`docs/legacy-scripts/`，原因见该目录 README。
