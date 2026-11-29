const storage = require('../core/storage');
// utils/platform.js — 平台运营数据层（管理员专属）
//
// 与 utils/settings.js / pages/settings 的个人设置严格区分：
//   · 个人设置：通知偏好、隐私开关、账号安全、缓存 —— 每个用户自己的
//   · 平台设置：交易规则、结算周期、佣金费率、审核策略、风控阈值、平台公告 —— 全平台生效
//
// 覆盖 7 个后台模块：
//   ① 订单监控 admin-orders      异常订单识别 + 风控标记 + 人工干预
//   ② 售后仲裁 admin-dispute     仲裁单 + 证据 + 裁决
//   ③ 店铺资质 admin-shops       资质审核状态机 + 认证等级 + 年审
//   ④ 类目配置 admin-category    场景/器形/工艺三级类目 + 标签库
//   ⑤ 平台设置 admin-settings    交易/结算/风控参数 + 公告 + 运营开关
//   ⑥ 运营日历 admin-operations  运营活动（排期/报名/审核/效果回收）
//   ⑦ 平台公告 admin-announce    公告发布（定向/定时/状态机）
//
// 存储：
//   zhichi_platform_orders    订单风控附加信息 { [orderNo]: { risk, riskTags, flags, note, handledAt } }
//   zhichi_disputes           仲裁单
//   zhichi_shop_qualify       店铺资质状态 { [sid]: { status, licenseNo, docs, auditedAt, validUntil, level, note } }
//   zhichi_category_config    { scenes: [...], vessels: {...}, crafts: [...], tags: [...] }
//   zhichi_platform_settings  平台参数
//   zhichi_activities         运营活动（大促会场 / 主题排期 / 商家报名）
//   zhichi_announces          平台公告（草稿 / 定时 / 已发布 / 已下架）

const ORDERS_KEY = 'zhichi_platform_orders';
const DISPUTE_KEY = 'zhichi_disputes';
const QUALIFY_KEY = 'zhichi_shop_qualify';
const CATEGORY_KEY = 'zhichi_category_config';
const SETTINGS_KEY = 'zhichi_platform_settings';
const ACTIVITY_KEY = 'zhichi_activities';
const ANNOUNCE_KEY = 'zhichi_announces';

/* ============================================================
 * 通用
 * ============================================================ */
function load(key) { return storage.get(key) || null; }
function save(key, v) { storage.set(key, v); return v; }
function rid(prefix) {
  return prefix + String(Date.now()).slice(-8) + Math.floor(Math.random() * 900 + 100);
}

/* ============================================================
 * ① 订单监控
 * ============================================================
 * 风控标签由平台自动识别 + 人工标记两部分组成：
 *   自动：超时未发货 / 大额订单 / 售后中 / 同一买家短时多单 / 地址异常
 *   人工：管理员可在监控页手动标记「重点跟进」「疑似刷单」「已联系」
 */
const RISK = {
  normal: { text: '正常', cls: 'ok' },
  watch: { text: '关注', cls: 'watch' },
  high: { text: '高风险', cls: 'high' }
};

const RISK_TAGS = {
  timeout: '超时未发货',
  bigAmount: '大额订单',
  afterSale: '售后中',
  repeatBuyer: '短时多单',
  addressOdd: '地址异常',
  manualWatch: '人工标记',
  suspected: '疑似刷单'
};

// 发货时限（小时）——平台设置可改
const DEFAULT_SHIP_LIMIT = 48;

function loadOrdersMeta() { return load(ORDERS_KEY) || {}; }
function saveOrdersMeta(m) { return save(ORDERS_KEY, m); }

function getOrdersMeta(orderNo) {
  const m = loadOrdersMeta();
  return m[orderNo] || { risk: 'normal', tags: [], note: '', handledAt: 0 };
}

// 计算单条订单的风控信息（自动规则 + 人工标记合并）
function assessOrder(order, allOrders) {
  const meta = getOrdersMeta(order.orderNo);
  const tags = [];
  let level = 0; // 0 normal / 1 watch / 2 high

  const hours = (Date.now() - new Date(order.createdAt).getTime()) / 3600000;
  const limit = shipLimit();

  if (order.status === 'paid' && hours > limit) { tags.push('timeout'); level = Math.max(level, 2); }
  if (order.amount >= bigAmount()) { tags.push('bigAmount'); level = Math.max(level, 1); }
  if (order.status === 'afterSale') { tags.push('afterSale'); level = Math.max(level, 1); }

  // 同一买家（同收货地址）在 24 小时内下单 ≥ 3 次 → 短时多单
  const recent = (allOrders || []).filter((o) =>
    o.address === order.address &&
    Math.abs(new Date(o.createdAt).getTime() - new Date(order.createdAt).getTime()) < 86400000);
  if (recent.length >= 3) { tags.push('repeatBuyer'); level = Math.max(level, 1); }

  if (!order.address || order.address.length < 6) { tags.push('addressOdd'); level = Math.max(level, 1); }

  // 人工标记
  (meta.tags || []).forEach((t) => { if (tags.indexOf(t) < 0) tags.push(t); });
  if (meta.risk === 'high') level = 2;
  else if (meta.risk === 'watch') level = Math.max(level, 1);

  const risk = level === 2 ? 'high' : (level === 1 ? 'watch' : 'normal');
  return { risk, tags, note: meta.note || '', handledAt: meta.handledAt || 0 };
}

// 给订单挂上风控展示字段（WXML 铁律：全部预计算）
function decorateOrder(order, allOrders) {
  const a = assessOrder(order, allOrders);
  const created = new Date(order.createdAt);
  const pad = (n) => (n < 10 ? '0' + n : '' + n);
  const hours = (Date.now() - created.getTime()) / 3600000;
  const limit = shipLimit();

  return Object.assign({}, order, {
    _risk: a.risk,
    _riskText: RISK[a.risk].text,
    _riskCls: RISK[a.risk].cls,
    _tags: a.tags,
    _tagText: a.tags.map((t) => RISK_TAGS[t] || t).join(' · '),
    _hasTags: a.tags.length > 0,
    _note: a.note,
    _handled: !!a.handledAt,
    _timeText: pad(created.getMonth() + 1) + '-' + pad(created.getDate()) + ' ' +
      pad(created.getHours()) + ':' + pad(created.getMinutes()),
    _amountText: '¥' + Number(order.amount || 0).toLocaleString('zh-CN'),
    _waitText: order.status === 'paid'
      ? (hours > limit ? '已超时 ' + Math.floor(hours - limit) + ' 小时' : '剩余 ' + Math.max(0, Math.ceil(limit - hours)) + ' 小时')
      : '',
    _countText: order.count + ' 件',
    _firstProduct: (order.products && order.products[0]) ? order.products[0].title : '',
    _moreCount: order.products ? Math.max(0, order.products.length - 1) : 0,
    _addrText: order.address || '（无收货地址）'
  });
}

// 订单监控总览
function monitorStats(rawOrders, allOrders) {
  const list = rawOrders;
  const decorated = list.map((o) => decorateOrder(o, allOrders));
  const high = decorated.filter((o) => o._risk === 'high').length;
  const watch = decorated.filter((o) => o._risk === 'watch').length;
  const timeout = decorated.filter((o) => o._tags.indexOf('timeout') >= 0).length;
  const amount = list.reduce((s, o) => s + Number(o.amount || 0), 0);
  return {
    total: list.length,
    high,
    watch,
    abnormal: high + watch,
    timeout,
    amount,
    amountText: '¥' + Math.round(amount).toLocaleString('zh-CN'),
    afterSale: list.filter((o) => o.status === 'afterSale').length
  };
}

// 人工标记 / 解除
function markOrder(orderNo, patch) {
  const m = loadOrdersMeta();
  const cur = m[orderNo] || { risk: 'normal', tags: [], note: '', handledAt: 0 };
  m[orderNo] = Object.assign({}, cur, patch, { handledAt: Date.now() });
  saveOrdersMeta(m);
  return m[orderNo];
}

function clearOrderMark(orderNo) {
  const m = loadOrdersMeta();
  delete m[orderNo];
  saveOrdersMeta(m);
  return true;
}

/* ============================================================
 * ① 售后仲裁
 * ============================================================
 * 售后单（utils/aftersale）在「商家驳回」或「双方争议」时进入平台仲裁。
 */
const DISPUTE_STATUS = {
  pending: '待仲裁',
  reviewing: '仲裁中',
  resolved: '已裁决',
  closed: '已结案'
};

// 裁决结论
const VERDICT = {
  buyer: { text: '支持买家', desc: '按买家诉求退款/退货，商家承担往返运费' },
  seller: { text: '支持商家', desc: '驳回买家诉求，售后关闭' },
  partial: { text: '部分退款', desc: '平台居中调解，按比例退款' },
  redo: { text: '补发/换货', desc: '要求商家补发或换货，平台监督履约' }
};

// 常见争议原因分类（进入仲裁时归类，便于统计与匹配裁决模板）
const DISPUTE_REASONS = {
  broken: '运输破损',
  mismatch: '与描述不符',
  flaw: '存在瑕疵',
  fake: '真伪存疑',
  late: '发货超时',
  other: '其他争议'
};

// 裁决模板：预置文案 + 建议结论，降低仲裁员自由裁量差异
const VERDICT_TEMPLATES = [
  {
    id: 'vt1', name: '运输破损·举证充分',
    verdict: 'buyer', reason: 'broken',
    note: '买家提供的开箱视频与破损特写可相互印证，且签收时间与物流轨迹吻合，认定商品在运输途中受损，由商家承担退换及运费。'
  },
  {
    id: 'vt2', name: '运输破损·归属存疑',
    verdict: 'partial', reason: 'broken',
    note: '现有举证不足以区分发货前瑕疵与运输磕碰，鉴于双方均无恶意，平台居中调解按比例退款，双方各自承担部分损失。'
  },
  {
    id: 'vt3', name: '与描述不符·举证成立',
    verdict: 'buyer', reason: 'mismatch',
    note: '经比对买家放大细节图与商品详情页描述，工艺呈现与描述不符，商家未能提供有效反证，支持买家退货退款诉求。'
  },
  {
    id: 'vt4', name: '工艺特征·非瑕疵',
    verdict: 'seller', reason: 'flaw',
    note: '该处呈现符合手作陶瓷的天然特征（柴烧落灰 / 缩釉 / 开片），商家已在详情页如实标注，不属质量瑕疵，驳回买家诉求。'
  },
  {
    id: 'vt5', name: '补发换货·可履约',
    verdict: 'redo', reason: 'flaw',
    note: '商品确存在影响使用的缺陷，但商家具备同款补发能力，裁定由商家限期补发同款，平台监督履约并保留运费赔付。'
  },
  {
    id: 'vt6', name: '发货超时·平台判退',
    verdict: 'buyer', reason: 'late',
    note: '商家未在平台承诺时限内发货且未主动沟通说明，构成违约，支持买家全额退款，商家承担相应责任记录。'
  }
];

