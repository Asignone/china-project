// services/content.service.js — 运营内容（公告 / 活动）展示层
//
// 职责只有一件：把 repository 给的"数据形状"变成页面直接可渲染的视图模型
// （状态文案、状态样式类、时间文案、按钮可用性、日历打点所需的年月日）。
//
// 为什么不在页面里算：WXML 不能写表达式函数，所有派生字段必须预计算；
// 而"同一套规则"在列表/详情/日历三处都要用，写在页面里必然三份，迟早不一致。
//
// 枚举约定（与 repositories/content.repository.js 一致）：
//   公告 type：notice / activity / rule / maintain
//   公告 scope：all / shops / buyers
//   公告 status：draft / scheduled / published / withdrawn
//   活动 status：draft / enroll / online / ended（页面用 enroll 表示库里的 enrolling）
//   活动 type：discount / new_arrival / festival / live（直接对齐库取值）

const repos = require('../repositories/index');

const ANNOUNCE_STATUS = {
  draft: { text: '草稿', cls: 'draft' },
  scheduled: { text: '待发布', cls: 'scheduled' },
  published: { text: '已发布', cls: 'published' },
  withdrawn: { text: '已下架', cls: 'withdrawn' }
};

const ANNOUNCE_TYPES = {
  notice: '平台公告',
  activity: '活动通知',
  rule: '规则变更',
  maintain: '系统维护'
};

const ANNOUNCE_SCOPES = {
  all: '全部用户',
  shops: '仅商家',
  buyers: '仅顾客'
};

const ACTIVITY_STATUS = {
  draft: { text: '筹备中', cls: 'draft' },
  enroll: { text: '报名中', cls: 'enroll' },
  online: { text: '进行中', cls: 'online' },
  ended: { text: '已结束', cls: 'ended' }
};

const ACTIVITY_TYPES = {
  discount: '折扣活动',
  new_arrival: '上新活动',
  festival: '节庆活动',
  live: '直播活动',
  // 本地模拟数据里的历史编码，仅用于展示文案；新建/编辑一律用上面 4 个库取值
  sale: '平台大促',
  theme: '主题会场',
  newuser: '新客活动',
  clear: '清仓专场'
};

// 与库状态机一一对应：draft → enrolling → online → ended
const STATUS_FLOW = [
  { key: 'draft', name: '筹备中', next: 'enroll', nextText: '开放报名' },
  { key: 'enroll', name: '报名中', next: 'online', nextText: '上线活动' },
  { key: 'online', name: '进行中', next: 'ended', nextText: '结束活动' }
];

const pad = (n) => (n < 10 ? '0' + n : '' + n);

function fmt(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return '';
  return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
}

function fmtDate(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return '';
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
}

function dayMs(dateStr) {
  if (!dateStr) return NaN;
  const d = new Date(dateStr + 'T00:00:00');
  return d.getTime();
}

/* ============================================================
 * 公告
 * ============================================================ */

function decorateAnnouncement(a) {
  if (!a) return null;
  const st = a.status || 'draft';
  const meta = ANNOUNCE_STATUS[st] || ANNOUNCE_STATUS.draft;
  return Object.assign({}, a, {
    _statusText: meta.text,
    _statusCls: meta.cls,
    _typeText: ANNOUNCE_TYPES[a.type] || a.type,
    _scopeText: ANNOUNCE_SCOPES[a.scope] || a.scope,
    _createdText: fmt(a.createdAt),
    _scheduledText: fmt(a.scheduledAt),
    _publishedText: fmt(a.publishedAt),
    _contentBrief: (a.content || '').slice(0, 40) + ((a.content || '').length > 40 ? '…' : ''),
    _viewsText: Number(a.readCount || 0).toLocaleString('zh-CN'),
    // 按钮可用性与库的合法边一致（服务端仍会再校验一次，前端只负责不给错按钮）
    _canPublish: st === 'draft' || st === 'scheduled',
    _canWithdraw: st === 'published' || st === 'scheduled',
    _canRestore: st === 'withdrawn',
    _canEdit: st === 'draft' || st === 'scheduled' || st === 'withdrawn',
    _canDelete: st === 'draft' || st === 'withdrawn'
  });
}

