# 执瓷 · 微信小程序（原型 v1.6.7）

> 景德镇陶瓷手作垂直平台 / **顾客 — 商家（匠人）— 平台 三方模式** / 一口价闪购 / 匠人独立店铺页 / 现代手作市集 UI / **完整优惠券系统** / **注册登录** / **广告位与关键词竞价**

本项目实现《执瓷 APP 第一期方案》的"闪购一口价"电商闭环，并依次完成六轮需求文档的调整：

- 《对 APP 调整的若干要求》：三方模式、统一广告位、店铺页、角色切换等；
- 《对 APP 调整的若干要求（二）》：16 项（评价 / 物流 / 售后 / 三级经营端 / 财务管理等）；
- 《APP 功能设计（三）》：9 项（个人资料 / 隐私设置 / 市集三级导航 / 标题栏精简等）；
- **Etsy 风格 UI 升级**：自定义 TabBar、分屏 Hero、匠人故事、图片价格签、购物车空态；
- **小程序调整 ⑤**：移除首页"按场景选购"，新增**完整优惠券系统**（顾客领取/使用 + 管理员发券 + 匠人范围设置）；
- **小程序调整 ⑥（本轮）**：新增**注册登录系统**（微信授权 / 手机号验证码）+ **后台广告位、推荐位管理与关键词竞价**。

- 微信开发者工具导入 `zhichi-miniapp` 即可运行（AppID 用 `测试号`）；
- 浏览器打开 `preview.html` 可看高保真视觉稿（**31 个页面板块**）。

## 平台模式：顾客 — 商家（匠人）— 平台 三方

| 角色 | 能力 |
| --- | --- |
| **顾客** | **注册登录（微信授权 / 手机号验证码）**、浏览/搜索作品、收藏作品与店铺、加购下单、**优惠券领取与使用**、物流跟踪、退换售后、评价与追评、收货地址、浏览足迹、联系平台客服 |
| **商家（匠人）** | 公司或个人**自由入驻开店**，独立店铺页（头像/封面/15s 视频/介绍图），**店铺管理 + 作品管理**（每件作品 10s 视频 + 图文），**自主设置优惠券适用范围**（接受/拒绝/限定场景工艺），接单消息，数据分析，**自主定价（无平台抽成）**，**关键词竞价投放入口** |
| **平台（管理员）** | 作品审核、匠人认证、**优惠券管理**（发券/上下架/统计）、**广告位与推荐位管理**（席位/预算/时段/人群）、**关键词竞价管理**（出价 × 质量分排名）、**今日营收与财务管理**（平台收入构成/商家结算打款/账单流水）、订单监控与售后仲裁 |

> 一个账号可在「我的」页切换三种身份视图，分别呈现对应功能。

## 页面清单（38 页）

```
pages/
├─ index/             首页（Hero + 匠人故事 + 本期推荐；Hero 与推荐位接入后台投放；顶部「首页」标题）
├─ category/          市集（三级导航：场景 → 器形 → 工艺；平时仅展示一级；顶部「市集」标题）
├─ detail/        作品详情（评价聚合 + 作品视频/介绍图 + 溯源；无创作过程记录）
├─ review/        评价作品（1-5 星 + 标签 + ≤9 图 + 匿名 + 追评）
├─ logistics/     物流详情（承运商 + 时间轴 + 签收）
├─ aftersale/     退换/售后（仅退款/退货退款/换货 + 五节点进度）
├─ cart/          购物车（相似推荐；顶部「购物车」标题）
├─ checkout/      确认订单（默认地址簿 + 平台托管；未登录拦截）
├─ orders/        订单（待发货/待收货/已完成/售后 全链路操作）
├─ profile/       我的（三角色权限隔离；登录状态条 + 管理员验证弹层；顶部「我的」标题）
├─ profile-edit/  个人资料（头像/昵称/性别/地区/生日/签名）★ 设计三新增
├─ privacy/       隐私设置（四开关 + 清空足迹 + 注销）★ 设计三新增
├─ favorites/     我的收藏（作品/店铺 + 相似作品推荐 + 店铺推荐）
├─ history/       浏览足迹（今天/昨天/更早；受隐私开关控制）
├─ address/       收货地址（增删改 + 默认地址 + 省市区）
├─ service/       平台客服（FAQ 分组 + 在线会话 + 电话/微信）
├─ settings/      设置（通知/清理缓存/退出）
├─ apply/         成为执瓷商家（个人/公司入驻 + 四步审核流程；主营场景，无窑口区块）
├─ shop/          商家店铺页（封面视频/头像/介绍图/搜索/留言/收藏）
├─ shopmanage/    店铺管理（15s 视频 + 介绍图 + 头像/封面更换）
├─ workmanage/    作品管理（每件 10s 视频 + 图文介绍）
├─ publish/       发布作品（自主定价 + 视频/图片上传）
├─ messages/      接单消息（咨询/订单/系统三类会话 + 未读角标）
├─ analytics/     数据分析（7/30 日 KPI + 趋势 + 热销 + 流量来源）
├─ finance/       财务管理（管理员：今日营收/收入构成/结算打款/流水）
├─ coupons/       我的优惠券（顾客：可领取/未使用/已使用/已过期）★ 调整⑤新增
├─ admin-coupons/ 优惠券管理（管理员：KPI + 券模板 CRUD + 上下架）★ 调整⑤新增
├─ artisan-coupons/ 优惠券设置（匠人：接受/拒绝/限定场景工艺）★ 调整⑤新增
├─ login/         注册登录（微信授权 / 手机号验证码 双 Tab）★ 调整⑥新增
├─ admin-ads/     广告位与推荐位管理（管理员：席位占用 + 投放 CRUD）★ 调整⑥新增
├─ admin-bid/     关键词竞价管理（管理员：出价 × 质量分排名）★ 调整⑥新增
├─ admin-orders/  订单监控（管理员：全平台总览 + 五类风控识别 + 人工标记）★ 调整⑧新增
├─ admin-dispute/ 售后仲裁（管理员：受理 → 裁决 → 结案 + 时间轴）★ 调整⑧新增
├─ admin-shops/   店铺资质管理（管理员：资质状态机 + 证照清单 + 年审）★ 调整⑧新增
├─ admin-category/ 类目与标签配置（管理员：场景/器形/工艺三级 + 标签库）★ 调整⑧新增
├─ admin-settings/ 平台设置（管理员：交易/结算/审核/风控/公告/运营开关，元数据驱动）★ 调整⑧新增
├─ admin-operations/ 运营日历与活动（管理员：月历 + 活动状态机 + 报名审核 + 效果回收）★ 调整⑨新增
└─ admin-announce/ 平台公告发布（管理员：定时发布 + 定向投放 + 阅读数据）★ 调整⑨新增
```