// 仲裁员备注类型
const NOTE_TAGS = ['待补举证', '已联系双方', '需现场鉴定', '涉诉风险', '建议和解'];

// 超时自动升级阈值（小时）：待仲裁超过该时长 → 标记为紧急并升级处理
const DISPUTE_ESCALATE_HOURS = 24;

function loadDisputes() { return load(DISPUTE_KEY) || []; }
function saveDisputes(l) { return save(DISPUTE_KEY, l); }
function listDisputes() { return loadDisputes().slice(); }
function getDispute(no) { return loadDisputes().find((d) => d.no === no) || null; }

function createDispute(payload) {
  const list = loadDisputes();
  const item = Object.assign({
    no: rid('DP'),
    status: 'pending',
    verdict: '',
    refundAmount: 0,
    reason: '',
    reasonKey: '',
    buyerClaim: '',
    sellerReply: '',
    evidences: [],
    evidenceDetails: [],
    arbNotes: [],
    timeline: [{ at: Date.now(), text: '买家申请平台介入' }],
    escalated: false,
    createdAt: Date.now()
  }, payload || {});
  list.unshift(item);
  saveDisputes(list);
  return item;
}

function updateDispute(no, patch) {
  const list = loadDisputes().map((d) => (d.no === no ? Object.assign({}, d, patch) : d));
  saveDisputes(list);
  return list.find((d) => d.no === no);
}

// 追加时间轴
function pushTimeline(no, text) {
  const d = getDispute(no);
  if (!d) return null;
  const timeline = (d.timeline || []).concat([{ at: Date.now(), text }]);
  return updateDispute(no, { timeline });
}

/* ---------- 仲裁员备注（双向沟通记录） ---------- */
function addArbNote(no, text, tag) {
  const d = getDispute(no);
  if (!d) return { ok: false, reason: '仲裁单不存在' };
  const t = String(text || '').trim();
  if (!t) return { ok: false, reason: '请填写备注内容' };
  const notes = (d.arbNotes || []).concat([{ at: Date.now(), text: t, tag: tag || '' }]);
  updateDispute(no, { arbNotes: notes });
  pushTimeline(no, '仲裁员备注' + (tag ? '「' + tag + '」' : '') + '：' + t);
  return { ok: true, notes };
}

/* ---------- 超时自动升级 ---------- */
// 扫描所有待仲裁单，把超过阈值的标记为 escalated；返回本次升级的条目
function escalateOverdue() {
  const list = loadDisputes();
  const now = Date.now();
  const upgraded = [];
  const next = list.map((d) => {
    if (d.status !== 'pending' || d.escalated) return d;
    const hours = (now - (d.createdAt || now)) / 3600000;
    if (hours <= DISPUTE_ESCALATE_HOURS) return d;
    upgraded.push(d.no);
    const timeline = (d.timeline || []).concat([{
      at: now,
      text: '超 ' + DISPUTE_ESCALATE_HOURS + ' 小时未受理，自动升级为优先处理'
    }]);
    return Object.assign({}, d, { escalated: true, escalatedAt: now, timeline });
  });
  if (upgraded.length) saveDisputes(next);
  return upgraded;
}

/* ---------- 批量处理 ---------- */
// 批量受理多张仲裁单
function batchStartReview(nos) {
  const ids = nos || [];
  let n = 0;
  ids.forEach((no) => {
    const d = getDispute(no);
    if (!d || d.status !== 'pending') return;
    updateDispute(no, { status: 'reviewing' });
    pushTimeline(no, '平台批量受理，进入仲裁中');
    n++;
  });
  return { ok: true, count: n };
}

// 批量结案
function batchClose(nos) {
  const ids = nos || [];
  let n = 0;
  ids.forEach((no) => {
    const d = getDispute(no);
    if (!d || d.status !== 'resolved') return;
    updateDispute(no, { status: 'closed', closedAt: Date.now() });
    pushTimeline(no, '平台批量结案归档');
    n++;
  });
  return { ok: true, count: n };
}

// 平台裁决
function resolveDispute(no, verdict, refundAmount, note, templateId) {
  const d = getDispute(no);
  if (!d) return { ok: false, reason: '仲裁单不存在' };
  if (!VERDICT[verdict]) return { ok: false, reason: '请选择裁决结论' };
  if (verdict === 'partial' && !(refundAmount > 0)) {
    return { ok: false, reason: '部分退款需填写退款金额' };
  }

  const amount = verdict === 'partial' ? Number(refundAmount)
    : (verdict === 'buyer' ? Number(d.refundAmount || 0) : 0);

  const tpl = VERDICT_TEMPLATES.find((t) => t.id === templateId);
  const finalNote = String(note || '').trim() || (tpl ? tpl.note : '');

  const timeline = (d.timeline || []).concat([{
    at: Date.now(),
    text: '平台裁决：' + VERDICT[verdict].text + (amount ? '（退款 ¥' + amount + '）' : '') +
      (finalNote ? ' · ' + finalNote.slice(0, 40) : '')
  }]);

  updateDispute(no, {
    status: 'resolved',
    verdict,
    refundAmount: amount,
    verdictNote: finalNote,
    verdictTemplate: templateId || '',
    resolvedAt: Date.now(),
    timeline
  });

  // 裁决后回写订单与商家信用
  applyVerdictEffects(d, verdict, amount);

  return { ok: true, dispute: getDispute(no), amount };
}

// 裁决生效后的联动：订单标记 + 商家信用分
function applyVerdictEffects(d, verdict, amount) {
  // ① 订单：写入平台裁决结论，供订单监控页展示
  if (d.orderNo) {
    markOrder(d.orderNo, {
      note: '平台仲裁裁决：' + VERDICT[verdict].text + (amount ? '（退款 ¥' + amount + '）' : ''),
      tags: verdict === 'seller' ? ['suspected'] : []
    });
  }
  // ② 商家信用分：支持商家 +2，部分退款 -3，其余 -6
  const delta = verdict === 'seller' ? 2 : (verdict === 'partial' ? -3 : -6);
  if (d.shopSid) {
    const c = loadCredit();
    c[d.shopSid] = Number(c[d.shopSid] || 100) + delta;
    saveCredit(c);
  }
}

/* ---------- 商家信用分 ---------- */
const CREDIT_KEY = 'zhichi_shop_credit';
function loadCredit() { return load(CREDIT_KEY) || {}; }
function saveCredit(c) { return save(CREDIT_KEY, c); }
function getCredit(sid) { return Number(loadCredit()[sid] || 100); }

function closeDispute(no) {
  return updateDispute(no, { status: 'closed', closedAt: Date.now() });
}

function disputeStats() {
  const list = loadDisputes();
  return {
    total: list.length,
    pending: list.filter((d) => d.status === 'pending').length,
    reviewing: list.filter((d) => d.status === 'reviewing').length,
    resolved: list.filter((d) => d.status === 'resolved').length,
    closed: list.filter((d) => d.status === 'closed').length,
    escalated: list.filter((d) => d.escalated && d.status === 'pending').length,
    refundTotal: list.filter((d) => d.verdict).reduce((s, d) => s + Number(d.refundAmount || 0), 0)
  };
}

// 按争议原因统计（用于仲裁页「原因分布」）
function disputeReasonStats() {
  const list = loadDisputes();
  const keys = Object.keys(DISPUTE_REASONS);
  return keys.map((k) => ({
    key: k,
    name: DISPUTE_REASONS[k],
    count: list.filter((d) => d.reasonKey === k || d.reason === DISPUTE_REASONS[k]).length
  }));
}

// 仲裁单展示字段预计算
function decorateDispute(d) {
  const st = d.status || 'pending';
  const v = d.verdict ? VERDICT[d.verdict] : null;
  const created = new Date(d.createdAt || Date.now());
  const pad = (n) => (n < 10 ? '0' + n : '' + n);
  const hours = Math.floor((Date.now() - (d.createdAt || Date.now())) / 3600000);

  const evDetails = d.evidenceDetails || [];
  const notes = d.arbNotes || [];
  const fmtAt = (ts) => {
    const dt = new Date(ts);
    return pad(dt.getMonth() + 1) + '-' + pad(dt.getDate()) + ' ' +
      pad(dt.getHours()) + ':' + pad(dt.getMinutes());
  };

  return Object.assign({}, d, {
    _reasonName: DISPUTE_REASONS[d.reasonKey] || d.reason || '其他争议',
    _statusText: DISPUTE_STATUS[st] || st,
    _statusCls: st === 'pending' ? 'urgent' : (st === 'closed' ? 'done' : 'doing'),
    _verdictText: v ? v.text : '',
    _verdictDesc: v ? v.desc : '',
    _refundText: d.refundAmount ? '¥' + Number(d.refundAmount).toLocaleString('zh-CN') : '—',
    _timeText: pad(created.getMonth() + 1) + '-' + pad(created.getDate()) + ' ' +
      pad(created.getHours()) + ':' + pad(created.getMinutes()),
    _ageText: hours < 24 ? hours + ' 小时前' : Math.floor(hours / 24) + ' 天前',
    _ageHours: hours,
    _urgency: st === 'pending' && hours > DISPUTE_ESCALATE_HOURS,
    _escalated: !!d.escalated,
    _evidenceCount: (d.evidences || []).length,
    // 证据材料：名称 + 类型 + 提交方 + 备注（逐条查看）
    _evidenceList: evDetails.length
      ? evDetails.map((e) => ({
          name: e.name, from: e.from || '买家', kind: e.kind || '图片', note: e.note || '',
          _fromText: (e.from || '买家') + ' · ' + (e.kind || '图片'),
          _at: e.at ? fmtAt(e.at) : ''
        }))
      : (d.evidences || []).map((n) => ({
          name: n, from: '买家', kind: '图片', note: '', _fromText: '买家 · 图片', _at: ''
        })),
    // 仲裁员备注（双向沟通记录）
    _noteList: notes.map((n) => ({
      text: n.text, tag: n.tag || '', _at: fmtAt(n.at), _tagText: n.tag || '备注'
    })),
    _noteCount: notes.length,
    _timelineText: (d.timeline || []).map((t) => ({ text: t.text, _at: fmtAt(t.at) })),
    _canResolve: st === 'pending' || st === 'reviewing',
    _canClose: st === 'resolved',
    _canBatch: st === 'pending',
    _creditText: d.shopSid ? getCredit(d.shopSid) + ' 分' : '—'
  });
}

