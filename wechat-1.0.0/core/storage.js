// core/storage.js — 本地存储统一入口（T0-8：三类作用域 + 归属隔离）
//
// ── 为什么要有这一层 ──────────────────────────────────────────────
// 改造前所有模块直接 `wx.getStorageSync('zhichi_cart')`，全机共用一份 key：
// 同一台设备上换账号登录，B 会直接读到 A 的购物车、收藏、地址、订单。
// 本层把"是谁的数据"变成 key 的一部分，任何模块都必须经过这里。
//
// ── 三类作用域（唯一口径，新增 key 必须登记到 KEY_SCOPE）──────────────
//   private : 属于某个登录用户 → `zhichi:u{uid}:{name}`；未登录时归 `u0`（游客）
//   public  : 与身份无关的内容   → `zhichi:pub:{name}`（公告/广告/类目/店铺装修…）
//   device  : 本机运行态         → `zhichi:dev:{name}`（数据源、接口地址、会话、验证码…）
//
// 判定原则（重要）：
//   · 只有"公开内容"才允许进 public；拿不准一律 private —— 漏隔离的代价是串号，多隔离只是多占空间；
//   · 权限/身份**永远不**从本层读取当作可信来源：step-up 状态只认服务端（GET /auth/admin-verify）。
//
// ── 兼容与迁移 ──────────────────────────────────────────────────
//   旧的平坦 key（`zhichi_cart`）仍可读写：`get('zhichi_cart')` 会映射到当前作用域的新 key；
//   `migrateLegacyKeys()` 在 app.onLaunch 执行一次，把旧 key 的值搬到新 key 后删除旧 key。
//   登录/登出/切数据源只动 private 作用域，public 与 device 一律保留。

/* ============================================================
 * 0. 作用域与 key 登记表
 * ============================================================ */

const SCOPES = { PRIVATE: 'private', PUBLIC: 'public', DEVICE: 'device' };

const PREFIX = 'zhichi';
const GUEST_UID = '0';

// 逻辑名（去掉 zhichi_ 前缀）→ 作用域。**新增缓存必须在这里登记**，否则默认按 private 处理。
const KEY_SCOPE = {
  // —— 私有：属于当前登录用户 ——
  cart: SCOPES.PRIVATE,
  favs: SCOPES.PRIVATE,
  shop_favs: SCOPES.PRIVATE,
  orders: SCOPES.PRIVATE,
  address: SCOPES.PRIVATE,
  history: SCOPES.PRIVATE,
  reviewed_orders: SCOPES.PRIVATE,
  msg_threads: SCOPES.PRIVATE,
  shop_msgs: SCOPES.PRIVATE,
  aftersale: SCOPES.PRIVATE,
  user_coupons: SCOPES.PRIVATE,
  pending_coupon: SCOPES.PRIVATE,
  pending: SCOPES.PRIVATE,
  profile: SCOPES.PRIVATE,
  privacy: SCOPES.PRIVATE,
  settings: SCOPES.PRIVATE,
  shop_apply: SCOPES.PRIVATE,
  platform_orders: SCOPES.PRIVATE,
  disputes: SCOPES.PRIVATE,
  // P1：当前操作的店铺（一人多店时由用户选择；绝不由"第一家"兜底）
  current_shop: SCOPES.PRIVATE,

  // —— 公开：与身份无关的内容 ——
  reviews: SCOPES.PUBLIC,
  work_custom: SCOPES.PUBLIC,
  shop_custom: SCOPES.PUBLIC,
  shop_qualify: SCOPES.PUBLIC,
  shop_credit: SCOPES.PUBLIC,
  shop_coupon_scopes: SCOPES.PUBLIC,
  coupon_templates: SCOPES.PUBLIC,
  category_config: SCOPES.PUBLIC,
  platform_settings: SCOPES.PUBLIC,
  activities: SCOPES.PUBLIC,
  announces: SCOPES.PUBLIC,
  ads: SCOPES.PUBLIC,

  // —— 本机：运行态与会话材料（登出/切源时单独清理，不按用户隔离）——
  session: SCOPES.DEVICE,
  token: SCOPES.DEVICE,
  user_no: SCOPES.DEVICE,
  user: SCOPES.DEVICE,
  accounts: SCOPES.DEVICE,   // 本地模式的"账号库"（相当于服务端），不是某个人的缓存
  sms: SCOPES.DEVICE,
  // 以下三个键是 2026-11-17 之前「数据源切换 / 接口地址覆盖 / mock 延迟」留下的，
  // 运行链路已无任何读写点；保留作用域登记只为让旧设备上的残留键仍按 DEVICE 归属，
  // 能被「设置 → 清理缓存」一并带走，不会因未登记而误判为用户私有数据。
  data_source: SCOPES.DEVICE,
  api_base: SCOPES.DEVICE,
  mock_latency: SCOPES.DEVICE
};

