// repositories/productAdmin.repository.js — 商品（作品）管理端数据访问（P2-B）
//
// ── 为什么单独一个 repository ──────────────────────────────────────
// 商家的"商品管理"与 C 端"逛商品"是两套契约：
//   · C 端 GET /products 只返回 status=on_sale 的作品（列表 SQL 里写死），
//     草稿/待审/已下架的作品在 C 端根本查不到，拿它做管理列表必然缺数据；
//   · 管理端要读写草稿、要拿 status/updatedAt/驳回原因、要回填媒体 key。
// 因此管理端接口集中在 /merchant/** 与商品写路由上，单独成层；
// 页面只通过 services/productAdmin.service.js 调用，不直接碰本文件的路径。
//
// ── 契约状态（重要）──────────────────────────────────────────────
// 后端 P2 正在并行开发。下面 6 条是**提出的接口需求**，不是既有实现：
//   GET    /merchant/shops/{sid}/products            列表（全部状态）
//   GET    /merchant/shops/{sid}/products/{id}       详情（编辑回填）
//   POST   /products                                 新建草稿/直接提审
//   PATCH  /products/{id}?shopId=                    编辑基础信息
//   POST   /products/{id}/status  {to}               状态迁移（提审/下架/重新上架）
//   DELETE /products/{id}?shopId=                    删除草稿/驳回件
// 其中两条落在既有分区、无需改 SecurityPaths：
//   · GET /merchant/**  已是 ARTISAN|ADMIN（P1 接线）
//   · POST /media/upload 已上线（scope=product 需带 shopId）
// 四条写路由（POST/PATCH/status/DELETE）需要后端按 ARTISAN|ADMIN 接线并做店主归属校验，
// 路由名沿用 P0 清单 V4 已登记的 `POST /products` 系列，不另造路径。
//
// ── 不编造、不假装 ────────────────────────────────────────────────
// · remote：只打上面这些真实路径；后端返回 501/404 时**如实抛出**，
//   由 service 转成"接口未就绪"，页面不弹成功、不写本地覆盖层；
// · local ：本地演示数据源只读（种子作品 + 当前店铺），任何写入抛
//   `UNSUPPORTED_LOCAL`，绝不用本地假数据冒充保存成功；
// · 临时文件路径（wxfile:// / http://tmp/）永远不进 payload，必须先走 /media/upload 换 objectKey。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');
// 本地演示数据源只读复用「店铺作品」读取（种子数据 + 本地覆盖层）。
// 这里直接依赖 shop.repository 而不是 repositories/index.js：index 会 require 本文件，
// 走 index 会形成循环依赖（Node 下表现为拿到半初始化的 exports）。
const shopRepository = require('./shop.repository');

/** 本地演示数据源不支持商品管理写入：单独一个标识，便于 service 给出可操作提示 */
const UNSUPPORTED_LOCAL = 'UNSUPPORTED_LOCAL';

function unsupported() {
  const err = new Error('本地演示数据源只有只读示例，商品管理请切换到真实接口（设置 → 开发调试 → 数据源：远端）');
  err.code = UNSUPPORTED_LOCAL;
  return err;
}

/** 列表返回统一成 { list, total, page, pageSize }；后端给数组也接受 */
function normalizePage(res, page, pageSize) {
  if (Array.isArray(res)) {
    return { list: res, total: res.length, page: page || 1, pageSize: pageSize || res.length };
  }
  const list = (res && (res.list || res.items)) || [];
  return {
    list,
    total: res && res.total != null ? Number(res.total) : list.length,
    page: res && res.page != null ? Number(res.page) : (page || 1),
    pageSize: res && res.pageSize != null ? Number(res.pageSize) : (pageSize || list.length)
  };
}

/* ============================================================
 * 本地（演示数据源，只读）
 * ============================================================ */
const local = {
  list(sid) {
    // 演示数据源：种子作品 + 本地覆盖层，统一标成"在售"（演示态没有审核流程）
    return shopRepository.local.works(sid).then((list) => normalizePage(
      (list || []).map((w) => Object.assign({}, w, { status: 'on_sale' }))
    ));
  },
  detail(sid, id) {
    return local.list(sid).then((page) => (page.list || []).find((w) => String(w.id) === String(id)) || null);
  },
  create() { return Promise.reject(unsupported()); },
  update() { return Promise.reject(unsupported()); },
  changeStatus() { return Promise.reject(unsupported()); },
  remove() { return Promise.reject(unsupported()); },
  saveProfile() { return Promise.reject(unsupported()); },
  uploadMedia() { return Promise.reject(unsupported()); },
  deleteMedia() { return Promise.reject(unsupported()); }
};

/* ============================================================
 * 远端（真实接口）
 * ============================================================ */
const remote = {
  /** 管理端列表：含 draft/pending/on_sale/off_shelf/rejected */
  list(sid, query) {
    const q = query || {};
    return http.get('/merchant/shops/' + sid + '/products', {
      status: q.status && q.status !== 'all' ? q.status : undefined,
      keyword: q.keyword || undefined,
      page: q.page || 1,
      page_size: q.pageSize || 20
    }).then((res) => normalizePage(res, q.page, q.pageSize));
  },

  detail(sid, id) {
    return http.get('/merchant/shops/' + sid + '/products/' + id);
  },

  /** 新建：shopId 显式传，服务端按成员身份校验归属，不按"账号名下第一家"猜 */
  create(shopId, payload) {
    return http.post('/products', Object.assign({ shopId: Number(shopId) }, payload));
  },

  /** 编辑基础信息；shopId 作为归属二次校验（后端必须校验，不接受"以 id 反查即可"） */
  update(id, shopId, payload) {
    return http.patch('/products/' + id, Object.assign({ shopId: Number(shopId) }, payload));
  },

  /** 状态迁移：{to: pending|on_sale|off_shelf}，允许集由服务端判定 */
  changeStatus(id, shopId, to) {
    return http.post('/products/' + id + '/status', { shopId: Number(shopId), to });
  },

  remove(id, shopId) {
    return http.del('/products/' + id, { shopId: Number(shopId) });
  },

  /** 作品装修（媒体 key）：P1 迁移后的既定路径 */
  saveProfile(id, patch) {
    return http.patch('/products/' + id + '/profile', patch);
  },

  /** 媒体上传：scope=product 必须带 shopId（P1 已上线） */
  uploadMedia(filePath, shopId) {
    return http.upload('/media/upload', filePath, {
      formData: { scope: 'product', shopId: String(shopId) }
    });
  },

  /**
   * W6-1 用户侧接线：DELETE /media/{objectKey}。
   * objectKey 含多级目录（users/117/202611/xxx.png），不能只取最后一段；
   * 这里只做最小形态校验，真正的归属与 key 安全规则由服务端 MediaService 判定。
   */
  deleteMedia(objectKey) {
    const key = String(objectKey || '').trim();
    if (!key || key.charAt(0) === '/' || key.indexOf('..') >= 0 ||
        key.indexOf('?') >= 0 || key.indexOf('#') >= 0) {
      return Promise.reject(new Error('媒体 key 不合法'));
    }
    return http.del('/media/' + key);
  }
};

module.exports = { local, remote, normalizePage, UNSUPPORTED_LOCAL, storage, mock };
