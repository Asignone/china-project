// services/productReview.service.js — 平台商品审核业务编排（P3-B）
//
// 分工：
//   repository（productReview.repository.js）：只放路径与请求形状
//   service（本文件）                        ：校验、状态判定、错误话术、重复操作防护、展示字段
//   page                                     ：渲染与交互，不直接调 repository
//
// 四条硬规则：
//   1. **只有 pending 能审**：页面按钮、服务层预检、服务端 409 三道一致；
//      服务层预检不是为了替代后端，而是为了少发一次注定失败的请求。
//   2. **驳回原因必填**：与后端 ProductAuditRequest 同口径（trim 后非空、≤512 字）。
//   3. **重复操作防护**：同一作品在途时第二次调用直接拒绝（DUPLICATE_ACTION），
//      不依赖按钮 disabled（连点/网络慢时按钮态可能还没刷新）。
//   4. **失败必须能被看见**：写操作抛错 + 提示一次；成功提示只在成功分支；
//      本地数据源不返回任何假数据，也不假装审核成功。

const env = require('../config/env');
const feedback = require('../core/feedback');
const repo = require('../repositories/productReview.repository');

/** 仓储实现：只有真实后端一种 */
function repoOf() {
  return repo.remote;
}

/* ============================================================
 * 常量（与后端严格一致）
 * ============================================================ */

const STATUS_TEXT = {
  draft: '草稿',
  pending: '待审核',
  on_sale: '在售',
  off_shelf: '已下架',
  rejected: '已驳回'
};

/** 后端 ProductAuditRequest.MAX_NOTE = 512（product_review_status_log.note VARCHAR(512)） */
const REJECT_REASON_MAX = 512;

const DECISION = { APPROVE: 'approve', REJECT: 'reject' };

/** 驳回快捷短语：只是输入辅助，最终仍以管理员填写的完整原因为准 */
const QUICK_REASONS = [
  '主图与实物色差过大，请重新拍摄',
  '作品描述与工艺信息不一致',
  '缺少必要的尺寸/容量说明',
  '价格明显异常，请核对后重新提交'
];

/* ============================================================
 * 重复操作防护
 * ============================================================ */

/** 在途审核：key = productId。同一作品同时只允许一个审核请求。 */
const inflight = new Set();

function busy(id) {
  return inflight.has(String(id));
}

/* ============================================================
 * 错误话术
 * ============================================================ */

function isStepUpError(err) {
  return Number(err && err.code) === 40302;
}

/**
 * 把底层错误翻译成用户能看懂、且能据此行动的话。
 *
 * 40302（step-up 过期）由 core/http.js 统一 toast + 退回上一页，
 * 这里只负责把错误继续抛给页面，**不再重复弹一次**。
 */
function describe(err) {
  if (!err) return '操作失败，请重试';
  if (err.code === repo.UNSUPPORTED_LOCAL) return err.message;
  if (err.code === 'DUPLICATE_ACTION') return '该作品正在处理中，请稍候';
  if (err.code === 'INVALID_PARAM') return err.message || '参数不完整';
  if (isStepUpError(err)) return '管理员验证已过期，请重新验证后再操作';
  if (Number(err.code) === 40301) return '当前账号没有平台审核权限';
  if (Number(err.code) === 40101 || Number(err.statusCode) === 401) return '登录已过期，请重新登录';
  if (Number(err.code) === 40401 || Number(err.statusCode) === 404) return '作品不存在或已被删除';
  if (Number(err.code) === 40901 || Number(err.statusCode) === 409) return '该作品状态已变化，请刷新后重试';
  if (Number(err.code) === 40001) return err.message || '提交内容不合法';
  if (Number(err.code) === 50100 || Number(err.statusCode) === 501) {
    return '商品审核接口尚未就绪（后端 P3 开发中），本次操作未生效';
  }
  if (err.offline) return err.message || '服务器暂时无法连接，请稍后重试';
  return err.message || '操作失败，请重试';
}

function fail(err, options) {
  const opts = options || {};
  const msg = describe(err);
  if (!opts.silent) feedback.toast(msg);
  const e = new Error(msg);
  e.code = err && err.code;
  e.statusCode = err && err.statusCode;
  e.cause = err;
  throw e;
}

/* ============================================================
 * 展示字段
 * ============================================================ */

function statusText(status) {
  return STATUS_TEXT[status] || status || '';
}

function priceText(v) {
  return v == null || v === '' ? '-' : '¥' + v;
}

function secondsText(sec) {
  const n = Number(sec || 0);
  if (!(n > 0)) return '';
  const m = Math.floor(n / 60);
  const s = Math.floor(n % 60);
  return (m < 10 ? '0' + m : String(m)) + ':' + (s < 10 ? '0' + s : String(s));
}