/* ============================================================
 * ③ 店铺资质管理
 * ============================================================
 * 资质状态机：pending（待审核）→ approved（已认证） / rejected（已驳回）
 *              approved → auditing（年审中）→ approved / suspended（暂停）
 */
const QUALIFY_STATUS = {
  pending: { text: '待审核', cls: 'pending' },
  approved: { text: '已认证', cls: 'ok' },
  rejected: { text: '已驳回', cls: 'bad' },
  auditing: { text: '年审中', cls: 'doing' },
  suspended: { text: '已暂停', cls: 'bad' }
};

const QUALIFY_DOCS = {
  license: '营业执照',
  idcard: '法人身份证',
  cert: '工艺师证书',
  workshop: '工作室产权/租赁',
  brand: '商标注册证'
};

// 各证照的必填性与审核要点（逐项审核依据）
const QUALIFY_DOC_META = {
  license: { required: true, tip: '须核验经营范围含陶瓷制品、统一社会信用代码有效' },
  idcard: { required: true, tip: '法人身份证正反面清晰、在有效期内、与营业执照一致' },
  cert: { required: false, tip: '工艺师 / 大师证书，决定认证等级（认证/优选/大师）' },
  workshop: { required: false, tip: '工作室产权证明或租赁合同，用于核实经营场所' },
  brand: { required: false, tip: '商标注册证，拥有自有品牌的商家建议提供' }
};

// 驳回原因模板（按缺失证照 / 常见问题分类）
const REJECT_TEMPLATES = [
  { key: 'license', name: '营业执照信息不一致', detail: '营业执照登记的经营范围与陶瓷制品不符，或统一社会信用代码无法在公示系统核验。' },
  { key: 'idcard', name: '法人身份证缺失或过期', detail: '法人身份证正反面未提供或已过有效期，请重新上传在有效期内的证件。' },
  { key: 'cert', name: '工艺师证书已过期', detail: '提交的工艺师 / 大师证书已超出有效期，请提供最新证书或在有效期内补交。' },
  { key: 'workshop', name: '工作室地址无法核实', detail: '工作室产权 / 租赁材料不完整，经营地址无法核实，请补充完整材料。' },
  { key: 'brand', name: '商标注册证未提供', detail: '店铺宣传中含自有品牌，但未提供对应商标注册证，请补交或移除品牌宣传。' },
  { key: 'blur', name: '证照图片模糊不可辨', detail: '上传的证照图片分辨率过低或反光遮挡，关键字段不可辨认，请重新拍摄上传。' },
  { key: 'other', name: '其他材料问题', detail: '提交材料存在其他不符合入驻规范的问题，具体见平台补充说明。' }
];

// 证照有效期预警阈值（天）
const QUALIFY_WARN_DAYS = 90;

function loadQualify() { return load(QUALIFY_KEY) || {}; }
function saveQualify(q) { return save(QUALIFY_KEY, q); }

function getQualify(sid) {
  const q = loadQualify();
  return q[sid] || {
    status: 'pending', level: '', licenseNo: '', docs: [], region: '', note: '',
    appliedAt: 0, docReviews: {}, history: []
  };
}

// 覆盖内置种子（首次访问生成）
function setQualify(sid, patch, historyText) {
  const q = loadQualify();
  const prev = getQualify(sid);
  const history = (prev.history || []).concat(
    historyText ? [{ at: Date.now(), text: historyText }] : []
  );
  q[sid] = Object.assign({}, prev, patch, { auditedAt: Date.now(), history });
  saveQualify(q);
  return q[sid];
}

// 逐项证照审核：标记单份证照为 通过 / 驳回
function reviewDoc(sid, docKey, pass, note) {
  if (!QUALIFY_DOCS[docKey]) return { ok: false, reason: '未知证照类型' };
  const cur = getQualify(sid);
  const docReviews = Object.assign({}, cur.docReviews || {});
  docReviews[docKey] = {
    pass: !!pass,
    note: note || (pass ? '材料核验通过' : '材料不符合要求'),
    at: Date.now()
  };
  setQualify(sid, { docReviews }, '证照「' + QUALIFY_DOCS[docKey] + '」' + (pass ? '核验通过' : '核验驳回：' + (note || '不符合要求')));
  return { ok: true, docReviews };
}

function auditShop(sid, action, note) {
  const map = {
    approve: { status: 'approved', note: note || '资质审核通过' },
    reject: { status: 'rejected', note: note || '资质材料不完整' },
    suspend: { status: 'suspended', note: note || '资质到期未年审，暂停经营' },
    auditYear: { status: 'auditing', note: note || '年度资质复核中' },
    resume: { status: 'approved', note: note || '年审通过，恢复经营' }
  };
  if (!map[action]) return { ok: false, reason: '未知操作' };
  const texts = {
    approve: '资质审核通过，店铺获得认证标识',
    reject: '资质申请驳回：' + (note || '材料不完整'),
    suspend: '店铺经营暂停：' + (note || '资质到期未年审'),
    auditYear: '发起年度资质复核',
    resume: '年审通过，恢复店铺经营'
  };
  return { ok: true, qualify: setQualify(sid, map[action], texts[action]) };
}

// 批量通过：对多个待审 / 年审中店铺一次性通过
function batchApprove(sids) {
  const ids = sids || [];
  let n = 0;
  ids.forEach((sid) => {
    const q = getQualify(sid);
    if (q.status !== 'pending' && q.status !== 'auditing') return;
    auditShop(sid, 'approve', '批量审核通过');
    n++;
  });
  return { ok: true, count: n };
}

// 证照有效期预警：返回即将到期（≤阈值）或已过期的店铺
function qualifyExpiring(shops) {
  const list = (shops || []).map((s) => {
    const q = getQualify(s.sid);
    if (!q.validUntil) return null;
    const end = new Date(q.validUntil + 'T23:59:59').getTime();
    if (isNaN(end)) return null;
    const days = Math.ceil((end - Date.now()) / 86400000);
    if (days > QUALIFY_WARN_DAYS) return null;
    return {
      sid: s.sid, shopName: s.shopName, validUntil: q.validUntil, days,
      _expired: days < 0,
      _warnText: days < 0 ? '已过期 ' + Math.abs(days) + ' 天' : '剩余 ' + days + ' 天'
    };
  }).filter(Boolean);
  return list.sort((a, b) => a.days - b.days);
}

// 店铺资质展示字段
function decorateShop(shop, worksCount) {
  const q = getQualify(shop.sid);
  const st = q.status || 'pending';
  const reviews = q.docReviews || {};
  const docs = q.docs || [];

  // 逐项证照审核状态（供五类证照逐项确认）
  const certList = Object.keys(QUALIFY_DOCS).map((k) => {
    const provided = docs.indexOf(k) >= 0;
    const r = reviews[k] || null;
    return {
      key: k,
      name: QUALIFY_DOCS[k],
      provided,
      required: QUALIFY_DOC_META[k].required,
      tip: QUALIFY_DOC_META[k].tip,
      reviewed: !!r,
      pass: r ? !!r.pass : false,
      note: r ? r.note : '',
      _stateText: !provided ? '未提交' : (r ? (r.pass ? '已通过' : '已驳回') : '待核验'),
      _stateCls: !provided ? 'none' : (r ? (r.pass ? 'ok' : 'bad') : 'todo')
    };
  });

  // 有效期预警
  let validDays = null;
  if (q.validUntil) {
    const end = new Date(q.validUntil + 'T23:59:59').getTime();
    if (!isNaN(end)) validDays = Math.ceil((end - Date.now()) / 86400000);
  }
  const expiring = validDays !== null && validDays <= QUALIFY_WARN_DAYS;

  // 变更历史
  const history = (q.history || []).map((h) => ({
    text: h.text, _at: fmtDate(h.at)
  }));

  return Object.assign({}, shop, {
    _status: st,
    _statusText: QUALIFY_STATUS[st].text,
    _statusCls: QUALIFY_STATUS[st].cls,
    _licenseText: q.licenseNo || '未提交',
    _regionText: q.region || shop.region || '',
    _docCount: docs.length,
    _docText: docs.map((d) => QUALIFY_DOCS[d] || d).join(' · ') || '未上传',
    _certList: certList,
    _certReviewed: certList.filter((c) => c.reviewed).length,
    _certPassed: certList.filter((c) => c.reviewed && c.pass).length,
    _missingRequired: certList.filter((c) => c.required && !c.provided).length,
    _workCount: worksCount || 0,
    _auditedText: q.auditedAt ? fmtDate(q.auditedAt) : '—',
    _appliedText: q.appliedAt ? fmtDate(q.appliedAt) : '—',
    _note: q.note || '',
    _validText: q.validUntil ? q.validUntil : '长期有效',
    _validDays: validDays,
    _expiring: expiring,
    _expired: validDays !== null && validDays < 0,
    _validWarnText: validDays === null ? '' :
      (validDays < 0 ? '已过期 ' + Math.abs(validDays) + ' 天'
        : (expiring ? '剩余 ' + validDays + ' 天到期' : '剩余 ' + validDays + ' 天')),
    _historyList: history,
    _historyCount: history.length,
    _credit: getCredit(shop.sid),
    _canApprove: st === 'pending' || st === 'auditing',
    _canReject: st === 'pending' || st === 'auditing',
    _canSuspend: st === 'approved',
    _canResume: st === 'suspended',
    _stars: shop.level === 'master' ? 3 : (shop.level === 'opt' ? 2 : 1)
  });
}

function fmtDate(ts) {
  const d = new Date(ts);
  const pad = (n) => (n < 10 ? '0' + n : '' + n);
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
}

function qualifyStats(shops) {
  const list = shops.map((s) => getQualify(s.sid));
  const expiring = qualifyExpiring(shops);
  return {
    total: shops.length,
    pending: list.filter((q) => q.status === 'pending').length,
    approved: list.filter((q) => q.status === 'approved').length,
    rejected: list.filter((q) => q.status === 'rejected').length,
    auditing: list.filter((q) => q.status === 'auditing').length,
    suspended: list.filter((q) => q.status === 'suspended').length,
    expiring: expiring.length,
    expired: expiring.filter((e) => e._expired).length
  };
}

/* ============================================================
 * ④ 类目与标签配置
 * ============================================================
 * 场景（一级）→ 器形（二级 subs）→ 工艺（三级 crafts + subs）
 * 全部可增删改、启用停用、排序；另维护独立标签库。
 */
