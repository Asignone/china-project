// repositories/content.repository.js — 运营内容（平台公告 / 运营活动）
//
// 对应数据模型（既有表，不新增）：
//   platform_announcement   平台公告（draft / scheduled / published / withdrawn）
//   operation_activity      运营活动（draft / enrolling / online / ended）
//   activity_application    活动报名（pending / approved / rejected）
//   activity_result         活动效果（1:1）
//
// 设计要点：
//   1. **两种数据源、同一份对外形状**：local 包 utils/platform 的既有实现，
//      remote 打 /api/v1/admin/**；上层 service 不感知差别。
//   2. **枚举只在适配层翻译**：页面用的是"人话"枚举（scope: all/shops/buyers，
//      活动状态 enroll），库用的是 all/customer/artisan、enrolling。翻译只出现在这里，
//      避免"页面里到处 if (status === 'enrolling')"。
//   3. **失败一律抛错**：local 的 {ok:false,reason} 也转成 throw，
//      页面只有一条错误通道，不会出现"写失败还提示成功"。
//   4. **金额/折扣不复用前端输入**：minDiscount 库语义是 0–1 比率（0.90 = 9 折），
//      页面用"折"，换算只在这两个函数里（ratioToZhe / zheToRatio）。
//
// ⚠ 不修改 utils/platform.js：本地模拟仍由它承载，切到 remote 后完全不参与。

const http = require('../core/http');
const mock = require('../core/mock');
const platform = require('../utils/platform');

/* ============================================================
 * 0. 枚举 / 时间 / 折扣 换算（唯一出处）
 * ============================================================ */

const ANNOUNCE_TYPE_UI_TO_DB = { notice: 'notice', activity: 'activity', rule: 'rule', maintain: 'maintenance' };
const ANNOUNCE_TYPE_DB_TO_UI = {
  notice: 'notice', activity: 'activity', rule: 'rule', maintenance: 'maintain',
  // 历史遗留值：库中没有 warn，读到也不报错，统一按"通知"展示
  warn: 'notice'
};
const ANNOUNCE_SCOPE_UI_TO_DB = { all: 'all', shops: 'artisan', buyers: 'customer' };
const ANNOUNCE_SCOPE_DB_TO_UI = { all: 'all', artisan: 'shops', customer: 'buyers' };
const ACT_STATUS_UI_TO_DB = { draft: 'draft', enroll: 'enrolling', online: 'online', ended: 'ended' };
const ACT_STATUS_DB_TO_UI = { draft: 'draft', enrolling: 'enroll', online: 'online', ended: 'ended' };

function toMs(v) {
  if (v === null || v === undefined || v === '') return null;
  if (typeof v === 'number') return v > 0 ? v : null;
  const t = Date.parse(String(v));
  return Number.isNaN(t) ? null : t;
}

function toIso(ms) {
  if (!ms) return null;
  const d = new Date(ms);
  const p = (n) => (n < 10 ? '0' + n : '' + n);
  return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate())
    + 'T' + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
}

function toDateStr(v) {
  if (!v) return '';
  if (typeof v === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v)) return v;
  const d = new Date(typeof v === 'number' ? v : String(v));
  if (Number.isNaN(d.getTime())) return '';
  const p = (n) => (n < 10 ? '0' + n : '' + n);
  return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate());
}

/** 库比率 → 页面"折"（0.90 → 9；0.85 → 8.5；0 → 0） */
function ratioToZhe(ratio) {
  const n = Number(ratio);
  if (!n) return 0;
  return Math.round(n * 100) / 10;
}

/** 页面"折" → 库比率（9 → 0.9） */
function zheToRatio(zhe) {
  const n = Number(zhe);
  if (!n) return 0;
  return Math.round(n * 100) / 1000;
}

/* ============================================================
 * 1. 统一出参形状
 * ============================================================ */

