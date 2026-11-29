// repositories/admin.repository.js — 管理端（平台运营）接口封装
//
// 统一封装 /admin/** 的真实后端接口，替代管理端页面里 utils/platform / utils/coupons
// 的本地假逻辑。归属与权限由后端 SecurityConfig + AdminStepUp 保证，
// 前端只做调用与展示，不落地任何业务数据到本机。

const http = require('../core/http');

function listOf(res) {
  return (Array.isArray(res) ? res : (res && res.list) || []);
}

const remote = {
  /* ---------------- 入驻申请审核（ZC-044） ---------------- */

  /** 入驻申请队列：status=pending/approved/rejected/withdrawn，空=全部 */
  listApplications(query) {
    const q = query || {};
    return http.get('/admin/shops/applications', {
      status: q.status || '',
      keyword: q.keyword || '',
      page: q.page || 1,
      page_size: q.pageSize || 20
    }).then((res) => (Array.isArray(res) ? res : { list: listOf(res), total: res && res.total, page: res && res.page, pageSize: res && res.pageSize }));
  },

  /** 入驻审批：decision=approved/rejected，reject 时 note 必填 */
  decideApplication(applyNo, decision, note) {
    return http.post('/admin/shops/applications/' + encodeURIComponent(String(applyNo)) + '/decide', {
      decision, note: note || ''
    });
  },

  /* ---------------- 店铺审核 / 资质（ZC-045） ---------------- */

  /** 店铺队列：status=pending/active/suspended/closed，空=全部 */
  listShops(query) {
    const q = query || {};
    return http.get('/admin/shops', {
      status: q.status || '',
      keyword: q.keyword || '',
      is_test: q.isTest === undefined ? '' : (q.isTest ? 'true' : 'false'),
      page: q.page || 1,
      page_size: q.pageSize || 20
    }).then((res) => (Array.isArray(res) ? res : { list: listOf(res), total: res && res.total, page: res && res.page, pageSize: res && res.pageSize }));
  },

  /** 店铺状态变更：to=active（approve/resume）/ suspended（suspend） */
  changeShopStatus(shopId, to, note) {
    return http.post('/admin/shops/' + shopId + '/status', { to, note: note || '' });
  },

  /** 店铺资质列表 */
  listQualifications(shopId) {
    return http.get('/admin/shops/' + shopId + '/qualifications').then(listOf);
  },

  /** 资质审核：decision=passed/rejected，reject 时 note 必填 */
  reviewQualification(shopId, docId, decision, note) {
    return http.post('/admin/shops/' + shopId + '/qualifications/' + docId + '/review', {
      decision, note: note || ''
    });
  },

  /* ---------------- 账号管理（ZC-047） ---------------- */

  listAccounts(query) {
    const q = query || {};
    return http.get('/admin/accounts', {
      role: q.role || '', status: q.status || '', keyword: q.keyword || '',
      is_test: q.isTest === undefined ? '' : (q.isTest ? 'true' : 'false'),
      page: q.page || 1, page_size: q.pageSize || 20
    }).then((res) => (Array.isArray(res) ? res : { list: listOf(res), total: res && res.total }));
  },

  changeAccountStatus(accountId, status) {
    return http.post('/admin/accounts/' + accountId + '/status', { status });
  },

  /* ---------------- 审计日志（ZC-046） ---------------- */

  listAuditLogs(query) {
    const q = query || {};
    return http.get('/admin/audit-logs', {
      page: q.page || 1, page_size: q.pageSize || 20
    }).then((res) => (Array.isArray(res) ? res : { list: listOf(res), total: res && res.total }));
  }
};

module.exports = { remote };
