// services/shopApplicationAdmin.service.js — 平台入驻申请审核（P0-2 · ZC-044）
//
// 数据来源：GET /api/v1/admin/shops/applications + POST /admin/shops/applications/{no}/decide
// 这是「开店闭环」的唯一入口：申请 pending 时必须由这里审批，通过后才授予 artisan 角色与店铺。
//
// 硬规则：
//   1. 先过 adminGuard（角色 → 数据源 → step-up），再发请求；
//   2. 只有 pending 能审（页面按钮 + 服务层预检 + 服务端 409 三道一致）；
//   3. 驳回原因必填（与后端 ShopApplicationDecideRequest 同口径）；
//   4. 本地数据源不返回任何假队列、不假装审核成功。

const env = require('../config/env');
const feedback = require('../core/feedback');
const repo = require('../repositories/admin.repository').remote;

const STATUS_TEXT = {
  pending: '待审核',
  approved: '已通过',
  rejected: '已驳回',
  withdrawn: '已撤回'
};

const ENTITY_TEXT = {
  personal: '个人入驻',
  company: '企业入驻'
};

const REJECT_REASON_MAX = 512;

/** 在途审核：key = applyNo，防止连点重复审批 */
const inflight = new Set();

function statusText(s) { return STATUS_TEXT[s] || s || '处理中'; }
function entityText(t) { return ENTITY_TEXT[t] || t || ''; }

/** 列表：跨申请人队列，状态/关键词/分页由服务端完成 */
async function list(query) {
  try {
    const res = await repo.listApplications(query);
    const raw = res.list || [];
    const list = raw.map((a) => Object.assign({}, a, {
      _statusText: statusText(a.status),
      _entityText: entityText(a.entityType),
      _canDecide: a.status === 'pending',
      _submittedAtText: a.submittedAt ? String(a.submittedAt).replace('T', ' ').slice(0, 16) : ''
    }));
    return { list, total: res.total || list.length, page: res.page || query.page || 1, pageSize: res.pageSize || query.pageSize || 20 };
  } catch (e) {
    feedback.error(e, '入驻申请加载失败');
    return { list: [], total: 0, page: 1, pageSize: 20 };
  }
}

/** 审批：decision=approved/rejected；reject 时 note 必填 */
async function decide(applyNo, decision, note) {
  if (busy(applyNo)) return { ok: false, reason: '该申请正在处理中，请勿重复操作' };
  const trimmed = String(note || '').trim();
  if (decision === 'rejected' && !trimmed) {
    return { ok: false, reason: '驳回必须填写原因' };
  }
  if (trimmed.length > REJECT_REASON_MAX) {
    return { ok: false, reason: '审批意见过长' };
  }
  inflight.add(String(applyNo));
  try {
    const res = await repo.decideApplication(applyNo, decision, trimmed);
    return { ok: true, data: res };
  } catch (e) {
    feedback.error(e, decision === 'approved' ? '通过失败' : '驳回失败');
    return { ok: false, reason: (e && e.message) || '操作失败' };
  } finally {
    inflight.delete(String(applyNo));
  }
}

function busy(no) { return inflight.has(String(no)); }

module.exports = { list, decide, statusText, entityText };