function defaultCategoryConfig() {
  const { scenes, crafts } = require('../data/products');
  return {
    scenes: scenes.filter((s) => s.id !== 'all').map((s, i) => ({
      id: s.id, name: s.name, desc: s.desc || '', subs: (s.subs || []).slice(),
      tags: (s.hot || []).map((n) => 't' + (['柴烧', '手绘', '天青釉', '青花', '窑变', '开片',
        '现货', '可定制', '大师作品', '孤品'].indexOf(n) + 1)).filter((x) => x !== 't0'),
      enabled: true, sort: i
    })),
    crafts: crafts.filter((c) => c.id !== 'all').map((c, i) => ({
      id: c.id, name: c.name, subs: (c.subs || []).slice(), check: c.check || '',
      enabled: true, sort: i
    })),
    tags: [
      { id: 't1', name: '柴烧', group: '工艺特征', enabled: true, hot: true },
      { id: 't2', name: '手绘', group: '工艺特征', enabled: true, hot: true },
      { id: 't3', name: '天青釉', group: '釉色', enabled: true, hot: false },
      { id: 't4', name: '青花', group: '釉色', enabled: true, hot: true },
      { id: 't5', name: '窑变', group: '工艺特征', enabled: true, hot: false },
      { id: 't6', name: '开片', group: '工艺特征', enabled: true, hot: false },
      { id: 't7', name: '现货', group: '交易属性', enabled: true, hot: false },
      { id: 't8', name: '可定制', group: '交易属性', enabled: true, hot: false },
      { id: 't9', name: '大师作品', group: '认证等级', enabled: true, hot: false },
      { id: 't10', name: '孤品', group: '交易属性', enabled: false, hot: false }
    ]
  };
}

function loadCategory() {
  const saved = load(CATEGORY_KEY);
  if (saved && saved.scenes && saved.crafts) return saved;
  const d = defaultCategoryConfig();
  save(CATEGORY_KEY, d);
  return d;
}
function saveCategory(c) { return save(CATEGORY_KEY, c); }

function catStats() {
  const c = loadCategory();
  const subs = c.scenes.reduce((s, x) => s + x.subs.length, 0);
  const craftSubs = c.crafts.reduce((s, x) => s + x.subs.length, 0);
  const bindings = c.scenes.reduce((s, x) => s + (x.tags || []).length, 0);
  return {
    sceneCount: c.scenes.length,
    sceneEnabled: c.scenes.filter((x) => x.enabled).length,
    vesselCount: subs,
    craftCount: c.crafts.length,
    craftEnabled: c.crafts.filter((x) => x.enabled).length,
    craftSubCount: craftSubs,
    tagCount: c.tags.length,
    tagEnabled: c.tags.filter((t) => t.enabled).length,
    tagHot: c.tags.filter((t) => t.hot).length,
    bindingCount: bindings
  };
}

// --- 类目增删改 ---
function addScene(payload) {
  const c = loadCategory();
  const id = payload.id || rid('sc').toLowerCase();
  if (!payload.name) return { ok: false, reason: '请填写类目名称' };
  if (c.scenes.some((s) => s.name === payload.name)) return { ok: false, reason: '该类目名称已存在' };
  c.scenes.push({
    id, name: payload.name, desc: payload.desc || '', subs: [],
    tags: [], enabled: true, sort: c.scenes.length
  });
  saveCategory(c);
  return { ok: true, category: c };
}

function updateScene(id, patch) {
  const c = loadCategory();
  c.scenes = c.scenes.map((s) => (s.id === id ? Object.assign({}, s, patch) : s));
  saveCategory(c);
  return { ok: true, category: c };
}

// 被引用类目删除保护：类目下若有器形 / 已绑定标签，需二次确认
function sceneRefs(id) {
  const c = loadCategory();
  const s = c.scenes.find((x) => x.id === id);
  if (!s) return { ok: false, reason: '类目不存在' };
  const tags = s.tags || [];
  return {
    ok: true,
    subs: s.subs.length,
    tags: tags.length,
    blocked: s.subs.length > 0 && tags.length > 0
  };
}

function removeScene(id, force) {
  const c = loadCategory();
  const s = c.scenes.find((x) => x.id === id);
  if (!s) return { ok: false, reason: '类目不存在' };
  const refs = sceneRefs(id);
  // 有器形或绑定标签时，需显式 force 才允许删除（WXML 侧弹二次确认）
  if (refs.ok && (refs.subs > 0 || refs.tags > 0) && !force) {
    return {
      ok: false, needConfirm: true,
      reason: '该类目下仍有 ' + refs.subs + ' 个器形、' + refs.tags + ' 个绑定标签'
    };
  }
  c.scenes = c.scenes.filter((x) => x.id !== id);
  saveCategory(c);
  return { ok: true };
}

// 类目排序：上移 / 下移（在同一数组内交换 sort 与位置）
function moveScene(id, dir) {
  const c = loadCategory();
  const i = c.scenes.findIndex((s) => s.id === id);
  if (i < 0) return { ok: false, reason: '类目不存在' };
  const j = dir === 'up' ? i - 1 : i + 1;
  if (j < 0 || j >= c.scenes.length) return { ok: false, reason: '已到边界' };
  const arr = c.scenes.slice();
  const t = arr[i]; arr[i] = arr[j]; arr[j] = t;
  arr.forEach((s, k) => { s.sort = k; });
  c.scenes = arr;
  saveCategory(c);
  return { ok: true, category: c };
}

function moveCraft(id, dir) {
  const c = loadCategory();
  const i = c.crafts.findIndex((x) => x.id === id);
  if (i < 0) return { ok: false, reason: '工艺不存在' };
  const j = dir === 'up' ? i - 1 : i + 1;
  if (j < 0 || j >= c.crafts.length) return { ok: false, reason: '已到边界' };
  const arr = c.crafts.slice();
  const t = arr[i]; arr[i] = arr[j]; arr[j] = t;
  arr.forEach((x, k) => { x.sort = k; });
  c.crafts = arr;
  saveCategory(c);
  return { ok: true, category: c };
}

// 类目与标签关联：为场景绑定 / 解绑标签
function bindTag(sceneId, tagId) {
  const c = loadCategory();
  const s = c.scenes.find((x) => x.id === sceneId);
  if (!s) return { ok: false, reason: '类目不存在' };
  if (!c.tags.some((t) => t.id === tagId)) return { ok: false, reason: '标签不存在' };
  const tags = (s.tags || []).slice();
  if (tags.indexOf(tagId) < 0) tags.push(tagId);
  s.tags = tags;
  saveCategory(c);
  return { ok: true, category: c };
}

function unbindTag(sceneId, tagId) {
  const c = loadCategory();
  const s = c.scenes.find((x) => x.id === sceneId);
  if (!s) return { ok: false, reason: '类目不存在' };
  s.tags = (s.tags || []).filter((t) => t !== tagId);
  saveCategory(c);
  return { ok: true, category: c };
}

// 器形（二级）增删
function addVessel(sceneId, name) {
  const c = loadCategory();
  const sc = c.scenes.find((s) => s.id === sceneId);
  if (!sc) return { ok: false, reason: '类目不存在' };
  const n = String(name || '').trim();
  if (!n) return { ok: false, reason: '请填写器形名称' };
  if (sc.subs.indexOf(n) >= 0) return { ok: false, reason: '该器形已存在' };
  sc.subs.push(n);
  saveCategory(c);
  return { ok: true, category: c };
}

function removeVessel(sceneId, name) {
  const c = loadCategory();
  const sc = c.scenes.find((s) => s.id === sceneId);
  if (!sc) return { ok: false, reason: '类目不存在' };
  if (sc.subs.length <= 1) return { ok: false, reason: '至少保留一个器形' };
  sc.subs = sc.subs.filter((x) => x !== name);
  saveCategory(c);
  return { ok: true, category: c };
}

// 工艺（三级）增删改
function addCraft(payload) {
  const c = loadCategory();
  if (!payload.name) return { ok: false, reason: '请填写工艺名称' };
  if (c.crafts.some((x) => x.name === payload.name)) return { ok: false, reason: '该工艺名称已存在' };
  c.crafts.push({
    id: payload.id || rid('cf').toLowerCase(),
    name: payload.name, subs: [], check: payload.check || '',
    enabled: true, sort: c.crafts.length
  });
  saveCategory(c);
  return { ok: true, category: c };
}

function updateCraft(id, patch) {
  const c = loadCategory();
  c.crafts = c.crafts.map((x) => (x.id === id ? Object.assign({}, x, patch) : x));
  saveCategory(c);
  return { ok: true, category: c };
}

function removeCraft(id) {
  const c = loadCategory();
  c.crafts = c.crafts.filter((x) => x.id !== id);
  saveCategory(c);
  return { ok: true };
}

function addCraftSub(craftId, name) {
  const c = loadCategory();
  const cf = c.crafts.find((x) => x.id === craftId);
  if (!cf) return { ok: false, reason: '工艺不存在' };
  const n = String(name || '').trim();
  if (!n) return { ok: false, reason: '请填写细分名称' };
  if (cf.subs.indexOf(n) >= 0) return { ok: false, reason: '该细分已存在' };
  cf.subs.push(n);
  saveCategory(c);
  return { ok: true, category: c };
}

function removeCraftSub(craftId, name) {
  const c = loadCategory();
  const cf = c.crafts.find((x) => x.id === craftId);
  if (!cf) return { ok: false, reason: '工艺不存在' };
  cf.subs = cf.subs.filter((x) => x !== name);
  saveCategory(c);
  return { ok: true, category: c };
}

// --- 标签库 ---
function addTag(payload) {
  const c = loadCategory();
  const n = String(payload.name || '').trim();
  if (!n) return { ok: false, reason: '请填写标签名称' };
  if (c.tags.some((t) => t.name === n)) return { ok: false, reason: '该标签已存在' };
  c.tags.push({
    id: rid('tag').toLowerCase(), name: n,
    group: payload.group || '其他', enabled: true, hot: !!payload.hot
  });
  saveCategory(c);
  return { ok: true, category: c };
}

function updateTag(id, patch) {
  const c = loadCategory();
  c.tags = c.tags.map((t) => (t.id === id ? Object.assign({}, t, patch) : t));
  saveCategory(c);
  return { ok: true, category: c };
}