function announceStats(stats, list) {
  const s = stats || {};
  const scope = {
    all: Number(s.scope_all || 0),
    shops: Number(s.scope_artisan || 0),
    buyers: Number(s.scope_customer || 0)
  };
  // local 分支不带 scope_* 时，按当前列表兜底（本地数据量小，口径一致）
  if (!stats || (s.scope_all === undefined && s.scope_artisan === undefined && s.scope_customer === undefined)) {
    const arr = list || [];
    scope.all = arr.filter((x) => x.scope === 'all').length;
    scope.shops = arr.filter((x) => x.scope === 'shops').length;
    scope.buyers = arr.filter((x) => x.scope === 'buyers').length;
  }
  return {
    published: Number(s.published || 0),
    scheduled: Number(s.scheduled || 0),
    draft: Number(s.draft || 0),
    withdrawn: Number(s.withdrawn || 0),
    total: Number(s.total || 0),
    views: Number(s.views || 0),
    _scopeCounts: scope,
    _tabCounts: {
      all: Number(s.total || 0),
      published: Number(s.published || 0),
      scheduled: Number(s.scheduled || 0),
      draft: Number(s.draft || 0),
      withdrawn: Number(s.withdrawn || 0)
    }
  };
}

const announcements = {
  ensureSeed() {
    return repos.content.announcement.ensureSeed();
  },

  /** @returns {Promise<{list, total, stats, _tabCounts, _scopeCounts}>} */
  list(query) {
    return repos.content.announcement.list(query).then((res) => {
      const list = (res.list || []).map(decorateAnnouncement);
      const stats = announceStats(res.stats, res.list);
      return { list, total: res.total, stats: stats, _tabCounts: stats._tabCounts, _scopeCounts: stats._scopeCounts };
    });
  },

  detail(id) {
    return repos.content.announcement.detail(id).then(decorateAnnouncement);
  },

  create(payload) {
    return repos.content.announcement.create(payload).then(decorateAnnouncement);
  },

  update(id, payload) {
    return repos.content.announcement.update(id, payload).then(decorateAnnouncement);
  },

  publish(id) {
    return repos.content.announcement.publish(id).then(decorateAnnouncement);
  },

  withdraw(id) {
    return repos.content.announcement.withdraw(id).then(decorateAnnouncement);
  },

  restore(id) {
    return repos.content.announcement.restore(id).then(decorateAnnouncement);
  },

  remove(id) {
    return repos.content.announcement.remove(id);
  }
};

/* ============================================================
 * 活动
 * ============================================================ */

function flowOf(status) {
  const i = STATUS_FLOW.findIndex((s) => s.key === status);
  return i < 0 ? null : STATUS_FLOW[i];
}

function decorateJoin(j) {
  return Object.assign({}, j, {
    _statusText: j.status === 'approved' ? '已通过' : (j.status === 'rejected' ? '已驳回' : '待审核'),
    _statusCls: j.status === 'approved' ? 'ok' : (j.status === 'rejected' ? 'bad' : 'todo'),
    _discountText: j.discount > 0 ? j.discount + ' 折' : '无额外折扣',
    _pending: j.status === 'pending'
  });
}