## 本轮调整⑧落实对照

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 完善订单监控 | 新增 `pages/admin-orders`。五类自动风控规则（超时未发货 / 大额订单 / 售后中 / 同址短时多单 / 地址异常）+ 人工标记（疑似刷单 / 人工标记 / 备注），风险三档 `normal / watch / high`；KPI 五宫格 + 五 Tab 筛选（带实时计数）+ 订单详情抽屉（商品行关联匠人 → 反查店铺）+ 人工干预（催发货 / 提醒买家 / 转仲裁 / 复制单号） |
| 2 | 完善售后仲裁 | 新增 `pages/admin-dispute`。仲裁单状态机 `pending → reviewing → resolved → closed`；四种裁决结论**支持买家 / 支持商家 / 部分退款 / 补发换货**（部分退款强制校验金额 > 0 且 ≤ 10 万）；完整处理时间轴 + 双方主张 + 举证材料 + 平台补充说明 + 超 24h 未受理高亮 |
| 3 | 店铺资质管理 | 新增 `pages/admin-shops`。资质状态机 `pending → approved / rejected`、`approved → auditing → approved / suspended`；五类证照清单（营业执照 / 法人身份证 / 工艺师证书 / 工作室产权 / 商标注册证）逐项显示已提交与否；搜索 + 六 Tab 筛选 + 快捷通过 + 常用驳回原因快填 |
| 4 | 类目与标签配置 | 新增 `pages/admin-category`。三级类目 **场景（一级）→ 器形（二级）→ 工艺（三级 + 细分）** 全量 CRUD + 启用停用；器形「至少保留一个」保护；独立标签库支持分组 / 热门 / 启用停用 / 分组筛选 |
| 5 | 平台设置（与个人设置区分） | 新增 `pages/admin-settings`，**独立存储键 `zhichi_platform_settings`**，与个人设置 `zhichi_settings` 完全隔离。页面顶部以「个人设置 VS 平台设置」对照卡明示差异；六大分组：交易规则 / 结算佣金 / 审核策略 / 风控阈值 / 平台公告 / 运营开关。参数实时反作用于订单监控（发货时限、大额阈值） |

### 平台设置 vs 个人设置（边界划分）

```
维度          个人设置 pages/settings            平台设置 pages/admin-settings
────────────────────────────────────────────────────────────────────────────────
存储键        zhichi_settings                    zhichi_platform_settings
面向对象      「我自己」                          「全平台所有用户与商家」
访问权限      任何登录用户                        仅平台管理员（需口令验证）
内容范围      通知偏好 / 隐私开关 / 账号安全      交易规则 / 结算佣金 / 审核策略
              / 浏览足迹 / 缓存清理               / 风控阈值 / 平台公告 / 运营开关
影响面        只影响当前账号                      影响全平台交易与商家经营
入口          我的 → 设置                        我的 → 管理员视图 → 平台运营 → 平台设置
```

- **参数联动**：平台设置里的「发货时限」「大额订单阈值」「短时多单判定次数」直接被 `utils/platform.js` 的风控引擎读取，改完立即反映到订单监控页的风险标签上。
- **数据层统一**：五个后台模块共用 `utils/platform.js`（独立于 `utils/orders.js` 与 `utils/auth.js`），存储键前缀统一 `zhichi_`，与个人设置互不干扰。

## 本轮调整⑥落实对照

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 添加用户的注册、登录功能，支持微信注册和手机号注册 | 新增 `utils/auth.js` 账号数据层 + `pages/login` 双 Tab 登录页；微信走 `wx.login` 派生 openid 并在本地登入，手机号走「发送验证码 → 校验 → 注册/登录」一体化流程；登录态写入 `app` 的 `zhichi_user`，全站统一读取 |
| 2 | 增加后台广告位、推荐位管理 | 新增 `utils/ads.js` 统一存储 + `pages/admin-ads`（双 Tab）；覆盖 5 个广告位与 3 个推荐位位置，含席位占用可视化、总/日预算、投放时段、目标人群、跳转目标、状态机（投放中/已暂停/待开始/已结束/预算耗尽）、曝光点击消耗打点 |
| 3 | 关键词竞价功能 | 新增 `pages/admin-bid`；竞价得分 = **出价 × 质量分**，得分高者排名靠前；支持精确/短语/广泛三种匹配、地域、日预算、落地页配置 |

## 本轮调整⑦落实对照

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 把"主营养场景"改成"主营场景"，去掉窑口区块 | `apply.wxml` 文案改为「主营场景」；删除整块「所属产区窑口」及其 6 个窑口选项，`apply.js` 同步移除 `region / regionName / regionOptions / pickRegion` 与对应提交校验 |
| 2 | 把市集的广告位都去掉，界面恢复成原来的样子 | `category` 移除搜索热词条、竞价结果提示条、信息流竞价广告卡三个区块，恢复为纯净的作品列表；同时清掉 `hotWords / bidWin / tapHot / tapBidCard` 状态方法与 `require('utils/ads')` 依赖，以及 `.hotwords / .bid-tip / .bid-card` 等样式。关键词竞价的后台管理能力保留在「我的 → 管理员」中 |
| 3 | 每个功能板块的最上方都加入该功能板块的名字 | 首页 / 市集 / 购物车 / 我的 四页最上方加入板块名称，统一使用全局 `.page-title` 样式（楷体 46rpx） |
| 4 | 顾客只能进顾客界面；申请入驻后才能切到匠人页面；管理员只能进管理员页面，且登录时要验证 | 角色切换按账号权限动态渲染（`auth.availableRoles`）：顾客仅 1 个视图、入驻通过后出现匠人视图、管理员账号需白名单 + 口令验证。详见下节 |

### 角色权限隔离设计