function normAnnouncement(a) {
  if (!a) return null;
  return {
    id: a.id,
    title: a.title || '',
    content: a.content || '',
    // 统一成页面枚举（notice / activity / rule / maintain）
    type: ANNOUNCE_TYPE_DB_TO_UI[a.type] || a.type || 'notice',
    // local 给的是页面枚举（all/shops/buyers），remote 给的是库枚举（all/customer/artisan）：
    // 先按库枚举翻译，翻不到说明本来就是页面枚举，原样保留
    scope: ANNOUNCE_SCOPE_DB_TO_UI[a.audienceScope || a.scope] || a.audienceScope || a.scope || 'all',
    top: !!(a.isTop === true || a.top === true),
    status: a.status || 'draft',
    scheduledAt: toMs(a.scheduledAt),
    publishedAt: toMs(a.publishedAt),
    withdrawnAt: toMs(a.withdrawnAt),
    createdAt: toMs(a.createdAt),
    readCount: Number(a.readCount || a.views || 0) || 0
  };
}

function normJoin(j) {
  return {
    id: j.id,
    shopId: j.shopId === undefined ? null : j.shopId,
    shopName: j.shopName || '',
    shopSid: j.shopNo || j.shopSid || '',
    worksCount: Number(j.worksCount || 0) || 0,
    discount: ratioToZhe(j.discount),
    status: j.status || 'pending',
    note: j.reviewNote || j.note || '',
    at: toMs(j.appliedAt) || toMs(j.reviewedAt) || null
  };
}

function normResult(r) {
  if (!r) return null;
  return {
    gmv: Number(r.gmv || 0) || 0,
    orders: Number(r.orderCount === undefined ? r.orders : r.orderCount) || 0,
    buyers: Number(r.buyerCount === undefined ? r.buyers : r.buyerCount) || 0,
    note: r.note || '',
    at: toMs(r.collectedAt) || toMs(r.at) || null
  };
}

function normActivity(a) {
  if (!a) return null;
  const joins = (a.applications || a.joins || []).map(normJoin);
  return {
    id: a.id,
    no: a.activityNo || a.no || '',
    title: a.title || '',
    type: a.activityType || a.type || 'discount',
    desc: a.description === undefined ? (a.desc || '') : (a.description || ''),
    // enrolling → enroll；local 已经是 enroll 等页面枚举时原样保留，未知值兜底 draft
    status: ACT_STATUS_DB_TO_UI[a.status]
      || (({ draft: 1, enroll: 1, online: 1, ended: 1 })[a.status] ? a.status : 'draft'),
    startAt: toDateStr(a.startsAt || a.startAt),
    endAt: toDateStr(a.endsAt || a.endAt),
    slots: Number(a.slots || 0) || 0,
    minDiscount: ratioToZhe(a.minDiscount),
    createdAt: toMs(a.createdAt),
    joins,
    joinCount: Number(a.applicationCount === undefined ? joins.length : a.applicationCount) || 0,
    approvedCount: Number(a.approvedCount === undefined
      ? joins.filter((j) => j.status === 'approved').length : a.approvedCount) || 0,
    pendingCount: Number(a.pendingCount === undefined
      ? joins.filter((j) => j.status === 'pending').length : a.pendingCount) || 0,
    result: normResult(a.result)
  };
}

/** local 的 {ok:false, reason} → 统一 throw（页面只处理一种失败） */
function uiText(status) {
  return ({ draft: '筹备中', enroll: '报名中', online: '进行中', ended: '已结束' })[status] || status;
}

function localOk(r, fallback) {
  if (!r) throw new Error(fallback || '本地数据操作失败');
  if (r.ok === false) throw new Error(r.reason || fallback || '操作失败');
  return r;
}

/* ============================================================
 * 2. 公告
 * ============================================================ */

