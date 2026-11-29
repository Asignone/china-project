// repositories/productReview.repository.js — 平台商品审核数据访问（P3-B）
//
// ── 契约来源（不是猜的）──────────────────────────────────────────
// 三条路径逐字来自 A 线工作区：
//   module/admin/controller/AdminProductAuditController.java
//     GET  /api/v1/admin/products               list(status, keyword, shopId, page, page_size)
//     GET  /api/v1/admin/products/{id}          detail
//     POST /api/v1/admin/products/{id}/audit    audit({ decision, note })
// 字段口径见 docs/P3-B-接口需求与契约对齐.md（ProductManageVO / ProductAuditRequest）。
//
// ── 为什么单独一个 repository ─────────────────────────────────────
// 审核是**平台行为**，不是匠人行为：
//   · 不能用 /merchant/**（管理员不属于任何店铺，ShopGuard 会把管理员挡成 404）；
//   · 不能复用 C 端 /products（只返回 on_sale，待审件根本查不到）。
// 因此审核端必须独立成层，页面只经 services/productReview.service.js 调用。
//
// ── 不编造、不假装 ────────────────────────────────────────────────
// · remote：只打上面三条真实路径；后端 501/404/409 如实抛出；
// · local ：本地演示数据源**没有任何审核数据**，读与写一律抛 UNSUPPORTED_LOCAL。
//   绝不返回"示例待审商品"或伪造通过结果——审核是有法律与资金后果的动作，
//   假成功比报错危险得多。

const http = require('../core/http');

/** 本地演示数据源不支持平台审核：单独标识，便于 service 给出可操作提示 */
const UNSUPPORTED_LOCAL = 'UNSUPPORTED_LOCAL';

function unsupported() {
  const err = new Error('本地演示数据源没有平台审核数据，请切换到真实接口（设置 → 开发调试 → 数据源：远端）');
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
 * 本地（演示数据源）：无审核数据，一律拒绝
 * ============================================================ */
const local = {
  list() { return Promise.reject(unsupported()); },
  detail() { return Promise.reject(unsupported()); },
  audit() { return Promise.reject(unsupported()); }
};

/* ============================================================
 * 远端（真实接口）
 * ============================================================ */
const remote = {
  /**
   * 审核队列（跨店铺）。
   * @param {object} q { status?, keyword?, shopId?, page?, pageSize? }
   */
  list(q) {
    const query = q || {};
    return http.get('/admin/products', {
      // 空串 / 'all' 都表示不筛选；后端对非白名单 status 会 400，不能把 'all' 传过去
      status: query.status && query.status !== 'all' ? query.status : undefined,
      keyword: query.keyword || undefined,
      shopId: query.shopId == null || query.shopId === '' ? undefined : query.shopId,
      page: query.page || 1,
      page_size: query.pageSize || 20
    }).then((res) => normalizePage(res, query.page, query.pageSize));
  },

  /** 审核详情：资料 + 全部媒体 + 审核历史 */
  detail(id) {
    return http.get('/admin/products/' + id);
  },

  /**
   * 审核决策。
   * @param {number|string} id
   * @param {string} decision approve | reject
   * @param {string} [note] 驳回原因（approve 时可空）
   */
  audit(id, decision, note) {
    const body = { decision };
    // 空备注不传：后端把空串归一为 null，显式传空没有意义，也会让"通过"看起来像带了意见
    if (note != null && String(note).trim() !== '') body.note = String(note).trim();
    return http.post('/admin/products/' + id + '/audit', body);
  }
};

module.exports = { local, remote, normalizePage, UNSUPPORTED_LOCAL };