```
角色视图            准入条件                                   入口拦截
──────────────────────────────────────────────────────────────────────────────
顾客 customer      注册后的默认身份，无门槛                    —
匠人 artisan       已提交入驻申请且审核通过（isArtisan）        点「匠人」→ 弹窗引导去入驻
管理员 admin       ① 白名单账号（uid / phone / openid）       点「管理员」→ 弹出验证弹层
                  ② 通过管理员口令验证（session 记录验证态）   未验证不可进入
```

- **视图动态渲染**：`profile.onShow()` 依据 `auth.availableRoles(acc)` 过滤角色 Tab，未开通的视图**不会出现**；若当前 `role` 已失效则回落顾客视图。
- **登录时验证**：`pages/login` 在登录成功后检测 `auth.isAdminAccount()`，命中则直接弹出管理员口令验证弹层，验证通过才进入后台视图。
- **验证态隔离**：`adminVerifiedAt` 写入会话；**换账号登录会清空**，避免跨账号继承。
- **后台页双重守卫**：`pages/admin-ads`、`pages/admin-bid`、`pages/admin-orders`、`pages/admin-dispute`、`pages/admin-shops`、`pages/admin-category`、`pages/admin-settings` 的 `onLoad / onShow` 均调用 `guardAdmin()`，非管理员或未验证一律拦截并退回（即使直接跳 URL 也进不去）。
- **演示口令**：`ZC-ADMIN-8888`（`auth.ADMIN_CODE`，页面提供「点击填入」便于体验）。
- **管理员演示账号**：手机号 `13900000000`（昵称「执瓷平台运营」）。

### 内置角色演示账号

| 手机号 | 昵称 | 可用视图 |
| --- | --- | --- |
| `13800000001` | 青瓷客 | 顾客 |
| （微信 openid `o_seed_wechat`） | 窑火不熄 | 顾客 |
| `13900000000` | 执瓷平台运营 | 顾客 + 管理员（需口令验证） |


### 注册登录：数据层与流程

```
zhichi_accounts   账号表
  ├─ uid            账号 ID（A + 时间戳）
  ├─ phone          手机号（可为空，微信注册后绑定）
  ├─ openid         微信 openid（手机号注册的账号首次微信授权时写入）
  ├─ nickname / avatarText
  ├─ level / levelText / role / isArtisan / city
  └─ createdAt / lastLoginAt

zhichi_session    当前会话（uid + loginFrom + loginAt）
zhichi_sms        验证码（{ [phone]: { code, expireAt, sentAt } }）
```

**手机号注册/登录**：输入 11 位手机号 → `sendCode()` 生成 6 位码（有效期 5 分钟、60 秒重发间隔，原型期通过 `devCode` 在页面上回显便于演示）→ `verifyCode()` 校验 → `loginByPhone()` 未注册则自动建号（`isNew: true`），已注册则直接登入。

**微信注册/登录**：`wx.login()` 取 code → 本地派生稳定 openid（模拟 code2session）→ 可选 `getUserProfile` 补昵称头像（拒绝授权也放行）→ `loginByWechat()` 建号或登入。支持登录后 `bindPhone()` 把手机号绑到微信账号（已被占用的手机号会被拒绝）。

**登录态**：统一落 `app` 的 `zhichi_user`；退出登录时回落 `GUEST` 游客身份（昵称「景德镇匠人 · 阿瓷」），保证「我的」页不空白。

**页面接入**：首页/Hero、市集、结算、我的均校验登录态；`checkout.submit()` 未登录时弹窗引导并带 `redirect` 参数跳登录，登录成功后自动回跳原页。

### 广告位 / 推荐位：位置字典与投放模型

```
POSITIONS（位置字典，8 个）
  广告位   home_hero(3席) · home_banner_open(1席) · category_feed(4席)
           category_hotword(2席) · shop_top(1席)
  推荐位   home_rec · category_rec · shop_rec

zhichi_ads   统一存储，用 kind 区分 ad / rec / kw
  ├─ position / title / sub / cta / img / bg
  ├─ linkType(work|shop|page|none) / linkId / advertiser
  ├─ period(all|workday|weekend|holiday) / audience(all|new|member|artisan)
  ├─ startAt / endAt / budget / dailyBudget / weight
  ├─ impressions / clicks / spent / spentToday
  └─ enabled
```

**状态机** `statusOf()`：`running`（投放中）/ `paused`（已暂停）/ `pending`（待开始）/ `ended`（已结束）/ `exhausted`（预算耗尽）。

**席位占用** `occupancy(position)`：同一位置可投多条，按 `slots` 上限占位；管理页用圆点数组可视化「已占 / 剩余 / 已满」。

**预算消耗**：`track(id, 'impression' | 'click')` 打点，曝光 0.06 元 / 点击 0.8 元累加 `spent` 与 `spentToday`；消耗达总预算自动转 `exhausted`。管理页可「重置统计」清零。

### 关键词竞价：排名算法

竞价得分 = **出价（bid）× 质量分（quality）**，得分高者排名靠前：

| 关键词 | 匹配方式 | 出价 | 质量分 | 竞价得分 | 排名 |
| --- | --- | --- | --- | --- | --- |
| 柴烧主人杯 | 精确 | ¥3.2 | 8 | **25.6** | 第 1 位 |
| 柴烧主人杯 | 短语 | ¥2.6 | 6 | 15.6 | 第 2 位 |

- **匹配方式**：`exact` 精确 / `phrase` 短语 / `broad` 广泛（`bidWinner()` 按匹配方式筛选候选后取最高得分）；
- **管理页**：KPI（词数/消耗/均分）+ 热词预览 + 排序栏（排名/出价/消耗/质量分）+ 竞价公式可视化卡片（改价或改质量分时 `_scoreText` 实时联动）+ 快捷调价（±0.2，下限 0.1）；
- **前台落地**：市集页搜索命中时，`bidWinner()` 命中的广告以原生广告卡插到结果首位并标记 `_isAd` / `_bidId`，点击回传打点；页面顶部另设「热词条」直达搜索。

### 前台取数与回落策略

| 场景 | 方法 | 回落 |
| --- | --- | --- |
| 首页 Hero | `ads.homeHero(staticCards)` | 无投放时回落内置静态 Hero，保证不白屏 |
| 推荐位置顶 | `ads.applyRec(items, position)` | 只调整顺序不丢作品，未命中保持相对顺序 |
| 信息流插入 | `ads.injectFeed` | 按席位间隔插入广告卡 |
| 搜索竞价 | `ads.bidWinner(kwText)` | 无命中则不插入，列表保持原样 |