function removeTag(id) {
  const c = loadCategory();
  c.tags = c.tags.filter((t) => t.id !== id);
  // 同步解绑所有类目对该标签的引用，避免悬空引用
  c.scenes = c.scenes.map((s) => Object.assign({}, s, {
    tags: (s.tags || []).filter((t) => t !== id)
  }));
  saveCategory(c);
  return { ok: true, category: c };
}

// 标签被引用统计：某标签被多少个类目绑定
function tagUsage(tagId) {
  const c = loadCategory();
  return c.scenes.filter((s) => (s.tags || []).indexOf(tagId) >= 0).length;
}

// 标签批量操作：enable / disable / hot / unhot
function batchTags(ids, action) {
  const list = ids || [];
  if (!list.length) return { ok: false, reason: '请先选择标签' };
  const c = loadCategory();
  c.tags = c.tags.map((t) => {
    if (list.indexOf(t.id) < 0) return t;
    if (action === 'enable') return Object.assign({}, t, { enabled: true });
    if (action === 'disable') return Object.assign({}, t, { enabled: false });
    if (action === 'hot') return Object.assign({}, t, { hot: true });
    if (action === 'unhot') return Object.assign({}, t, { hot: false });
    return t;
  });
  saveCategory(c);
  return { ok: true, category: c, count: list.length };
}

// 标签批量删除（同步解绑）
function batchRemoveTags(ids) {
  const list = ids || [];
  if (!list.length) return { ok: false, reason: '请先选择标签' };
  const c = loadCategory();
  c.tags = c.tags.filter((t) => list.indexOf(t.id) < 0);
  c.scenes = c.scenes.map((s) => Object.assign({}, s, {
    tags: (s.tags || []).filter((t) => list.indexOf(t) < 0)
  }));
  saveCategory(c);
  return { ok: true, category: c, count: list.length };
}

/* ============================================================
 * ⑥ 运营日历与活动
 * ============================================================
 * 平台大促 / 主题会场 / 商家报名排期：
 *   draft（筹备中）→ enroll（报名中）→ review（审核中）→ online（上线中）→ ended（已结束）
 * 每个活动含报名商家清单，可逐个审核通过 / 驳回；活动结束后回收效果数据。
 */
const ACTIVITY_STATUS = {
  draft: { text: '筹备中', cls: 'draft' },
  enroll: { text: '报名中', cls: 'enroll' },
  review: { text: '审核中', cls: 'review' },
  online: { text: '上线中', cls: 'online' },
  ended: { text: '已结束', cls: 'ended' }
};

// 活动类型
const ACTIVITY_TYPES = {
  sale: '平台大促',
  theme: '主题会场',
  festival: '节令专题',
  newuser: '新客活动',
  clear: '清仓专场'
};

function loadActivities() { return load(ACTIVITY_KEY) || []; }
function saveActivities(l) { return save(ACTIVITY_KEY, l); }
function listActivities() { return loadActivities().slice(); }
function getActivity(id) { return loadActivities().find((a) => a.id === id) || null; }

function createActivity(payload) {
  const list = loadActivities();
  const p = payload || {};
  if (!p.title) return { ok: false, reason: '请填写活动名称' };
  if (!p.startAt || !p.endAt) return { ok: false, reason: '请选择活动起止日期' };
  if (new Date(p.endAt) <= new Date(p.startAt)) return { ok: false, reason: '结束日期需晚于开始日期' };
  const item = {
    id: p.id || rid('AC').toLowerCase(),
    title: p.title,
    type: p.type || 'theme',
    banner: p.banner || '',
    desc: p.desc || '',
    startAt: p.startAt,
    endAt: p.endAt,
    status: 'draft',
    slots: Number(p.slots || 0) || 50,
    minDiscount: Number(p.minDiscount || 0) || 0,
    joins: [],
    result: null,
    createdAt: Date.now()
  };
  list.unshift(item);
  saveActivities(list);
  return { ok: true, activity: item };
}

function updateActivity(id, patch) {
  const list = loadActivities();
  list.forEach((a, i) => { if (a.id === id) list[i] = Object.assign({}, a, patch); });
  saveActivities(list);
  return { ok: true, activity: getActivity(id) };
}

function removeActivity(id) {
  saveActivities(loadActivities().filter((a) => a.id !== id));
  return { ok: true };
}

// 活动状态流转
function setActivityStatus(id, status) {
  if (!ACTIVITY_STATUS[status]) return { ok: false, reason: '未知状态' };
  const a = getActivity(id);
  if (!a) return { ok: false, reason: '活动不存在' };
  // 上线需至少 1 家报名商家通过审核
  if (status === 'online' && !(a.joins || []).some((j) => j.status === 'approved')) {
    return { ok: false, reason: '至少需 1 家商家审核通过后才能上线' };
  }
  return { ok: true, activity: updateActivity(id, { status }).activity };
}

// 商家报名
function joinActivity(id, payload) {
  const a = getActivity(id);
  if (!a) return { ok: false, reason: '活动不存在' };
  if (a.status !== 'enroll') return { ok: false, reason: '当前不在报名期' };
  const p = payload || {};
  if (!p.shopName) return { ok: false, reason: '请选择报名商家' };
  const joins = (a.joins || []).slice();
  if (joins.some((j) => j.shopName === p.shopName)) return { ok: false, reason: '该商家已报名' };
  if (joins.length >= a.slots) return { ok: false, reason: '报名席位已满' };
  joins.push({
    id: rid('jn').toLowerCase(),
    shopName: p.shopName, shopSid: p.shopSid || '', worksCount: Number(p.worksCount || 0),
    discount: Number(p.discount || 0), status: 'pending', note: '', at: Date.now()
  });
  updateActivity(id, { joins });
  return { ok: true, joins };
}

// 报名审核
function reviewJoin(id, joinId, pass, note) {
  const a = getActivity(id);
  if (!a) return { ok: false, reason: '活动不存在' };
  const joins = (a.joins || []).map((j) => (j.id === joinId
    ? Object.assign({}, j, { status: pass ? 'approved' : 'rejected', note: note || '' })
    : j));
  updateActivity(id, { joins });
  return { ok: true, joins };
}

// 批量审核报名
function batchReviewJoins(id, joinIds, pass) {
  const a = getActivity(id);
  if (!a) return { ok: false, reason: '活动不存在' };
  const ids = joinIds || [];
  let n = 0;
  const joins = (a.joins || []).map((j) => {
    if (ids.indexOf(j.id) < 0 || j.status !== 'pending') return j;
    n++;
    return Object.assign({}, j, { status: pass ? 'approved' : 'rejected', note: pass ? '批量通过' : '批量驳回' });
  });
  updateActivity(id, { joins });
  return { ok: true, count: n };
}

// 效果回收
function collectResult(id, payload) {
  const a = getActivity(id);
  if (!a) return { ok: false, reason: '活动不存在' };
  const p = payload || {};
  updateActivity(id, {
    status: 'ended',
    result: {
      gmv: Number(p.gmv || 0),
      orders: Number(p.orders || 0),
      buyers: Number(p.buyers || 0),
      joinCount: (a.joins || []).filter((j) => j.status === 'approved').length,
      note: p.note || '',
      at: Date.now()
    }
  });
  return { ok: true, activity: getActivity(id) };
}

function activityStats() {
  const list = loadActivities();
  const now = Date.now();
  return {
    total: list.length,
    enroll: list.filter((a) => a.status === 'enroll').length,
    review: list.filter((a) => a.status === 'review').length,
    online: list.filter((a) => a.status === 'online').length,
    ended: list.filter((a) => a.status === 'ended').length,
    pendingJoins: list.reduce((s, a) => s + (a.joins || []).filter((j) => j.status === 'pending').length, 0),
    running: list.filter((a) => a.status === 'online').length
  };
}

// 活动展示字段预计算
function decorateActivity(a) {
  const st = a.status || 'draft';
  const joins = a.joins || [];
  const approved = joins.filter((j) => j.status === 'approved');
  const start = new Date(a.startAt).getTime();
  const end = new Date(a.endAt).getTime();
  const now = Date.now();
  const day = 86400000;

  // 日历定位：把起止日期拆成 年/月/日，供月视图打点
  const sd = new Date(a.startAt);
  const ed = new Date(a.endAt);
  const span = Math.max(1, Math.round((end - start) / day) + 1);

  let phase = '进行中';
  if (now < start) phase = Math.ceil((start - now) / day) + ' 天后开始';
  else if (now > end) phase = '已结束';

  return Object.assign({}, a, {
    _statusText: ACTIVITY_STATUS[st].text,
    _statusCls: ACTIVITY_STATUS[st].cls,
    _typeText: ACTIVITY_TYPES[a.type] || a.type,
    _startText: a.startAt,
    _endText: a.endAt,
    _rangeText: a.startAt + ' ~ ' + a.endAt,
    _spanText: span + ' 天',
    _phaseText: phase,
    _joinCount: joins.length,
    _approvedCount: approved.length,
    _pendingCount: joins.filter((j) => j.status === 'pending').length,
    _slotsText: approved.length + '/' + a.slots,
    _joinList: joins.map((j) => ({
      id: j.id, shopName: j.shopName, worksCount: j.worksCount, discount: j.discount,
      status: j.status, note: j.note || '',
      _statusText: j.status === 'approved' ? '已通过' : (j.status === 'rejected' ? '已驳回' : '待审核'),
      _statusCls: j.status === 'approved' ? 'ok' : (j.status === 'rejected' ? 'bad' : 'todo'),
      _discountText: j.discount > 0 ? j.discount + ' 折' : '无额外折扣',
      _pending: j.status === 'pending'
    })),
    _result: a.result ? Object.assign({}, a.result, {
      _gmvText: '¥' + Number(a.result.gmv || 0).toLocaleString('zh-CN'),
      _atText: fmtDate(a.result.at)
    }) : null,
    _sd: { y: sd.getFullYear(), m: sd.getMonth(), d: sd.getDate() },
    _ed: { y: ed.getFullYear(), m: ed.getMonth(), d: ed.getDate() },
    _canEnroll: st === 'draft' || st === 'enroll',
    _canReview: joins.some((j) => j.status === 'pending'),
    _canOnline: st === 'review' || st === 'enroll',
    _canEnd: st === 'online',
    _canDelete: st === 'draft' || st === 'ended'
  });
}

/* ============================================================
 * ⑦ 平台公告发布
 * ============================================================
 * 公告状态机：draft（草稿）→ scheduled（定时待发）→ published（已发布）→ withdrawn（已下架）
 * 定向：all（全部）/ shops（仅商家）/ buyers（仅顾客）
 */