const LEGACY_PREFIX = 'zhichi_';

/** 'zhichi_cart' / 'cart' / 'zhichi:u1:cart' → 逻辑名 'cart' */
function logicalName(key) {
  let k = String(key == null ? '' : key);
  if (k.indexOf(PREFIX + ':') === 0) {
    const parts = k.split(':');
    k = parts[parts.length - 1];
    return k;
  }
  if (k.indexOf(LEGACY_PREFIX) === 0) k = k.slice(LEGACY_PREFIX.length);
  return k;
}

function scopeOf(key) {
  const name = logicalName(key);
  return KEY_SCOPE[name] || SCOPES.PRIVATE;   // 未登记 → 按私有处理（fail-safe）
}

/* ============================================================
 * 1. 会话与当前用户
 * ============================================================ */

function rawGet(key) {
  try {
    const v = wx.getStorageSync(key);
    return v === '' ? undefined : v;
  } catch (e) {
    return undefined;
  }
}

function rawSet(key, value) {
  try { wx.setStorageSync(key, clone(value)); } catch (e) { /* 写满时静默失败 */ }
  return value;
}

function rawRemove(key) {
  try { wx.removeStorageSync(key); } catch (e) { /* 忽略 */ }
}

/**
 * 当前登录用户 id；未登录返回 '0'（游客作用域）。
 *
 * 来源优先级：
 *   1. 本机会话 `zhichi:dev:session`（local 模式 utils/auth 写入）
 *   2. 当前用户对象 `zhichi:dev:user`（remote 模式只写 user，没有本地 session）
 * 两者都兼容迁移前的平坦 key，保证升级后首次启动就能算对归属。
 */
function currentUserId() {
  const s = rawGet(deviceKey('session')) || rawGet(LEGACY_PREFIX + 'session');
  let uid = s && s.uid ? s.uid : '';
  if (!uid) {
    const u = rawGet(deviceKey('user')) || rawGet(LEGACY_PREFIX + 'user');
    uid = (u && (u.uid || u.id)) || '';
  }
  return sanitizeUid(uid) || GUEST_UID;
}

/** uid 只允许出现在 key 的固定段里，做一次白名单清洗，避免 ': ' / ':' 破坏 key 结构。 */
function sanitizeUid(uid) {
  return String(uid == null ? '' : uid).replace(/[^A-Za-z0-9_-]/g, '').slice(0, 48);
}

/* ============================================================
 * 2. 物理 key
 * ============================================================ */

function privateKey(uid, name) {
  return PREFIX + ':u' + (sanitizeUid(uid) || GUEST_UID) + ':' + name;
}

function publicKey(name) {
  return PREFIX + ':pub:' + name;
}

function deviceKey(name) {
  return PREFIX + ':dev:' + name;
}

/** 逻辑 key → 当前应当读写的物理 key */
function physicalKey(key) {
  const name = logicalName(key);
  const scope = scopeOf(name);
  if (scope === SCOPES.PUBLIC) return publicKey(name);
  if (scope === SCOPES.DEVICE) return deviceKey(name);
  return privateKey(currentUserId(), name);
}