## 本轮调整⑤落实对照

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 首页去掉"按场景选购"，仅保留"匠人故事"和"本期推荐" | `pages/index/index.wxml` 移除整段"按场景选购"标题与场景卡片横滑、二级标签；index.js 删除 `selectScene/tapScene/tapSub/sceneList/subTags/activeScene/activeSub` 等状态与方法；首页推荐改为取 `works.slice(0, 8)`（最新上架） |
| 2 | 开发优惠券系统：后台管理员发券 / 顾客使用 / 匠人设置使用范围 | 新增 `utils/coupons.js` 三层存储（券模板 / 顾客券 / 匠人范围）+ `pages/coupons`（顾客）、`pages/admin-coupons`（管理员）、`pages/artisan-coupons`（匠人），结算页接入券选择与减免，三角色入口（我的/平台运营/商家服务） |

### 优惠券系统数据层

```
zhichi_coupon_templates   券模板（管理员创建/上下架）
  ├─ id           自动 CP + 时间戳
  ├─ type         full / discount / free（满减/折扣/无门槛）
  ├─ threshold    满减门槛（元）
  ├─ amount       减免额（元）或折扣值（90=9折）
  ├─ total / perUser  发行总量 / 单人限领
  ├─ startAt / endAt  有效期
  ├─ scene        适用场景 all/tea/dining/...
  ├─ craftSubs    适用工艺细分
  └─ enabled      上下架

zhichi_user_coupons       顾客已领券
  ├─ id / tplId
  ├─ claimedAt / usedAt / usedOrderNo

zhichi_shop_coupon_scopes 匠人对各券的范围设置
  └─ { [sid]: { [tplId]: { accepted, scenes, craftSubs, productIds, minThreshold } } }
```

### 业务流程

1. **管理员** 在「我的 → 管理员 → 平台运营 → 优惠券管理」新建券模板（券名/类型/面额/门槛/有效期/发行总量/适用范围），可上下架、编辑、删除；
2. **顾客** 在「我的 → 我的优惠券」领取平台券（自动过滤：已下架、已发完、超单人限领、过期），结算页自动列出当前订单可用券（按减免额排序），选择后实时计算减免并写入订单备注；
3. **下单核销**：支付成功后 `coupons.consume()` 核销顾客券，对应模板 `used++`；
4. **匠人** 在「我的 → 匠人 → 商家服务 → 优惠券设置」对每个平台券独立设置：是否接受 / 限定适用场景 / 限定工艺 / 设置本店铺更高门槛。

### 结算页集成

结算页新增「优惠券」区块：未选时展示「N 张可用」入口；选中后展示券面额与减免金额并自动更新合计；提交订单时校验可用性并核销。

## 《APP 功能设计（三）》落实对照

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 完善"个人资料" | 新增 `pages/profile-edit`：头像（相册/拍摄）、昵称、性别、所在地区（省市区选择器）、生日、个性签名；保存后经 `utils/profile.js` 同步「我的」页昵称与头像首字 |
| 2 | 完善"隐私设置" | 新增 `pages/privacy`：个性化推荐 / 陌生人可见收藏 / 浏览足迹记录 / 个性化广告四开关 + 清空浏览足迹 + 用户协议 + 注销账号；足迹开关实时生效于 `utils/history.js` |
| 3 | 作品图标上方英文字母取消 | 全面排查代码与封面图：作品卡片仅保留中文等级角标（认证/优选/大师），无任何英文字母/拼音缩写 |
| 4 | 市集导航重构 | 一级「场景」平时仅展示此级 → 选中场景展开二级「器形」（主人杯/盖碗…）→ 选中器形展开三级「工艺」（仅列出该器形下实际存在的工艺，可再选青花/釉里红等细分） |
| 5 | 市集购物车按钮取消 | `category.wxml` 搜索栏右侧购物车入口整体移除 |
| 6 | 「市集」标题栏取消 | `category.json navigationBarTitleText` 置空 |
| 7 | 「购物车」标题栏取消 | 页面内 `.cart-head` 区块与 `cart.json` 标题同步移除 |
| 8 | 「我的」标题栏取消 | `profile.json` 标题置空，角色切换直接顶起 |

## 《对 APP 调整的若干要求（二）》要点回顾

评价体系（详情页评分分布 + 全部评价 + 追评）· 物流时间轴 · 三类售后 · 市集精简 · 首页去品牌栏/购物车 · 详情页去创作过程记录 · 匠人端「店铺管理/作品管理」双管理 · 15s/10s 视频上传 · 接单消息 · 数据分析 · 管理员今日营收与财务 · 顾客客服/地址/足迹/收藏推荐 · 入驻申请页。全部 16 项已落地。

## 数据与工具层

- `data/products.js`：20 件作品 + 5 场景（含器形 subs）+ 6 工艺（含细分）+ 产区 + 材质 + 轮播 + 视频广告位；
- `data/shops.js`：16 家店铺（`getShop / getShopByArtisan / worksOfShop`）；
- `utils/`：store(购物车) · orders · favorites · shopStore(店铺收藏/留言) · address(地址簿) · history(足迹) · reviews(评价) · messages(会话) · aftersale(售后) · logistics(物流轨迹) · merchant(店铺/作品商家自定义层) · profile(个人资料) · coupons(优惠券：模板/领取/核销/范围) · **auth(注册登录：账号/会话/验证码)** · **ads(广告位/推荐位/关键词竞价)** · settings。

> 所有数据本地持久化（`wx.storage`），跨页实时同步；商家上传的店铺/作品素材通过 `utils/merchant.js` 覆盖层合并到内置数据。

## 本轮 UI 风格升级（参考 Etsy）