const announceLocal = {
  ensureSeed() {
    platform.ensureSeed();
    return mock.write(true);
  },
  list(query) {
    const q = query || {};
    platform.flushScheduledAnnounces();
    let all = platform.listAnnounces().map(normAnnouncement);
    if (q.status && q.status !== 'all') all = all.filter((a) => a.status === q.status);
    if (q.keyword) {
      const k = String(q.keyword).trim();
      all = all.filter((a) => a.title.indexOf(k) >= 0 || a.content.indexOf(k) >= 0);
    }
    const s = platform.announceStats();
    const every = platform.listAnnounces().map(normAnnouncement);
    return mock.resolve({
      list: all,
      total: all.length,
      stats: {
        published: s.published, scheduled: s.scheduled, draft: s.draft,
        withdrawn: s.withdrawn, total: s.total, views: s.views,
        scope_all: every.filter((a) => a.scope === 'all').length,
        scope_customer: every.filter((a) => a.scope === 'buyers').length,
        scope_artisan: every.filter((a) => a.scope === 'shops').length
      }
    });
  },
  detail(id) {
    const a = platform.getAnnounce(id);
    if (!a) throw new Error('公告不存在');
    return mock.resolve(normAnnouncement(a));
  },
  create(payload) {
    const r = localOk(platform.createAnnounce(payload), '公告创建失败');
    return mock.write(normAnnouncement(r.announce));
  },
  update(id, payload) {
    const cur = platform.getAnnounce(id);
    if (!cur) throw new Error('公告不存在');
    // 本地也守住同一条服务端规则：已发布必须先下架再编辑
    if (cur.status === 'published') throw new Error('已发布公告需先下架再编辑');
    // 与库一致的状态重算：草稿保持草稿；其余按定时时间判 scheduled / published
    const scheduledAt = Number(payload.scheduledAt || 0);
    const status = cur.status === 'draft' ? 'draft' : (scheduledAt > Date.now() ? 'scheduled' : 'published');
    const r = localOk(platform.updateAnnounce(id, Object.assign({}, payload, {
      status,
      publishedAt: status === 'published' ? (cur.publishedAt || Date.now()) : 0
    })), '公告保存失败');
    return mock.write(normAnnouncement(r.announce));
  },
  publish(id) {
    return mock.write(normAnnouncement(localOk(platform.publishAnnounce(id), '发布失败').announce));
  },
  withdraw(id) {
    return mock.write(normAnnouncement(localOk(platform.withdrawAnnounce(id), '下架失败').announce));
  },
  restore(id) {
    const cur = platform.getAnnounce(id);
    if (!cur) throw new Error('公告不存在');
    if (cur.status !== 'withdrawn') throw new Error('仅已下架公告可转为草稿');
    return mock.write(normAnnouncement(localOk(platform.restoreAnnounce(id), '转草稿失败').announce));
  },
  remove(id) {
    const cur = platform.getAnnounce(id);
    if (!cur) throw new Error('公告不存在');
    if (cur.status !== 'draft' && cur.status !== 'withdrawn') {
      throw new Error('仅草稿或已下架公告可删除，请先下架');
    }
    localOk(platform.removeAnnounce(id), '删除失败');
    return mock.write(true);
  }
};

const announceRemote = {
  ensureSeed() { return Promise.resolve(true); },
  list(query) {
    const q = query || {};
    return http.get('/admin/announcements', {
      status: q.status === 'all' ? '' : (q.status || ''),
      keyword: q.keyword || '',
      page: q.page || 1,
      pageSize: q.pageSize || 50
    }).then((res) => {
      const data = res || {};
      return {
        list: (data.list || []).map(normAnnouncement),
        total: Number(data.total || 0),
        stats: data.stats || {}
      };
    });
  },
  detail(id) {
    return http.get('/admin/announcements/' + id).then(normAnnouncement);
  },
  create(payload) {
    return http.post('/admin/announcements', {
      title: payload.title,
      content: payload.content,
      type: ANNOUNCE_TYPE_UI_TO_DB[payload.type] || 'notice',
      audienceScope: ANNOUNCE_SCOPE_UI_TO_DB[payload.scope] || 'all',
      isTop: !!payload.top,
      scheduledAt: payload.scheduledAt ? toIso(payload.scheduledAt) : null
    }).then(normAnnouncement);
  },
  update(id, payload) {
    return http.patch('/admin/announcements/' + id, {
      title: payload.title,
      content: payload.content,
      type: ANNOUNCE_TYPE_UI_TO_DB[payload.type] || 'notice',
      audienceScope: ANNOUNCE_SCOPE_UI_TO_DB[payload.scope] || 'all',
      isTop: !!payload.top,
      scheduledAt: payload.scheduledAt ? toIso(payload.scheduledAt) : null
    }).then(normAnnouncement);
  },
  publish(id) {
    return http.post('/admin/announcements/' + id + '/publish', {}).then(normAnnouncement);
  },
  withdraw(id) {
    return http.post('/admin/announcements/' + id + '/withdraw', {}).then(normAnnouncement);
  },
  restore(id) {
    return http.post('/admin/announcements/' + id + '/restore', {}).then(normAnnouncement);
  },
  remove(id) {
    return http.del('/admin/announcements/' + id).then(() => true);
  }
};