/* ============================================================
 * 3. 三套作用域 API（显式指定作用域时用它们）
 * ============================================================ */

function makeStore(scope, uid) {
  const keyOf = (name) => {
    const n = logicalName(name);
    if (scope === SCOPES.PUBLIC) return publicKey(n);
    if (scope === SCOPES.DEVICE) return deviceKey(n);
    return privateKey(uid || currentUserId(), n);
  };
  return {
    scope,
    keyOf,
    get(name, fallback) {
      const v = rawGet(keyOf(name));
      if (v === undefined || v === null) return clone(fallback);
      return clone(v);
    },
    set(name, value) { return rawSet(keyOf(name), value); },
    remove(name) { return rawRemove(keyOf(name)); },
    has(name) { return rawGet(keyOf(name)) !== undefined; },
    keys() { return listKeys().filter((k) => k.indexOf(keyOf('')) === 0).map(logicalName); },
    clear() { return clearScope(scope, uid); }
  };
}

/** 当前用户的私有缓存（可传 uid 清别人的，仅用于测试/运维） */
function privateStore(uid) { return makeStore(SCOPES.PRIVATE, uid); }
/** 公共内容缓存（跨账号共享） */
function publicStore() { return makeStore(SCOPES.PUBLIC); }
/** 本机运行态（数据源、接口地址、会话、验证码…） */
function deviceStore() { return makeStore(SCOPES.DEVICE); }

/* ============================================================
 * 4. 通用读写（按登记表自动选作用域）
 * ============================================================ */

function get(key, fallback) {
  const v = rawGet(physicalKey(key));
  if (v === undefined || v === null) return clone(fallback);
  return clone(v);
}

function set(key, value) { return rawSet(physicalKey(key), value); }
function remove(key) { return rawRemove(physicalKey(key)); }
function has(key) { return rawGet(physicalKey(key)) !== undefined; }

/* ============================================================
 * 5. 清理：只清 private，绝不动 public / device
 * ============================================================ */

function listKeys() {
  try {
    const info = wx.getStorageInfoSync ? wx.getStorageInfoSync() : null;
    if (info && Array.isArray(info.keys)) return info.keys.slice();
  } catch (e) { /* 忽略 */ }
  return [];
}

/** 是否为私有 key（含游客 u0） */
function isPrivateKey(k) {
  return String(k).indexOf(PREFIX + ':u') === 0;
}

/** 某用户的私有 key */
function isUserKey(k, uid) {
  return String(k).indexOf(PREFIX + ':u' + sanitizeUid(uid) + ':') === 0;
}

function clearScope(scope, uid) {
  let removed = 0;
  if (scope === SCOPES.PRIVATE) {
    const target = uid || currentUserId();
    listKeys().forEach((k) => {
      if (isUserKey(k, target)) { rawRemove(k); removed++; }
    });
    return removed;
  }
  const p = scope === SCOPES.PUBLIC ? PREFIX + ':pub:' : PREFIX + ':dev:';
  listKeys().forEach((k) => {
    if (String(k).indexOf(p) === 0) { rawRemove(k); removed++; }
  });
  return removed;
}

/** 退出登录：清当前用户全部私有缓存（保留公共与本机配置） */
function clearPrivate(uid) { return clearScope(SCOPES.PRIVATE, uid); }

/** 切换数据源：所有用户的私有缓存都要清（不同数据源的数据不能混用） */
function clearAllPrivate() {
  let removed = 0;
  listKeys().forEach((k) => {
    if (isPrivateKey(k)) { rawRemove(k); removed++; }
  });
  return removed;
}

function privateKeyCount(uid) {
  const target = uid === undefined ? null : sanitizeUid(uid);
  return listKeys().filter((k) => (target ? isUserKey(k, target) : isPrivateKey(k))).length;
}

/* ============================================================
 * 6. 游客数据合并（只合并 cart / favs，且只一次）
 * ============================================================ */