| 页面 | 关键变化 |
| --- | --- |
| **全局** | 背景升级为更干净的 `#F9F7F4`，卡片改为纯白 `#FFFFFF`、大圆角（28-36rpx）、柔和弥散阴影；新增 `custom-tab-bar` 组件，选中项为圆角胶囊 `#F3EAE4` |
| **首页** | 搜索栏右侧增加用户头像；Hero 改为左右分屏卡片（深色文字区 + 右侧大图 + CTA 胶囊按钮）；新增「按场景选购」横滑卡片与「匠人故事」大卡 |
| **市集** | 搜索栏带头像；三级导航（场景 / 器形 / 工艺）用白底描边胶囊；作品卡片去边框，价格签直接叠加在图片左下角 |
| **作品卡** | 统一大圆角、无边界阴影、等级角标 + 图片内价格签 |
| **购物车空态** | 居中插画、粗标题、副标题、单条深色 CTA「去市集逛逛」；下方推荐区价格签同样叠加在图内 |
| **结算条** | `bottom` 已抬高为 `calc(96rpx + env(safe-area-inset-bottom))`，避让自定义 TabBar |

## 设计语言

| 维度 | 值 |
| --- | --- |
| 主色 | `#B06550`（陶土）/ `#C87B5A`（陶红强调） |
| 暖砂底 | `#F6EEE2`（页面）/ `#FFFCF7`（卡片） |
| 文字 | `#3B322B`（墨）/ `#6B5E52`（棕）/ `#A99B8C`（米） |
| 认证分级色 | 认证 `#6E8B5E`  优选 `#4E7499`  大师 `#A67B22` |
| 字体 | 楷体（品牌/标题/匠人名）+ 系统无衬线（正文） |

## 一键运行

1. 微信开发者工具 → 导入项目，目录选 `zhichi-miniapp`；
2. AppID 选 `测试号`；勾选 `不校验合法域名`（原型期加载远端占位图）；
3. 默认入口 `pages/index/index`。

## v1.5.1 编译报错修复记录

| 问题 | 原因 | 修复 |
| --- | --- | --- |
| `artisan-coupons.wxml` 编译失败：`Bad value … unexpected token '.'` | WXML 绑定表达式**不支持函数调用**，模板里写了 `(editingTpl.amount/10).toFixed(1)`，同时对括号结果取成员也不被解析器接受 | 面值与样式类全部移到 JS 预计算（`_face` / `_faceCls` / `_typeText`），模板只做取值 |
| 同上页面还有 `coupons.typeText(...)` | 模板取不到模块作用域 | 改用预计算的 `editingTpl._typeText` |
| 打开「我的优惠券」必崩 | `onLoad` 中写成 `(opts && tab)`，`tab` 是未声明变量 | 改为 `(opts && opts.tab)` |
| 优惠券快捷卡显示空白 | `availableFor()` 返回的券没有 `_face` / `_name` 字段 | 在该函数内补齐 `_face` / `_name` / `_limitText` |
| 匠人设置的"使用范围"不生效 | `availableFor()` 未读取 `setScope` 数据 | 新增 `scopeContext()`，按店铺校验接受/场景/工艺/本店门槛，并在结算页给出提示 |
| 结算页选券回带无效 | 券页未处理 `from=checkout`，无人写入 `zhichi_pending_coupon` | 券页新增 `pickForOrder()`，选中后回带并自动抵扣 |

### 顺手补齐的派生字段（防同类回归）

**WXML 绑定里禁止出现函数调用**，只允许取值、三元、算术与 `indexOf`。需要 `toFixed` 之类的格式化，一律在 JS 里算好：

```js
// ✅ 正确：JS 预计算
const face = (Number(t.amount || 100) / 10).toFixed(1) + '折';
this.setData({ _face: face });
// ❌ 错误：模板里调用方法（编译不过）
// {{(item.amount/10).toFixed(1) + '折'}}
```

## 自检脚本（Node）

改完代码建议按顺序跑一遍，全部通过再进开发者工具：

```bash
node .validate.js      # JS 语法 / JSON / 页面四件套 / 事件处理函数 / require 路径（58 JS + 42 JSON + 36 页面）
node .wxml-check.js    # WXML 绑定表达式与标签闭合（38 文件 / 1488 表达式，拦截函数调用等非法写法）
node .smoke.js         # 数据层方法（地址/足迹/评价/售后/物流/商家/消息）
node .coupon-flow.js   # 优惠券三角色闭环：发券 → 领用 → 范围 → 抵扣 → 核销
node .pages-smoke.js   # 36 个页面 × 3 角色全量生命周期与关键交互（1100 项）
node .auth-ads-flow.js # 注册登录 + 广告位/推荐位 + 关键词竞价 + 角色权限隔离（18 小节）
node .admin-platform-test.js  # 平台五大后台模块（145 断言）
node .admin-orders-test.js    # 订单监控风控与人工标记（45 断言）
```

### v1.6.0 修复记录（自检发现）

| 问题 | 原因 | 修复 |
| --- | --- | --- |
| 管理端「重置统计」按钮点了没反应 | `resetStats()` 依赖 `update()` 白名单写库，但 `impressions/clicks/spent/spentToday` 不在 `EDITABLE` 里，被静默丢弃 | 新增 `STAT_FIELDS` 白名单并在 `update()` 中一并放行（统计字段既需打点累加也需清零） |
| 新建广告位时 `_slots` 派生字段被写进本地存储 | `create()` 的默认值里硬编码了 `_slots: pos.slots`，绕过了 `EDITABLE` 白名单 | 移除该字段（席位数一律由 `decorate()` / `positionOf()` 实时派生），并顺手把 `position` 默认值由硬编码 `'home_hero'` 改为 `pos.id` |

### v1.6.7 变更记录（管理员头部与数据看板精简）

| 位置 | 调整 | 说明 |
| --- | --- | --- |
| 管理员头部四格 | 标签由「作品待审 / 匠人待审 / 纠纷待处 / 售后工单」改为「**审核 / 售后 / 平台消息 / 系统通知**」 | 数字语义随之更新：审核 = 待审合计 25（作品 6 + 匠人 3 + 店铺 16）、售后 = 售后工单 5、平台消息 = 未读 15（商家消息 3 + 用户反馈 12）、系统通知 = 未读 7。新增 `admin.platMsg` 字段 |
| 管理员数据看板 | **取消 4 项清单区块**（待审作品 / 待认证匠人 / 待处理纠纷 / 入驻商家） | 看板收敛为「今日营收 + 今日订单 hero 卡」+「累计 GMV / 结算周期 行」；下方「① 审核中心」～「⑤ 平台配置」五组板块承担全部功能入口，**功能零丢失** |

**配套调整：**