/** 列表行装饰：状态文案、封面兜底、媒体概要、是否可审 */
function decorate(w) {
  const row = w || {};
  const status = row.status || '';
  const gallery = row.gallery || [];
  const intro = row.introImgs || [];
  const hasVideo = !!(row.video && row.video.url);
  const cover = row.cover || gallery[0] || '';

  // 图片数按去重后的实际张数算：后端详情可能把封面也放进 gallery，直接相加会多算一张
  const imgCount = [];
  if (cover) imgCount.push(cover);
  gallery.forEach((u) => { if (u && imgCount.indexOf(u) < 0) imgCount.push(u); });

  return Object.assign({}, row, {
    status,
    statusText: row.statusText || statusText(status),
    cover,
    hue: (row.hue && row.hue.length === 2) ? row.hue : ['#B06550', '#7A4A3A'],
    priceText: priceText(row.price),
    stockText: row.stockMode === 'custom'
      ? '定制'
      : (row.inventory == null ? '-' : row.inventory + ' 件'),
    submittedText: row.submittedAt || '未提交',
    canAudit: status === 'pending',
    mediaSummary: '图片 ' + imgCount.length
      + ' · 介绍图 ' + intro.length
      + (hasVideo ? ' · 视频 1' : ' · 无视频'),
    rejectText: status === 'rejected' ? (row.rejectReason || '') : ''
  });
}

/** 详情装饰：图集/视频/属性行/审核历史全部预计算，WXML 不做逻辑 */
function decorateDetail(d) {
  const raw = d || {};
  const base = decorate(raw);

  // 图集：封面在前，画廊去重（后端可能把封面也放进 gallery）
  const imgs = [];
  const seen = {};
  function pushImg(url, key) {
    if (!url || seen[url]) return;
    seen[url] = true;
    imgs.push({ url, key: key || '' });
  }
  pushImg(raw.cover, raw.coverKey);
  (raw.gallery || []).forEach((u, i) => pushImg(u, (raw.galleryKeys || [])[i]));

  const introImgs = (raw.introImgs || []).map((u, i) => ({
    url: u,
    key: (raw.introKeys || [])[i] || ''
  }));

  const v = raw.video || {};
  const video = v.url
    ? {
      url: v.url,
      poster: v.posterUrl || v.poster || '',
      key: raw.videoKey || v.key || '',
      durationText: v.duration || secondsText(v.durationSeconds)
    }
    : null;

  const material = raw.material || {};
  const materialRows = [
    { k: '胎质', v: material.body || '-' },
    { k: '烧成方式', v: material.firing || '-' },
    { k: '釉面质感', v: material.surface || '-' },
    { k: '色釉成分', v: material.pigment || '-' }
  ];

  const specRows = Object.keys(raw.spec || {}).map((k) => ({ k, v: raw.spec[k] }));

  const infoRows = [
    { k: '作品编号', v: raw.productNo || '-' },
    { k: '所属店铺', v: (raw.shopName || '未知店铺') + (raw.sid ? '（' + raw.sid + '）' : '') },
    { k: '使用场景', v: raw.sceneName || raw.scene || '-' },
    { k: '装饰工艺', v: [raw.craftName || raw.craft, raw.craftSub].filter(Boolean).join(' · ') || '-' },
    { k: '产区窑口', v: raw.regionName || raw.region || '-' },
    { k: '库存', v: base.stockText },
    { k: '尺寸', v: raw.sizeNote || '-' },
    { k: '一口价', v: priceText(raw.price) },
    { k: '划线价', v: priceText(raw.originalPrice) },
    { k: '提交审核', v: raw.submittedAt || '未提交' },
    { k: '更新时间', v: raw.updatedAt || '-' }
  ];

  const auditLogs = (raw.auditLogs || []).map((x, i) => {
    const from = statusText(x.fromStatus);
    const to = statusText(x.toStatus);
    return {
      k: String(i),
      note: x.note || '',
      createdAt: x.createdAt || '',
      flowText: (from || '—') + ' → ' + (to || '—'),
      toStatus: x.toStatus || ''
    };
  });

  return Object.assign(base, {
    imgs,
    introImgs,
    video,
    tags: raw.tags || [],
    vessels: raw.vessels || [],
    materialRows,
    specRows,
    infoRows,
    auditLogs,
    hasAuditLogs: auditLogs.length > 0,
    _raw: raw
  });
}

/* ============================================================
 * 读
 * ============================================================ */