const MERGEABLE = ['cart', 'favs'];

/**
 * 登录成功后调用一次：把 u0 的购物车/收藏并入当前用户，然后删掉 u0 的这两个 key。
 * 不做合并的对象：订单、地址、券、足迹、消息、资料（V4 §15.3）。
 *
 * @returns {{merged:boolean, cart:number, favs:number}}
 */
function mergeGuestInto(uid) {
  const target = sanitizeUid(uid);
  if (!target || target === GUEST_UID) return { merged: false, cart: 0, favs: 0 };

  const marker = privateKey(target, 'merged_from_guest');
  if (rawGet(marker)) return { merged: false, cart: 0, favs: 0 };

  const result = { merged: true, cart: 0, favs: 0 };
  MERGEABLE.forEach((name) => {
    const guest = rawGet(privateKey(GUEST_UID, name));
    if (!Array.isArray(guest) || !guest.length) { rawRemove(privateKey(GUEST_UID, name)); return; }
    const mine = rawGet(privateKey(target, name));
    const base = Array.isArray(mine) ? mine : [];
    // 按 id 去重后并集：自己的在前，游客的补空
    const seen = {};
    base.forEach((x) => { if (x && x.id != null) seen[x.id] = true; });
    const mergedList = base.concat(guest.filter((x) => x && (x.id == null || !seen[x.id])));
    rawSet(privateKey(target, name), mergedList);
    rawRemove(privateKey(GUEST_UID, name));
    result[name] = mergedList.length;
  });
  rawSet(marker, Date.now());
  return result;
}

/* ============================================================
 * 7. 旧 key 迁移（app.onLaunch 执行一次）
 * ============================================================ */

const MIGRATION_MARK = 'storage_v2_migrated';

/**
 * 把平坦的 `zhichi_xxx` 搬到作用域 key：
 *   · 目标已存在 → 以新值为准，直接删旧 key（不覆盖新数据）
 *   · 目标不存在 → 拷贝后删旧 key
 * 幂等：执行过就打标记，重复调用直接返回 {skipped:true}。
 */
function migrateLegacyKeys(force) {
  const done = rawGet(deviceKey(MIGRATION_MARK));
  if (done && !force) return { skipped: true, migrated: 0, removed: 0 };

  const uid = currentUserId();
  let migrated = 0;
  let removed = 0;

  listKeys().forEach((k) => {
    if (String(k).indexOf(PREFIX + ':') === 0) return;          // 新 key，跳过
    if (String(k).indexOf(LEGACY_PREFIX) !== 0) return;         // 非本项目 key，跳过
    const name = logicalName(k);
    const target = scopeOf(name) === SCOPES.PUBLIC ? publicKey(name)
      : scopeOf(name) === SCOPES.DEVICE ? deviceKey(name)
        : privateKey(uid, name);
    const value = rawGet(k);
    if (rawGet(target) === undefined && value !== undefined) {
      rawSet(target, value);
      migrated++;
    }
    rawRemove(k);
    removed++;
  });

  rawSet(deviceKey(MIGRATION_MARK), Date.now());
  return { skipped: false, migrated, removed };
}

function clone(v) {
  if (v === undefined || v === null || typeof v !== 'object') return v;
  try { return JSON.parse(JSON.stringify(v)); } catch (e) { return v; }
}

module.exports = {
  SCOPES, PREFIX, GUEST_UID, KEY_SCOPE,
  // 作用域对象
  privateStore, publicStore, deviceStore,
  // 通用读写
  get, set, remove, has,
  // 归属
  currentUserId, logicalName, scopeOf, physicalKey,
  // 清理 / 统计
  listKeys, isPrivateKey, clearPrivate, clearAllPrivate, privateKeyCount,
  // 游客合并 / 迁移
  mergeGuestInto, migrateLegacyKeys,
  clone,
  // 兼容旧调用（仓储曾用 storage.clone/get/set/remove/has）
  legacyCompatible: true
};