- `pages/profile/profile.js` 新增 `onAdminAuditCenter()`（弹窗汇总作品/匠人/店铺三类待审）与 `admin.platMsg` 字段；头部「系统通知」复用既有 `goMessages()` 跳消息中心、「平台消息」走 `goAdminMessages()`。
- `pages/profile/profile.wxss` 删除已弃用的 `.ab-list` / `.ab-item` / `.ab-ico` / `.ab-l` / `.ab-n` 样式，`.ab-row` 的 `margin-top` 归零（原先靠清单撑开间距）。
- `preview.html` 追加「第六轮调整 · 管理员头部与看板精简」板块（调整前 / 调整后双机对照）。
- `.admin-platform-test.js` ⑧ 节断言重写：头部四个新入口逐项校验 + 四项旧措辞已清除；看板断言限定在「数据看板」区块内（避免误伤「审核中心」里的同名文案），确认 4 项清单已取消且 hero 卡与 GMV 行保留。

### v1.6.6 变更记录（页眉顶部留白修复）

| 问题 | 涉及文件 | 说明 |
| --- | --- | --- |
| 4 个 Tab 页搜索栏离胶囊过远，顶部多出约 95pt 空白 | `pages/index/index.json`、`pages/category/category.json`、`pages/cart/cart.json`、`pages/profile/profile.json` | **根因**：4 页同时存在**原生导航栏**（`navigationBarTitleText` 为空，但仍占满整条导航栏高度）与 `.nav-safe`（它也按胶囊位置预留了「状态栏 + 胶囊」整行高度），两套留白叠加。测得胶囊底边到搜索栏的间距为 95pt，恰等于 `导航栏底部余量 8 + nav-safe 83 + topbar 4`。**修复**：为 4 页加 `"navigationStyle": "custom"`（`pages/shop/shop.json` 已有同款范例），彻底去掉原生导航栏 |

**配套调整：**

- `app.wxss` 的 `.nav-safe` 增加 `padding-bottom: 48rpx`（+ `box-sizing: content-box`），把胶囊底边到首个内容的 **24pt 呼吸间距**统一收到安全区里，四个 Tab 页间距一次对齐；各页首元素不再自带顶部外边距（`index.wxss` 的 `.topbar` 去掉 `8rpx` 上内边距、`category.wxss` 的 `.searchbar` 去掉 `4rpx` 上外边距）。
- 间距值 48rpx 由设计稿反推：设计稿中胶囊高 32pt、胶囊底边到搜索栏顶边约 22–24pt，取整为 24pt。

**为什么之前没被发现：** `preview.html` 的页眉用 `.capsule-safe` 模拟安全区，它一直是紧凑的，所以**浏览器预览看着正常、真机却多出双倍留白**。本轮同步把 `.capsule-safe` 的高度由 44px 改为 62px（= 胶囊底边 38px + 24px 间距），并新增「33 页眉顶部留白修复」板块，含修复前 / 修复后对照。

**自检脚本同步：** `.validate.js` 新增第 6 节断言 —— **任何使用了 `.nav-safe` 的页面都必须设置 `navigationStyle:"custom"`**，否则直接报错（已验证：临时移除 `index.json` 的该字段可稳定复现报错）。该断言覆盖 4 个安全区页面。

### v1.6.5 变更记录（第六轮后台功能完善）

本轮把管理员后台**剩余的演示级入口全部落成真实页面**，并深化四个既有后台模块。全部改动由 `utils/platform.js` 数据层统一支撑（新增 40+ API），页面层只做渲染与交互。

| # | 要求 | 实现 |
| --- | --- | --- |
| 1 | 运营日历与活动 | **新建 `pages/admin-operations`**（4 文件）。月历网格（可翻月 / 带活动标记 / 点击查看当日）+ 活动状态机 `draft → enroll → review → online → ended`；新建/编辑活动（名称/类型/时间区间/名额/说明）；报名审核（多选 + 批量通过/驳回）；效果回收（成交额/参与数/曝光回填）；`profile.js` 的 `goAdminOperations()` 由 `wx.showModal` 演示弹窗改为真实 `wx.navigateTo` |
| 2 | 平台设置五组参数 | **重写 `pages/admin-settings`**，改为 **`platform.SETTINGS_GROUPS` 元数据驱动**。`type = bool / number / enum / text` 四类渲染器自动出控件；数字项的 `unit / min / max / step / hint` 全部读元数据（校验不再硬编码）；**补齐 5 个新参数**：`fullRefundOnly`（仅整单退款）、`autoSettle`（自动结算）、`rejectFreeze`（驳回冻结店铺）、`disputeEscalateHours`（售后自动升级时限）、`noticeScope`（公告默认定向）；新增 KPI 参数快照 + 组内条目计数 + 数字面板范围提示 + 关联跳转卡（→ 公告发布 / 类目配置） |
| 3 | 类目与标签配置 | **深化 `pages/admin-category`**。场景与工艺支持**排序上移/下移**；场景**标签关联面板**（差异比对后批量 bind/unbind）；**引用保护删除**（场景被器形或标签引用时弹出确认面板并说明影响面，而非静默删除）；标签库**批量管理**（批量启用/停用/设热门/移除）+ 引用数统计（`_usage` / `未被类目引用`） |
| 4 | 平台公告发布 | **新建 `pages/admin-announce`**（4 文件）。5 Tab（全部/已发布/定时/草稿/已撤回）+ 定向分布卡；**定时发布**（`flushScheduledAnnounces()` 在 `onLoad`/`onShow` 自动到点上线）+ 撤回/恢复；**定向投放**（全部/仅商家/仅顾客）+ 阅读数据；4 条**正文模板**（含 `{date}` / `{name}` / `{detail}` 占位符）；`profile.js` 的 `goAdminAnnounce()` 改为真实跳转 |
| 5 | 售后仲裁 | **重写 `pages/admin-dispute` js/wxml + 扩充 wxss**。**超时自动升级**（`escalateOverdue()`，超 24h 未受理置顶高亮）；**批量受理/结案**（多选 + 底部固定栏）；**争议原因分布**统计卡；**逐条举证材料**（来源/类型/备注）；**仲裁员备注**（5 个标签）；**裁决模板**（6 条，按争议原因自动推荐，同原因多条时优先"部分退款"并预填买家申请金额）；部分退款增加**不得超过买家申请金额**校验 |
| 6 | 店铺资质管理 | **重写 `pages/admin-shops` js/wxml + 扩充 wxss**。**证照到期预警**（90 天内到期置顶 + 到期待办卡，`qualifyExpiring()`）；**逐份证照独立审核**（5 类证照各自通过/驳回 + 驳回备注）；**批量通过**；**7 条驳回模板**快填；资质变更历史时间轴；信用分展示；必填证照缺失提示 |