/** 允许的状态筛选：与后端 ProductAuditQuery 白名单一致 */
const ALLOWED_STATUS = ['all', 'draft', 'pending', 'on_sale', 'off_shelf', 'rejected'];

/**
 * 审核队列。
 * @param {object} query { status?: 'all'|'pending'|..., keyword?, shopId?, page?, pageSize? }
 */
async function list(query) {
  const q = query || {};
  if (q.status && ALLOWED_STATUS.indexOf(q.status) < 0) {
    return fail({ code: 'INVALID_PARAM', message: '不支持的状态筛选：' + q.status });
  }
  try {
    const page = await repoOf().list(q);
    return {
      list: (page.list || []).map(decorate),
      total: page.total,
      page: page.page,
      pageSize: page.pageSize
    };
  } catch (e) {
    return fail(e);
  }
}

/**
 * 待审数量（个人中心「作品审核」角标用）。
 *
 * <p>与 {@link list} 的差别只在失败处置：<b>不弹提示</b>，返回 {@code null}。
 * 理由：角标是辅助信息，管理员可能恰好 step-up 过期或还没登录，
 * 不能因为一次角标请求就在「我的」页弹一串错误。页面拿到 null 就保持原样。
 *
 * @returns {Promise<number|null>} 待审总数；不可用（本地数据源 / 无权限 / 网络失败）为 null
 */
async function pendingCount() {
  try {
    const page = await repoOf().list({ status: 'pending', page: 1, pageSize: 1 });
    return Number(page.total) || 0;
  } catch (e) {
    return null;
  }
}

/** 审核详情 */
async function detail(id) {
  if (!id) return fail({ code: 'INVALID_PARAM', message: '缺少作品编号' });
  try {
    const d = await repoOf().detail(id);
    if (!d) return fail({ code: 40401 });
    return decorateDetail(d);
  } catch (e) {
    return fail(e);
  }
}

/* ============================================================
 * 写：通过 / 驳回
 * ============================================================ */

/**
 * 校验驳回原因。
 * @returns {string} 错误文案；空串表示通过
 */
function validateReject(reason) {
  const text = String(reason == null ? '' : reason).trim();
  if (!text) return '驳回必须填写原因，商家要据此修改';
  if (text.length > REJECT_REASON_MAX) return '驳回原因不能超过 ' + REJECT_REASON_MAX + ' 字';
  return '';
}

/**
 * 审核决策（唯一入口）。
 *
 * @param {number|string} id
 * @param {string} decision approve | reject
 * @param {string} [note]
 * @param {string} [currentStatus] 页面已知状态；非 pending 直接拒绝，不发请求
 * @returns {Promise<object>} 审核后的详情（已装饰）
 */
async function decide(id, decision, note, currentStatus) {
  if (!id) return fail({ code: 'INVALID_PARAM', message: '缺少作品编号' });
  if (decision !== DECISION.APPROVE && decision !== DECISION.REJECT) {
    return fail({ code: 'INVALID_PARAM', message: '审核动作只能是通过或驳回' });
  }

  const reason = String(note == null ? '' : note).trim();
  if (decision === DECISION.REJECT) {
    const err = validateReject(reason);
    if (err) return fail({ code: 'INVALID_PARAM', message: err });
  }

  // 预检：状态已不是待审（可能是别人刚处理完），直接给出可操作提示
  if (currentStatus && currentStatus !== 'pending') {
    return fail({ code: 40901, message: '该作品状态已变化，请刷新后重试' });
  }

  const key = String(id);
  if (inflight.has(key)) {
    return fail({ code: 'DUPLICATE_ACTION', message: '该作品正在处理中，请稍候' });
  }
  inflight.add(key);
  try {
    const res = await repoOf().audit(id, decision, reason);
    // 后端返回审核后的完整 VO；若缺字段则回退为最小结果，页面仍能显示结果态
    if (res && (res.id || res.status)) return decorateDetail(res);
    return { id, status: decision === DECISION.APPROVE ? 'on_sale' : 'rejected' };
  } catch (e) {
    return fail(e, { silent: isStepUpError(e) });
  } finally {
    inflight.delete(key);
  }
}

/** 通过（note 可选，作为审核备注） */
function approve(id, note, currentStatus) {
  return decide(id, DECISION.APPROVE, note, currentStatus);
}

/** 驳回（原因必填） */
function reject(id, reason, currentStatus) {
  return decide(id, DECISION.REJECT, reason, currentStatus);
}

module.exports = {
  STATUS_TEXT, DECISION, QUICK_REASONS, REJECT_REASON_MAX, ALLOWED_STATUS,
  statusText, validateReject, decorate, decorateDetail, describe,
  list, pendingCount, detail, decide, approve, reject,
  busy
};