const ANNOUNCE_STATUS = {
  draft: { text: '草稿', cls: 'draft' },
  scheduled: { text: '待发布', cls: 'scheduled' },
  published: { text: '已发布', cls: 'published' },
  withdrawn: { text: '已下架', cls: 'withdrawn' }
};

// 公告类型
const ANNOUNCE_TYPES = {
  notice: '平台公告',
  activity: '活动通知',
  rule: '规则变更',
  maintain: '系统维护',
  warn: '风险提示'
};

// 定向范围
const ANNOUNCE_SCOPES = {
  all: '全部用户',
  shops: '仅商家',
  buyers: '仅顾客'
};

const ANNOUNCE_TEMPLATES = [
  { key: 'maintain', name: '系统维护通知', title: '关于平台系统维护的通知',
    content: '为提升服务稳定性，平台将于 {date} 00:00 - 06:00 进行系统维护。维护期间下单、支付与发货功能将暂停，敬请提前安排。' },
  { key: 'rule', name: '规则变更通知', title: '《执瓷平台交易规则》修订公告',
    content: '为进一步保障买卖双方权益，平台对交易规则作出以下修订：{detail}。新规自 {date} 起生效，请各位商家及时知悉。' },
  { key: 'activity', name: '活动招募通知', title: '「{name}」活动商家招募',
    content: '平台将于 {date} 举办「{name}」活动，现开放商家报名。参与商家可获得首页会场曝光资源位，报名截止至活动开始前 3 日。' },
  { key: 'warn', name: '风险提示通知', title: '关于防范交易风险的重要提示',
    content: '近期发现部分账号存在异常交易行为。请商家妥善核验收货信息，勿脱离平台私下交易，避免资金损失。' }
];

function loadAnnounces() { return load(ANNOUNCE_KEY) || []; }
function saveAnnounces(l) { return save(ANNOUNCE_KEY, l); }
function listAnnounces() { return loadAnnounces().slice(); }
function getAnnounce(id) { return loadAnnounces().find((a) => a.id === id) || null; }

function createAnnounce(payload) {
  const list = loadAnnounces();
  const p = payload || {};
  if (!p.title) return { ok: false, reason: '请填写公告标题' };
  if (!p.content) return { ok: false, reason: '请填写公告正文' };
  const scheduledAt = Number(p.scheduledAt || 0);
  const status = scheduledAt > Date.now() ? 'scheduled' : 'published';
  const item = {
    id: p.id || rid('AN').toLowerCase(),
    title: p.title,
    content: p.content,
    type: p.type || 'notice',
    scope: p.scope || 'all',
    top: !!p.top,                    // 是否置顶
    scheduledAt,
    status,
    publishedAt: status === 'published' ? Date.now() : 0,
    views: 0,
    createdAt: Date.now()
  };
  list.unshift(item);
  saveAnnounces(list);
  return { ok: true, announce: item };
}

function updateAnnounce(id, patch) {
  const list = loadAnnounces();
  list.forEach((a, i) => { if (a.id === id) list[i] = Object.assign({}, a, patch); });
  saveAnnounces(list);
  return { ok: true, announce: getAnnounce(id) };
}

// 发布（草稿 / 待发布 → 已发布）
function publishAnnounce(id) {
  const a = getAnnounce(id);
  if (!a) return { ok: false, reason: '公告不存在' };
  if (a.status === 'published') return { ok: false, reason: '公告已发布' };
  return { ok: true, announce: updateAnnounce(id, { status: 'published', publishedAt: Date.now(), scheduledAt: 0 }).announce };
}

// 下架（已发布 → 已下架）
function withdrawAnnounce(id) {
  const a = getAnnounce(id);
  if (!a) return { ok: false, reason: '公告不存在' };
  if (a.status !== 'published' && a.status !== 'scheduled') {
    return { ok: false, reason: '当前状态不可下架' };
  }
  return { ok: true, announce: updateAnnounce(id, { status: 'withdrawn', withdrawnAt: Date.now() }).announce };
}

// 重新编辑（下架 → 草稿）
function restoreAnnounce(id) {
  return { ok: true, announce: updateAnnounce(id, { status: 'draft', scheduledAt: 0 }).announce };
}

function removeAnnounce(id) {
  saveAnnounces(loadAnnounces().filter((a) => a.id !== id));
  return { ok: true };
}

// 把到期的定时公告置为已发布（进入页面时调用）
function flushScheduledAnnounces() {
  const list = loadAnnounces();
  const now = Date.now();
  let n = 0;
  const next = list.map((a) => {
    if (a.status === 'scheduled' && a.scheduledAt && a.scheduledAt <= now) {
      n++;
      return Object.assign({}, a, { status: 'published', publishedAt: now, scheduledAt: 0 });
    }
    return a;
  });
  if (n) saveAnnounces(next);
  return n;
}

function announceStats() {
  const list = loadAnnounces();
  return {
    total: list.length,
    draft: list.filter((a) => a.status === 'draft').length,
    scheduled: list.filter((a) => a.status === 'scheduled').length,
    published: list.filter((a) => a.status === 'published').length,
    withdrawn: list.filter((a) => a.status === 'withdrawn').length,
    views: list.reduce((s, a) => s + Number(a.views || 0), 0)
  };
}

// 公告展示字段预计算
function decorateAnnounce(a) {
  const st = a.status || 'draft';
  const created = new Date(a.createdAt || Date.now());
  const pad = (n) => (n < 10 ? '0' + n : '' + n);
  const fmt = (ts) => {
    const d = new Date(ts);
    return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
  };
  return Object.assign({}, a, {
    _statusText: ANNOUNCE_STATUS[st].text,
    _statusCls: ANNOUNCE_STATUS[st].cls,
    _typeText: ANNOUNCE_TYPES[a.type] || a.type,
    _scopeText: ANNOUNCE_SCOPES[a.scope] || a.scope,
    _createdText: fmt(created.getTime()),
    _scheduledText: a.scheduledAt ? fmt(a.scheduledAt) : '',
    _publishedText: a.publishedAt ? fmt(a.publishedAt) : '',
    _contentBrief: (a.content || '').slice(0, 40) + ((a.content || '').length > 40 ? '…' : ''),
    _viewsText: Number(a.views || 0).toLocaleString('zh-CN'),
    _canPublish: st === 'draft' || st === 'scheduled',
    _canWithdraw: st === 'published',
    _canRestore: st === 'withdrawn' || st === 'published',
    _canDelete: st === 'draft' || st === 'withdrawn',
    _canEdit: st === 'draft' || st === 'scheduled' || st === 'withdrawn'
  });
}

/* ============================================================
 * ⑤ 平台设置（与个人设置严格区分）
 * ============================================================
 * 个人设置（pages/settings）：通知偏好 / 隐私 / 账号安全 / 缓存 —— 面向"我自己"
 * 平台设置（pages/admin-settings）：交易与结算规则 / 审核策略 / 风控阈值 / 平台公告 / 运营开关 —— 面向"全平台"
 */
function defaultSettings() {
  return {
    // 交易规则
    shipLimit: 48,            // 发货时限（小时）
    autoConfirm: 7,           // 发货后自动确认收货（天）
    returnWindow: 7,          // 七天无理由退换窗口（天）
    supportRefundOnly: true,  // 支持仅退款
    supportExchange: true,    // 支持换货
    fullRefundOnly: false,    // 仅支持整单退款（关闭则允许部分退款）

    // 结算与佣金
    settleCycle: 'T+1',       // 结算周期 T+1 / T+3 / T+7 / 周结
    commissionRate: 0,        // 平台佣金（%），0 = 无抽成
    minWithdraw: 100,         // 起提金额（元）
    autoSettle: true,         // 自动结算（关闭则需人工审核打款）

    // 审核策略
    auditWorks: true,         // 作品需平台审核
    auditShop: true,          // 入驻需资质审核
    auditAutoVip: true,       // 认证匠人作品可先发后审
    reauditDays: 365,         // 资质年审周期（天）
    rejectFreeze: true,       // 资质驳回后自动冻结店铺

    // 风控阈值
    bigAmount: 3000,          // 大额订单阈值（元）
    repeatTimes: 3,           // 短时多单判定次数
    autoFreeze: false,        // 命中高风险自动冻结订单
    disputeEscalateHours: 24, // 售后未受理自动升级（小时）

    // 平台公告
    notice: '执瓷平台「秋日茶器季」活动进行中，参与作品可获首页曝光资源位。',
    noticeEnabled: true,
    noticeScope: 'all',       // 公告默认定向 all 全部 / shops 仅商家 / buyers 仅顾客

    // 运营开关
    allowRegister: true,      // 开放注册
    allowWechatLogin: true,   // 开放微信登录
    maintenance: false,       // 维护模式
    showAds: true,            // 展示广告位
    showRecommend: true       // 展示推荐位
  };
}