**数据层（`utils/platform.js`）本轮新增：**

- **售后仲裁**：`DISPUTE_REASONS`（6 类）/ `VERDICT_TEMPLATES`（vt1–vt6）/ `NOTE_TAGS`（5 项）/ `DISPUTE_ESCALATE_HOURS`；`addArbNote` / `escalateOverdue` / `batchStartReview` / `batchClose` / `disputeReasonStats` / `resolveDispute`（含模板兜底 + `applyVerdictEffects`）/ `getCredit`
- **店铺资质**：`QUALIFY_DOC_META`（5 类证照 required/tip）/ `REJECT_TEMPLATES`（7 条）/ `QUALIFY_WARN_DAYS=90`；`setQualify` / `reviewDoc` / `batchApprove` / `qualifyExpiring`
- **类目与标签**：`sceneRefs` / `removeScene(force)`（引用保护）/ `moveScene` / `moveCraft` / `bindTag` / `unbindTag` / `tagUsage` / `batchTags` / `batchRemoveTags`
- **平台设置**：`defaultSettings()` 5 个新字段 + `SETTINGS_GROUPS`（5 组 22 项元数据）+ `settingsGroup()`
- **运营活动**：`ACTIVITY_STATUS`（5 态）/ `ACTIVITY_TYPES`（5 类）；`listActivities` / `createActivity` / `updateActivity` / `setActivityStatus` / `joinActivity` / `reviewJoin` / `batchReviewJoins` / `collectResult` / `activityStats`
- **平台公告**：`ANNOUNCE_STATUS` / `ANNOUNCE_TYPES` / `ANNOUNCE_SCOPES` / `ANNOUNCE_TEMPLATES`（4 条）；`listAnnounces` / `createAnnounce` / `publishAnnounce` / `withdrawAnnounce` / `restoreAnnounce` / `flushScheduledAnnounces` / `announceStats`

**页面注册：** `app.json` 由 36 页增至 **38 页**（新增 `admin-operations` / `admin-announce`），并把 `profile.js` 中两个残留的演示弹窗入口改为真实跳转。

**自检脚本同步：** `.admin-platform-test.js` 的 `④ 平台设置` 节由 12 项断言扩至 **50+ 项**（覆盖元数据五组齐全、逐组渲染项数、枚举切换、数字上下限来自元数据、5 个新增项开关、公告字数校验）；`[仲裁]` 节改为覆盖**推荐模板预填 + 手动改选放弃模板 + 金额校验 + 未选结论**四条路径；`[类目]` 节的场景删除改为兼容**引用保护确认面板**。运行 **8 个自检脚本全部通过**（60 JS / 44 JSON / 38 页面 / 40 WXML / 1911 个绑定表达式 / 1169 项生命周期检查）。

### v1.6.4 变更记录（第五轮界面调整）

| 要求 | 涉及文件 | 说明 |
| --- | --- | --- |
| ① 取消板块标题，搜索栏直接置顶 | `app.wxss`、4 个 Tab 页 `wxml`/`wxss` | 标题容器 `.page-title-bar` 改为纯安全区 `.nav-safe`（只保留 `--nav-h` 高度 + `--nav-top` 上边距，无内容、无居中）；四个 Tab 页删除 `<view class="page-title">首页/市集/购物车/我的</view>`。首页与市集的搜索栏（`.topbar` / `.searchbar`）紧随安全区，视觉上直接顶到胶囊下方。`.page-title-bar` 与 `.page-title` 样式保留，供无胶囊场景复用 |
| ② 管理员页面重复板块合并 | `pages/profile/profile.wxml` / `.wxss` / `.js` | 9 个板块 → **5 组**，功能零重复（详见下方对照表） |

**管理员板块合并对照（9 → 5）：**

| 合并后分组 | 收纳的入口 | 消除的重复 |
| --- | --- | --- |
| **① 审核中心** | 作品审核 / 匠人认证审核 / 店铺资质管理 + 三格统计 | 并入原「审核管理」；与看板的「待审作品 / 待认证匠人 / 入驻商家」解耦（看板保留概览口径，分组承担操作入口） |
| **② 交易与售后** | 订单全量监控 / 售后仲裁 / 售后工单处理 / 退款审核 / 物流异常件 + 三格统计 | 并入原「交易与纠纷」+ 上轮新增的「售后与订单」两块 |
| **③ 财务结算** | 今日/本周/待结算三格 + 营收账单 / 商家结算打款 / 入驻商家与资质 | 原「财务管理」；合并原「平台运营 → 店铺资质」 |
| **④ 消息与运营** | 系统通知 / 商家消息 / 用户反馈 / 平台公告 / 运营日历 + 优惠券 / 广告位 / 关键词竞价 / 数据报表 | 并入原「后台消息」+ 原「平台运营」 |
| **⑤ 平台配置** | 类目与标签配置 / 平台设置 | 原「平台运营」中的配置类入口独立成组 |

**其他调整：**
- 头部 `me-stats` 拆为两支：顾客 / 匠人沿用原三方统计；管理员改为**待办性质**四项（作品待审 / 匠人待审 / 纠纷待处 / 售后工单）。与看板的区别在于**口径不同**——看板展示平台总量（待审作品 / 待认证匠人 / 待处理纠纷 / 入驻商家），头部展示本人待办，故不构成重复。
- 新增 `data.admin.auditTotal: 25`（待审合计），供「审核中心」右上角显示。
- 新增 `.admin-todo` 样式（管理员待办条字号收一档，适配四项）。

**自检脚本同步更新：**
- `.auth-ads-flow.js` 的 `[14c]` 由「各板块顶部有板块名称」改为「标题已取消 + 顶部安全区存在 + 搜索栏紧随安全区」共 10 项断言。
- `.admin-platform-test.js` 新增 `⑧ 管理员主页板块去重` 共 19 项断言：逐一校验 8 个功能标签在管理员分支**仅出现一次**、旧分组名已消失、新 5 组标题就位、头部已去除收藏类。**该断言在首次运行时即捕获到「订单监控」仍重复 2 次**（分组标题右侧的快捷入口与新菜单项撞名），已改为「订单全量监控」修复。