/* ============================================================
 * 3. 活动
 * ============================================================ */

const activityLocal = {
  ensureSeed() {
    platform.ensureSeed();
    return mock.write(true);
  },
  list(query) {
    const q = query || {};
    let all = platform.listActivities().map(normActivity);
    if (q.status && q.status !== 'all') all = all.filter((a) => a.status === q.status);
    if (q.keyword) {
      const k = String(q.keyword).trim();
      all = all.filter((a) => a.title.indexOf(k) >= 0 || String(a.no).indexOf(k) >= 0);
    }
    const s = platform.activityStats();
    const every = platform.listActivities().map(normActivity);
    const count = (k) => every.filter((a) => a.status === k).length;
    return mock.resolve({
      list: all,
      total: all.length,
      stats: {
        draft: count('draft'),
        enroll: count('enroll'),
        online: count('online'),
        ended: count('ended'),
        total: every.length,
        pendingApplications: s.pendingJoins
      }
    });
  },
  detail(id) {
    const a = platform.getActivity(id);
    if (!a) throw new Error('活动不存在');
    return mock.resolve(normActivity(a));
  },
  create(payload) {
    const r = localOk(platform.createActivity(payload), '活动创建失败');
    return mock.write(normActivity(r.activity));
  },
  update(id, payload) {
    const r = localOk(platform.updateActivity(id, payload), '活动保存失败');
    return mock.write(normActivity(r.activity));
  },
  changeStatus(id, status) {
    const cur = platform.getActivity(id);
    if (!cur) throw new Error('活动不存在');
    // 与服务端状态机同一条边集：draft→enroll→online→ended，ended 为终态
    const edges = { draft: 'enroll', enroll: 'online', online: 'ended' };
    const curUi = cur.status === 'review' ? 'enroll' : cur.status;
    if (edges[curUi] !== status) {
      throw new Error('不允许从「' + uiText(curUi) + '」直接变更为「' + uiText(status) + '」');
    }
    const r = localOk(platform.setActivityStatus(id, status), '状态变更失败');
    return mock.write(normActivity(r.activity));
  },
  remove(id) {
    const cur = platform.getActivity(id);
    if (!cur) throw new Error('活动不存在');
    if (cur.status !== 'draft' && cur.status !== 'ended') {
      throw new Error('仅筹备中或已结束的活动可删除');
    }
    localOk(platform.removeActivity(id), '删除失败');
    return mock.write(true);
  },
  addApplication(id, opt) {
    const r = localOk(platform.joinActivity(id, {
      shopName: opt.name,
      shopSid: opt.sid,
      worksCount: opt.worksCount,
      discount: opt.discount
    }), '报名失败');
    return mock.write(r.joins || []);
  },
  reviewApplication(id, appId, pass, note) {
    if (!pass && !String(note || '').trim()) throw new Error('驳回必须填写审核意见');
    localOk(platform.reviewJoin(id, appId, pass, note), '审核失败');
    return mock.write(normActivity(platform.getActivity(id)));
  },
  batchReview(id, ids, pass) {
    const r = localOk(platform.batchReviewJoins(id, ids, pass), '批量审核失败');
    return mock.write(Number(r.count || 0));
  },
  collectResult(id, payload) {
    const r = localOk(platform.collectResult(id, payload), '效果回收失败');
    return mock.write(normActivity(r.activity));
  }
};