function decorateActivity(a) {
  if (!a) return null;
  const st = a.status || 'draft';
  const meta = ACTIVITY_STATUS[st] || ACTIVITY_STATUS.draft;
  const joins = (a.joins || []).map(decorateJoin);
  const approved = joins.filter((j) => j.status === 'approved');
  const sd = dayMs(a.startAt);
  const ed = dayMs(a.endAt);
  const now = Date.now();
  const day = 86400000;
  const span = (Number.isNaN(sd) || Number.isNaN(ed)) ? 1 : Math.max(1, Math.round((ed - sd) / day) + 1);

  let phase = '进行中';
  if (!Number.isNaN(sd) && now < sd) phase = Math.ceil((sd - now) / day) + ' 天后开始';
  else if (!Number.isNaN(ed) && now > ed + day - 1) phase = '已结束';

  const result = a.result ? Object.assign({}, a.result, {
    _gmvText: '¥' + Number(a.result.gmv || 0).toLocaleString('zh-CN'),
    _atText: fmt(a.result.at)
  }) : null;

  return Object.assign({}, a, {
    _statusText: meta.text,
    _statusCls: meta.cls,
    _typeText: ACTIVITY_TYPES[a.type] || a.type,
    _startText: a.startAt,
    _endText: a.endAt,
    _rangeText: a.startAt && a.endAt ? a.startAt + ' ~ ' + a.endAt : '未设置周期',
    _spanText: span + ' 天',
    _phaseText: phase,
    _joinCount: Number(a.joinCount === undefined ? joins.length : a.joinCount),
    _approvedCount: Number(a.approvedCount === undefined ? approved.length : a.approvedCount),
    _pendingCount: Number(a.pendingCount === undefined
      ? joins.filter((j) => j.status === 'pending').length : a.pendingCount),
    _slotsText: (a.approvedCount === undefined ? approved.length : a.approvedCount) + '/' + (a.slots || 0),
    _joinList: joins,
    _result: result,
    _sd: Number.isNaN(sd) ? null : { y: new Date(sd).getFullYear(), m: new Date(sd).getMonth(), d: new Date(sd).getDate() },
    _ed: Number.isNaN(ed) ? null : { y: new Date(ed).getFullYear(), m: new Date(ed).getMonth(), d: new Date(ed).getDate() },
    // 按钮可见性：与服务端状态机保持一致（enrolling 才可报名；draft 才可"开放报名"）
    _canEnroll: st === 'draft',
    _canReview: joins.some((j) => j.status === 'pending'),
    _canOnline: st === 'enroll',
    _canEnd: st === 'online',
    _canDelete: st === 'draft' || st === 'ended',
    _flow: flowOf(st)
  });
}

function activityStats(stats, list) {
  const s = stats || {};
  const arr = list || [];
  const fallback = (k) => arr.filter((x) => x.status === k).length;
  const stat = {
    total: Number(s.total || arr.length || 0),
    draft: s.draft === undefined ? fallback('draft') : Number(s.draft || 0),
    enroll: s.enroll === undefined ? fallback('enroll') : Number(s.enroll || 0),
    online: s.online === undefined ? fallback('online') : Number(s.online || 0),
    ended: s.ended === undefined ? fallback('ended') : Number(s.ended || 0),
    pendingJoins: Number(s.pendingApplications || 0)
  };
  return {
    stats: stat,
    _tabCounts: {
      calendar: stat.total,
      all: stat.total,
      draft: stat.draft,
      enroll: stat.enroll,
      online: stat.online,
      ended: stat.ended
    }
  };
}

const activities = {
  ensureSeed() {
    return repos.content.activity.ensureSeed();
  },

  list(query) {
    return repos.content.activity.list(query).then((res) => {
      const list = (res.list || []).map(decorateActivity);
      const s = activityStats(res.stats, res.list);
      return { list, total: res.total, stats: s.stats, _tabCounts: s._tabCounts };
    });
  },

  detail(id) {
    return repos.content.activity.detail(id).then(decorateActivity);
  },

  create(payload) {
    return repos.content.activity.create(payload).then(decorateActivity);
  },

  update(id, payload) {
    return repos.content.activity.update(id, payload).then(decorateActivity);
  },

  changeStatus(id, status) {
    return repos.content.activity.changeStatus(id, status).then(decorateActivity);
  },

  remove(id) {
    return repos.content.activity.remove(id);
  },

  /** 平台代报名：opt = { id, sid, name, worksCount, discount } */
  addApplication(id, opt) {
    return repos.content.activity.addApplication(id, opt);
  },

  reviewApplication(id, appId, pass, note) {
    return repos.content.activity.reviewApplication(id, appId, pass, note);
  },

  /** @returns {Promise<number>} 实际处理条数（并发下可能小于入参数量） */
  batchReview(id, ids, pass) {
    return repos.content.activity.batchReview(id, ids, pass);
  },

  collectResult(id, payload) {
    return repos.content.activity.collectResult(id, payload).then(decorateActivity);
  },

  shopOptions() {
    return repos.content.shopOptions.list();
  }
};

module.exports = {
  ANNOUNCE_STATUS,
  ANNOUNCE_TYPES,
  ANNOUNCE_SCOPES,
  ACTIVITY_STATUS,
  ACTIVITY_TYPES,
  STATUS_FLOW,
  announcements,
  activities,
  decorateAnnouncement,
  decorateActivity
};