### v1.6.3 变更记录（第四轮界面调整）

按三张设计稿完成三项界面调整：

| 要求 | 涉及文件 | 说明 |
| --- | --- | --- |
| ① 平台数据栏紧凑化 | `pages/profile/profile.wxml` / `.wxss` | 「待审作品 / 待认证匠人 / 待处理纠纷 / 入驻商家」由 2×2 大宫格（`.ab-grid` + `.ab-item` width 48%）改为**紧凑纵列**（`.ab-list` + `.ab-item` 单行 flex）：图标 + 标签在左、数值 `margin-left:auto` 右对齐；圆角 14rpx、行内边距 14rpx 20rpx，一屏可完整看完 |
| ② 板块名称与胶囊同栏居中 | `app.wxss`、`utils/navbar.js`（新建）、4 个 Tab 页 `wxml`/`wxss`/`js` | 新增 `.page-title-bar` 容器（flex 居中 + `height:var(--nav-h)` + `margin-top:var(--nav-top)` + `padding-right:var(--nav-right)`）；`utils/navbar.js` 用 `wx.getMenuButtonBoundingClientRect()` 算出胶囊的 `top` / `height` / 右侧预留宽，以 CSS 变量内联注入 `style`。标题字号 46rpx → 40rpx；4 个 Tab 页 `.page` 上内边距归零交由标题栏承担 |
| ③ 管理员后台栏目重构 | `pages/profile/profile.wxml` / `.wxss` / `.js` | 头部**去掉**「收藏作品 / 收藏店铺」统计与右侧 🔍 搜索图标（`.me-qr` 样式一并删除），改为平台口径「待审作品 / 待处理纠纷 / 今日订单」；新增「**售后与订单**」板块（售后工单 / 退款审核 / 物流异常件 / 订单全量监控）与「**后台消息**」板块（系统通知 / 商家消息 / 用户反馈 / 平台公告发布 / 运营日历） |

**新增接口（`utils/navbar.js`）：**

```js
const navbar = require('../../utils/navbar');
// 在 onLoad / onShow 中调用一次即可，安全区样式写入 data.navStyle
navbar.sync(this);
```

- `titleBarStyle()` —— 主路径走 `wx.getMenuButtonBoundingClientRect()`；接口不可用时回落 `statusBarHeight + 44px` 标准导航栏推算，保证低版本基础库不塌陷。
- 右侧预留宽取「胶囊宽度 + 屏幕右间隙 × 2」，等价于左右各预留一个胶囊宽度，使文字**视觉落在整屏中心**且绝不被胶囊压住。

**设计取舍记录：** 微信胶囊按钮为系统原生控件、位置固定不可移动，因此「与分享 / 关闭按钮同一栏居中」实现为**标题行的垂直几何与胶囊对齐（top / height 一致）+ 水平居中（左右对称预留）**。

### v1.6.2 变更记录

| 模块 | 文件 | 说明 |
| --- | --- | --- |
| 数据层 | `utils/platform.js`（新建，~800 行） | 五个后台模块的统一存储层，键：`zhichi_platform_orders` / `zhichi_disputes` / `zhichi_shop_qualify` / `zhichi_category_config` / `zhichi_platform_settings`；含 `ensureSeed()` 种子（16 家店铺资质、3 条仲裁单、三级类目、平台设置） |
| 订单监控 | `pages/admin-orders/` | 五类风控 + 三档风险 + 人工标记 + 详情抽屉 |
| 售后仲裁 | `pages/admin-dispute/` | 四态状态机 + 四种裁决 + 时间轴 + 平台说明 |
| 店铺资质 | `pages/admin-shops/` | 五态状态机 + 五类证照 + 搜索筛选 + 快捷通过/驳回 |
| 类目标签 | `pages/admin-category/` | 三级类目 CRUD + 标签库（分组/热门/启停） |
| 平台设置 | `pages/admin-settings/` | 六分组参数 + 与个人设置对照卡 + 数字校验面板 |
| 接入 | `app.json` / `pages/profile/` | 注册 5 个页面；`profile` 管理员面板 5 个入口由 toast 改为真实跳转，平台设置改指 `admin-settings`（原误指个人设置 `settings`） |

**自检发现的修复：**

| 问题 | 原因 | 修复 |
| --- | --- | --- |
| 部分退款裁决始终不生效 | `confirmVerdict()` 中兜底校验写成 `amt > Number(d.amount) * 10`，而仲裁单本身没有 `amount` 字段（只有 `refundAmount`），任何正值都被判为「金额明显异常」 | 改为固定上限 `amt > 100000` 才拦，正常居间退款金额可通过 |
| 平台设置首次读取不落库 | `loadSettings()` 只做 `Object.assign(defaults, saved)` 返回副本，从不写存储，与 `loadCategory()` 的「首次访问即落库」行为不一致 | 无存档时写入默认值再返回，保证平台设置的独立存储键一开始就存在，便于与个人设置区分管理 |
| 订单监控商品行取 `sid` 报空 | 购物车项字段为 `id/title/price/cover/hue/level/artisan/count/checked`，**没有店铺 `sid`** | 改为按作品 `id` 反查 `works` 拿 `artisan.name`，再经 `getShopByArtisan()` 取店铺 |

## 浏览器预览

直接打开 `zhichi-miniapp/preview.html`（或本地服务 `http://127.0.0.1:8123/preview.html`），共 **33 个板块**，顶部锚点导航直达：
三方模式 · 首页 · 市集（三级导航双屏）· 作品详情 · 评价 · 物流 · 售后 · 购物车 · 订单 · 我的 · 个人资料 · 隐私设置 · 商家店铺 · 店铺管理 · 作品管理 · 接单消息 · 数据分析 · 财务管理 · 收藏 · 客服 · 地址 · 足迹 · 入驻 · 发布 · 结算 · 设置 · 注册登录 · 广告位管理 · 关键词竞价 · **第四轮界面调整**（平台数据紧凑化 / 胶囊同栏标题 / 管理员后台栏目重构）· **第五轮界面调整**（标题取消搜索栏置顶 / 管理员板块去重）。