// 设置项元数据：分组 / 类型 / 单位 / 界值 —— 驱动页面渲染与校验
const SETTINGS_GROUPS = [
  {
    key: 'trade', name: '交易规则', icon: '📋',
    desc: '履约时限与售后能力',
    items: [
      { key: 'shipLimit', name: '发货时限', type: 'number', unit: '小时', min: 1, max: 720, step: 12, hint: '商家须在此时限内发货，超时自动纳入订单风控' },
      { key: 'autoConfirm', name: '自动确认收货', type: 'number', unit: '天', min: 1, max: 90, step: 1, hint: '发货后满该天数自动确认收货并进入结算' },
      { key: 'returnWindow', name: '无理由退换窗口', type: 'number', unit: '天', min: 1, max: 90, step: 1, hint: '买家签收后可发起无理由退换的天数' },
      { key: 'supportRefundOnly', name: '支持仅退款', type: 'bool', hint: '买家可不退货直接申请退款' },
      { key: 'supportExchange', name: '支持换货', type: 'bool', hint: '买家可申请同款换货而非退款' },
      { key: 'fullRefundOnly', name: '仅支持整单退款', type: 'bool', hint: '开启后买家不可发起部分金额退款（不利于小额纠纷调解）' }
    ]
  },
  {
    key: 'settle', name: '结算佣金', icon: '💰',
    desc: '结算周期与平台抽成',
    items: [
      { key: 'settleCycle', name: '结算周期', type: 'enum', hint: '订单完成后资金解冻释放周期',
        options: [
          { key: 'T+1', name: 'T+1（次日结算）' },
          { key: 'T+3', name: 'T+3（三日结算）' },
          { key: 'T+7', name: 'T+7（七日结算）' },
          { key: 'WEEK', name: '周结（每周一）' },
          { key: 'MONTH', name: '月结（次月 5 日）' }
        ] },
      { key: 'commissionRate', name: '佣金比例', type: 'number', unit: '%', min: 0, max: 30, step: 0.5, hint: '0 表示平台不抽成，成交全额结算给商家' },
      { key: 'minWithdraw', name: '最低提现金额', type: 'number', unit: '元', min: 0, max: 100000, step: 50, hint: '商家发起提现的最低门槛' },
      { key: 'autoSettle', name: '自动结算', type: 'bool', hint: '关闭后每笔结算需平台人工审核打款' }
    ]
  },
  {
    key: 'audit', name: '审核策略', icon: '🛡',
    desc: '入驻、作品与年审规则',
    items: [
      { key: 'auditShop', name: '入驻需资质审核', type: 'bool', hint: '关闭后商家可免审开店（不建议）' },
      { key: 'auditWorks', name: '作品需平台审核', type: 'bool', hint: '新发布作品须审核通过后才可在市集展示' },
      { key: 'auditAutoVip', name: '认证匠人先发后审', type: 'bool', hint: '已认证店铺的作品可先发布，后置抽检' },
      { key: 'reauditDays', name: '年审周期', type: 'number', unit: '天', min: 30, max: 1095, step: 30, hint: '到期后店铺自动进入年审中状态' },
      { key: 'rejectFreeze', name: '驳回后冻结店铺', type: 'bool', hint: '资质被驳回时自动暂停店铺经营，直至重新提交' }
    ]
  },
  {
    key: 'risk', name: '风控阈值', icon: '⚠️',
    desc: '订单风控触发条件',
    items: [
      { key: 'bigAmount', name: '大额订单阈值', type: 'number', unit: '元', min: 100, max: 1000000, step: 100, hint: '订单金额达到该值即标记需关注' },
      { key: 'repeatTimes', name: '短时多单判定', type: 'number', unit: '次', min: 2, max: 50, step: 1, hint: '同收货地址 24 小时内下单达到该次数触发' },
      { key: 'autoFreeze', name: '自动冻结高风险订单', type: 'bool', hint: '命中高风险自动暂扣订单，需人工复核放行' },
      { key: 'disputeEscalateHours', name: '售后自动升级时限', type: 'number', unit: '小时', min: 4, max: 168, step: 4, hint: '售后争议超过该时长未受理将自动升级为优先处理' }
    ]
  },
  {
    key: 'notice', name: '平台公告', icon: '📢',
    desc: '全站公告内容与定向',
    items: [
      { key: 'noticeEnabled', name: '启用平台公告', type: 'bool', hint: '关闭后首页与商家后台不再展示公告' },
      { key: 'notice', name: '公告内容', type: 'text', hint: '展示于首页与商家后台的滚动公告' },
      { key: 'noticeScope', name: '默认定向', type: 'enum', hint: '新建公告时的默认投放范围',
        options: [
          { key: 'all', name: '全部用户' },
          { key: 'shops', name: '仅商家' },
          { key: 'buyers', name: '仅顾客' }
        ] }
    ]
  }
];

// 按分组取设置项定义
function settingsGroup(key) {
  return SETTINGS_GROUPS.find((g) => g.key === key) || null;
}

function loadSettings() {
  const saved = load(SETTINGS_KEY);
  if (saved && typeof saved === 'object') return Object.assign({}, defaultSettings(), saved);
  // 首次访问：写入默认值，保证平台设置独立落库（便于与个人设置区分管理）
  const d = defaultSettings();
  save(SETTINGS_KEY, d);
  return Object.assign({}, d);
}
function saveSettings(s) { return save(SETTINGS_KEY, s); }
function setSetting(key, value) {
  const s = loadSettings();
  s[key] = value;
  saveSettings(s);
  return s;
}
function resetSettings() { return saveSettings(defaultSettings()); }

// 供其它模块读取的快捷取值
function shipLimit() { return Number(loadSettings().shipLimit) || DEFAULT_SHIP_LIMIT; }
function bigAmount() { return Number(loadSettings().bigAmount) || 3000; }

/* ============================================================
 * 种子数据
 * ============================================================ */