const activityRemote = {
  ensureSeed() { return Promise.resolve(true); },
  list(query) {
    const q = query || {};
    return http.get('/admin/activities', {
      status: q.status === 'all' ? '' : (ACT_STATUS_UI_TO_DB[q.status] || ''),
      keyword: q.keyword || '',
      page: q.page || 1,
      pageSize: q.pageSize || 50
    }).then((res) => {
      const data = res || {};
      return {
        list: (data.list || []).map(normActivity),
        total: Number(data.total || 0),
        stats: data.stats || {}
      };
    });
  },
  detail(id) {
    return http.get('/admin/activities/' + id).then(normActivity);
  },
  create(payload) {
    return http.post('/admin/activities', {
      title: payload.title,
      activityType: payload.type,
      description: payload.desc || '',
      startsAt: toDateStr(payload.startAt),
      endsAt: toDateStr(payload.endAt),
      slots: Number(payload.slots || 0),
      minDiscount: zheToRatio(payload.minDiscount)
    }).then(normActivity);
  },
  update(id, payload) {
    return http.patch('/admin/activities/' + id, {
      title: payload.title,
      activityType: payload.type,
      description: payload.desc || '',
      startsAt: toDateStr(payload.startAt),
      endsAt: toDateStr(payload.endAt),
      slots: Number(payload.slots || 0),
      minDiscount: zheToRatio(payload.minDiscount)
    }).then(normActivity);
  },
  changeStatus(id, status) {
    return http.post('/admin/activities/' + id + '/status', {
      status: ACT_STATUS_UI_TO_DB[status] || status
    }).then(normActivity);
  },
  addApplication(id, opt) {
    return http.post('/admin/activities/' + id + '/applications', {
      shopId: opt.id,
      worksCount: Number(opt.worksCount || 0),
      discount: zheToRatio(opt.discount)
    });
  },
  reviewApplication(id, appId, pass, note) {
    return http.post('/admin/activities/' + id + '/applications/' + appId + '/review', {
      decision: pass ? 'approved' : 'rejected',
      note: note || ''
    });
  },
  batchReview(id, ids, pass) {
    return http.post('/admin/activities/' + id + '/applications/batch-review', {
      decision: pass ? 'approved' : 'rejected',
      ids: ids || []
    }).then((res) => Number((res && res.count) || 0));
  },
  remove(id) {
    return http.del('/admin/activities/' + id).then(() => true);
  },
  collectResult(id, payload) {
    return http.post('/admin/activities/' + id + '/result', {
      gmv: Number(payload.gmv || 0),
      orderCount: Number(payload.orders || 0),
      buyerCount: Number(payload.buyers || 0),
      note: payload.note || ''
    }).then(normActivity);
  }
};

/* ============================================================
 * 4. 可选店铺（平台代报名用；只读，不改店铺域）
 * ============================================================ */

const shopsLocal = {
  list() {
    let shops = [];
    try { shops = require('../data/shops').shops || []; } catch (e) { shops = []; }
    return mock.resolve(shops.map((s) => ({ id: s.sid, sid: s.sid, name: s.shopName || s.name || '' })));
  }
};

const shopsRemote = {
  list() {
    return http.get('/shops', { page_size: 100 }).then((res) => {
      const arr = Array.isArray(res) ? res : ((res && res.list) || []);
      return arr.map((s) => ({ id: s.id, sid: s.sid, name: s.shopName || s.name || '' }));
    });
  }
};

module.exports = {
  announcement: { local: announceLocal, remote: announceRemote },
  activity: { local: activityLocal, remote: activityRemote },
  shopOptions: { local: shopsLocal, remote: shopsRemote },
  // 换算函数导出给单测/调试用
  ratioToZhe, zheToRatio, toDateStr
};