function ensureSeed() {
  const { shops } = require('../data/shops');

  // 店铺资质：内置 16 家，默认多数已认证；刻意留出待审 / 年审 / 驳回 / 暂停样例
  const q = loadQualify();
  if (!q || !Object.keys(q).length) {
    const seed = {};
    shops.forEach((s, i) => {
      let status = 'approved';
      let note = '资质齐全，审核通过';
      if (i === 1 || i === 5) { status = 'pending'; note = '新提交入驻申请，待核验营业执照'; }
      else if (i === 3) { status = 'auditing'; note = '年度资质复核中，需补交工艺师证书'; }
      else if (i === 7) { status = 'rejected'; note = '营业执照经营范围与陶瓷不符'; }
      else if (i === 11) { status = 'suspended'; note = '资质到期未年审，暂停经营' }

      const docs = status === 'pending' ? ['license', 'idcard']
        : (status === 'rejected' ? ['idcard'] : ['license', 'idcard', 'cert']);
      const validUntil = status === 'approved' ? '2027-12-31' : '';
      seed[s.sid] = {
        status,
        note,
        level: s.level,
        licenseNo: '9136020' + String(30000000 + i * 137).slice(0, 8) + 'X',
        docs,
        region: s.region,
        appliedAt: Date.now() - (i + 1) * 86400000 * 3,
        auditedAt: status === 'approved' ? Date.now() - (i + 1) * 86400000 : 0,
        validUntil,
        // 逐项证照核验结论：已认证店铺默认全部通过
        docReviews: status === 'approved'
          ? { license: { pass: true, note: '材料核验通过', at: Date.now() - 86400000 },
              idcard: { pass: true, note: '材料核验通过', at: Date.now() - 86400000 },
              cert: { pass: true, note: '证书在有效期内', at: Date.now() - 86400000 } }
          : {},
        history: [{ at: Date.now() - (i + 1) * 86400000 * 3, text: '商家提交入驻资质申请' }]
          .concat(status === 'approved'
            ? [{ at: Date.now() - (i + 1) * 86400000, text: '资质审核通过，店铺获得认证标识' }]
            : (status === 'rejected'
              ? [{ at: Date.now() - (i + 1) * 86400000, text: '资质申请驳回：营业执照经营范围不符' }]
              : (status === 'suspended'
                ? [{ at: Date.now() - (i + 1) * 86400000, text: '店铺经营暂停：资质到期未年审' }]
                : [])))
      };
    });
    // 留出 1 家证照即将到期的样例，便于演示到期预警
    const expiringSid = shops[2] && shops[2].sid;
    if (expiringSid) {
      const soon = new Date(Date.now() + 45 * 86400000);
      const pad = (n) => (n < 10 ? '0' + n : '' + n);
      seed[expiringSid].validUntil = soon.getFullYear() + '-' + pad(soon.getMonth() + 1) + '-' + pad(soon.getDate());
    }
    saveQualify(seed);
  }

  // 商家信用分：初始 100 分
  const cr = loadCredit();
  if (!cr || !Object.keys(cr).length) {
    const c = {};
    shops.forEach((s) => { c[s.sid] = 100; });
    saveCredit(c);
  }

  // 仲裁单：预置 3 单（待仲裁 / 仲裁中 / 已裁决）
  const d = loadDisputes();
  if (!d.length) {
    const now = Date.now();
    saveDisputes([
      {
        no: 'DP20260911001', orderNo: 'ZC20260908143012',
        status: 'pending', verdict: '', refundAmount: 480,
        reason: '运输破损', reasonKey: 'broken',
        productTitle: '柴烧天青釉主人杯',
        shopName: '景泰天青窑', shopSid: 's1',
        buyerName: '青瓷客', buyerPhone: '138****0001',
        sellerName: require('../data/shops').shops[0].artisan,
        buyerClaim: '收到时杯身有贯穿裂纹，开箱视频已上传，要求全额退款并承担退回运费',
        sellerReply: '发货前已检查完好，且有防震包装，怀疑为运输途中磕碰，建议走快递理赔',
        evidences: ['开箱视频', '裂纹特写', '快递面单'],
        evidenceDetails: [
          { name: '开箱视频.mp4', from: '买家', kind: '视频', note: '未拆封状态下连续录制 48 秒', at: now - 26 * 3600000 },
          { name: '裂纹特写.jpg', from: '买家', kind: '图片', note: '杯身中部贯穿裂纹，透光可见', at: now - 26 * 3600000 },
          { name: '快递面单.jpg', from: '买家', kind: '图片', note: '外箱有水渍，边角凹陷', at: now - 26 * 3600000 },
          { name: '出库质检单.jpg', from: '商家', kind: '图片', note: '发货前质检合格记录，签收完好', at: now - 24 * 3600000 }
        ],
        arbNotes: [
          { at: now - 20 * 3600000, text: '已电话联系买家，确认外箱确有挤压痕迹，要求补充快递方理赔单', tag: '待补举证' },
          { at: now - 6 * 3600000, text: '商家已提供出库质检记录，双方争议聚焦于破损发生环节', tag: '已联系双方' }
        ],
        escalated: false,
        createdAt: now - 26 * 3600000,
        timeline: [
          { at: now - 72 * 3600000, text: '买家发起售后申请（退货退款）' },
          { at: now - 60 * 3600000, text: '商家驳回，理由：疑为运输导致' },
          { at: now - 26 * 3600000, text: '买家申请平台介入' },
          { at: now - 20 * 3600000, text: '仲裁员备注「待补举证」：已电话联系买家，确认外箱确有挤压痕迹，要求补充快递方理赔单' }
        ]
      },
      {
        no: 'DP20260910002', orderNo: 'ZC20260907102233',
        status: 'reviewing', verdict: '', refundAmount: 1680,
        reason: '与描述不符', reasonKey: 'mismatch',
        productTitle: '手绘青花缠枝莲盖碗',
        shopName: '云间青花工作室', shopSid: 's2',
        buyerName: '窑火不熄', buyerPhone: '135****5555',
        sellerName: '陈云间',
        buyerClaim: '详情页标注手绘，实收货品放大看为贴花纸工艺，要求退一赔一',
        sellerReply: '本店全部为手绘，可提供绘制过程视频',
        evidences: ['细节放大图', '详情页截图'],
        evidenceDetails: [
          { name: '细节放大图.png', from: '买家', kind: '图片', note: '300% 放大可见明显网点状色块', at: now - 50 * 3600000 },
          { name: '详情页截图.jpg', from: '买家', kind: '图片', note: '页面标注「全手工绘制」', at: now - 50 * 3600000 },
          { name: '绘制过程.mp4', from: '商家', kind: '视频', note: '同批次器物的绘制过程，未拍到该件', at: now - 40 * 3600000 }
        ],
        arbNotes: [
          { at: now - 30 * 3600000, text: '商家提供的绘制视频未包含争议器物本体，证明力不足，已要求补充', tag: '需现场鉴定' }
        ],
        escalated: false,
        createdAt: now - 50 * 3600000,
        timeline: [
          { at: now - 96 * 3600000, text: '买家发起售后申请（退货退款）' },
          { at: now - 80 * 3600000, text: '商家提交绘制过程视频作为反证' },
          { at: now - 50 * 3600000, text: '平台受理，进入仲裁中' }
        ]
      },
      {
        no: 'DP20260908003', orderNo: 'ZC20260905190844',
        status: 'resolved', verdict: 'partial', refundAmount: 180,
        reason: '存在瑕疵', reasonKey: 'flaw',
        productTitle: '龙泉青瓷梅子青茶壶',
        shopName: '龙泉青瓷社', shopSid: 's4',
        buyerName: '茶器收藏者', buyerPhone: '136****7777',
        sellerName: '叶青',
        buyerClaim: '壶嘴处有一处缩釉，影响美观，要求全额退款',
        sellerReply: '该处为柴烧自然特征，非瑕疵，愿补偿 100 元',
        evidences: ['缩釉特写'],
        evidenceDetails: [
          { name: '缩釉特写.jpg', from: '买家', kind: '图片', note: '壶嘴下方约 3mm 缩釉点', at: now - 120 * 3600000 }
        ],
        arbNotes: [
          { at: now - 110 * 3600000, text: '该缩釉点位于显眼位置，超出「柴烧天然特征」通常容忍范围，建议居中调解', tag: '建议和解' }
        ],
        verdictNote: '经核验属轻微工艺特征，居间调解按 30% 比例退款',
        verdictTemplate: 'vt2',
        escalated: false,
        createdAt: now - 120 * 3600000,
        resolvedAt: now - 100 * 3600000,
        timeline: [
          { at: now - 144 * 3600000, text: '买家申请平台介入' },
          { at: now - 120 * 3600000, text: '平台受理，进入仲裁中' },
          { at: now - 100 * 3600000, text: '平台裁决：部分退款（退款 ¥180）' }
        ]
      }
    ]);
  }

  // 类目配置
  loadCategory();
  // 平台设置
  loadSettings();

  // 运营活动：预置 4 场（报名中 / 审核中 / 上线中 / 已结束）
  const acts = loadActivities();
  if (!acts.length) {
    const now = Date.now();
    const D = 86400000;
    const dstr = (ts) => {
      const d = new Date(ts);
      const pad = (n) => (n < 10 ? '0' + n : '' + n);
      return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
    };
    saveActivities([
      {
        id: 'ac_autumn', title: '秋日茶器季', type: 'theme',
        desc: '秋分时节主推茶器组合，主会场按场景陈列，参与商家可获得首页资源位曝光。',
        startAt: dstr(now + 3 * D), endAt: dstr(now + 17 * D),
        status: 'enroll', slots: 40, minDiscount: 8.5, createdAt: now - 5 * D,
        joins: [
          { id: 'jn1', shopName: '景泰天青窑', shopSid: 's1', worksCount: 12, discount: 8.5, status: 'approved', note: '资质齐全，通过', at: now - 3 * D },
          { id: 'jn2', shopName: '素云粉彩工作室', shopSid: 's2', worksCount: 8, discount: 9, status: 'pending', note: '', at: now - 2 * D },
          { id: 'jn3', shopName: '远山青花堂', shopSid: 's3', worksCount: 15, discount: 8, status: 'pending', note: '', at: now - D }
        ],
        result: null
      },
      {
        id: 'ac_newuser', title: '新客首单礼', type: 'newuser',
        desc: '面向新注册用户的首单补贴活动，商家参与后新客订单可获平台流量加权。',
        startAt: dstr(now + 7 * D), endAt: dstr(now + 30 * D),
        status: 'review', slots: 30, minDiscount: 9, createdAt: now - 4 * D,
        joins: [
          { id: 'jn4', shopName: '龙泉青瓷社', shopSid: 's4', worksCount: 10, discount: 9, status: 'approved', note: '通过', at: now - 2 * D },
          { id: 'jn5', shopName: '仲陶紫砂', shopSid: 's5', worksCount: 6, discount: 9.5, status: 'pending', note: '', at: now - D }
        ],
        result: null
      },
      {
        id: 'ac_midautumn', title: '中秋团圆宴器专场', type: 'festival',
        desc: '中秋主题餐具与酒器专场，主打礼盒组合与无铅釉料卖点。',
        startAt: dstr(now - 8 * D), endAt: dstr(now + 2 * D),
        status: 'online', slots: 25, minDiscount: 8.8, createdAt: now - 20 * D,
        joins: [
          { id: 'jn6', shopName: '景泰天青窑', shopSid: 's1', worksCount: 9, discount: 8.8, status: 'approved', note: '通过', at: now - 15 * D },
          { id: 'jn7', shopName: '远山青花堂', shopSid: 's3', worksCount: 11, discount: 8.5, status: 'approved', note: '通过', at: now - 14 * D }
        ],
        result: null
      },
      {
        id: 'ac_summer', title: '夏日清供特辑', type: 'sale',
        desc: '夏季花器与文房清供主题促销，已于上月结束。',
        startAt: dstr(now - 50 * D), endAt: dstr(now - 35 * D),
        status: 'ended', slots: 20, minDiscount: 9, createdAt: now - 60 * D,
        joins: [
          { id: 'jn8', shopName: '素云粉彩工作室', shopSid: 's2', worksCount: 7, discount: 9, status: 'approved', note: '通过', at: now - 55 * D }
        ],
        result: { gmv: 428600, orders: 386, buyers: 274, joinCount: 1, note: '清供类目转化良好，花器客单价高于预期 18%', at: now - 34 * D }
      }
    ]);
  }

  // 平台公告：预置 4 条（草稿 / 待发布 / 已发布 / 已下架）
  const anns = loadAnnounces();
  if (!anns.length) {
    const now = Date.now();
    saveAnnounces([
      {
        id: 'an_notice1', title: '执瓷平台「秋日茶器季」活动公告',
        content: '执瓷平台「秋日茶器季」将于本周开启，参与作品可获首页会场曝光资源位。活动期间下单满 500 元赠执瓷定制茶巾一条，数量有限，赠完即止。',
        type: 'activity', scope: 'all', top: true,
        scheduledAt: 0, status: 'published', publishedAt: now - 2 * 86400000,
        views: 12480, createdAt: now - 2 * 86400000
      },
      {
        id: 'an_rule1', title: '《执瓷平台交易规则》修订公告',
        content: '为进一步保障买卖双方权益，平台对交易规则作出如下修订：一、无理由退换窗口由 7 天延长至 7 个自然日；二、商家超时未发货将纳入店铺信用记录；三、售后争议超过 24 小时未受理将自动升级为优先处理。新规自本月 20 日起生效。',
        type: 'rule', scope: 'shops', top: false,
        scheduledAt: 0, status: 'published', publishedAt: now - 5 * 86400000,
        views: 8260, createdAt: now - 5 * 86400000
      },
      {
        id: 'an_maintain1', title: '关于平台系统维护的通知',
        content: '为提升服务稳定性，平台将于本月 18 日 00:00 - 06:00 进行系统维护。维护期间下单、支付与发货功能将暂停，浏览与收藏不受影响，敬请各位提前安排。',
        type: 'maintain', scope: 'all', top: false,
        scheduledAt: now + 3 * 86400000, status: 'scheduled', publishedAt: 0,
        views: 0, createdAt: now - 86400000
      },
      {
        id: 'an_draft1', title: '关于规范手作工艺描述的提示',
        content: '近期收到多起关于「手绘 / 贴花」工艺描述不符的争议。请各位商家在作品详情中如实描述成型与装饰工艺，涉及手工绘制的请保留过程影像资料以备核查。本提示拟于下月发布。',
        type: 'warn', scope: 'shops', top: false,
        scheduledAt: 0, status: 'draft', publishedAt: 0,
        views: 0, createdAt: now - 3600000
      }
    ]);
  }
}

module.exports = {
  // 订单监控
  RISK, RISK_TAGS,
  decorateOrder, assessOrder, monitorStats, markOrder, clearOrderMark, getOrdersMeta,
  // 售后仲裁
  DISPUTE_STATUS, VERDICT, DISPUTE_REASONS, VERDICT_TEMPLATES, NOTE_TAGS, DISPUTE_ESCALATE_HOURS,
  listDisputes, getDispute, createDispute, updateDispute, pushTimeline,
  resolveDispute, closeDispute, disputeStats, decorateDispute, disputeReasonStats,
  addArbNote, escalateOverdue, batchStartReview, batchClose, applyVerdictEffects,
  getCredit,
  // 店铺资质
  QUALIFY_STATUS, QUALIFY_DOCS, QUALIFY_DOC_META, REJECT_TEMPLATES, QUALIFY_WARN_DAYS,
  getQualify, setQualify, auditShop, decorateShop, qualifyStats,
  reviewDoc, batchApprove, qualifyExpiring,
  // 类目与标签
  loadCategory, saveCategory, catStats,
  addScene, updateScene, removeScene, moveScene, sceneRefs,
  addVessel, removeVessel,
  addCraft, updateCraft, removeCraft, moveCraft, addCraftSub, removeCraftSub,
  addTag, updateTag, removeTag, tagUsage, batchTags, batchRemoveTags,
  bindTag, unbindTag,
  // 平台设置
  defaultSettings, loadSettings, saveSettings, setSetting, resetSettings,
  SETTINGS_GROUPS, settingsGroup,
  shipLimit, bigAmount,
  // 运营日历与活动
  ACTIVITY_STATUS, ACTIVITY_TYPES,
  listActivities, getActivity, createActivity, updateActivity, removeActivity,
  setActivityStatus, joinActivity, reviewJoin, batchReviewJoins, collectResult,
  activityStats, decorateActivity,
  // 平台公告发布
  ANNOUNCE_STATUS, ANNOUNCE_TYPES, ANNOUNCE_SCOPES, ANNOUNCE_TEMPLATES,
  listAnnounces, getAnnounce, createAnnounce, updateAnnounce, removeAnnounce,
  publishAnnounce, withdrawAnnounce, restoreAnnounce, flushScheduledAnnounces,
  announceStats, decorateAnnounce,
  // 种子
  ensureSeed
};
