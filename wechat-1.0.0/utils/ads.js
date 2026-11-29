const storage = require('../core/storage');
// utils/ads.js — 广告位 / 推荐位管理 + 关键词竞价（本地持久化，原型演示）
//
// 三块能力：
//   ① 广告位：首页 Hero 轮播、开屏横幅、市集信息流、搜索页热词条等"位置"的投放管理
//      —— 每个位置有"席位数 slots"，可查看席位占用情况
//   ② 推荐位：首页本期推荐 / 分类页推荐 / 店铺页推荐，按权重排序取前 N 件作品
//   ③ 关键词竞价：广告主对关键词出价，出价 × 质量分 决定预估排名；前台搜索时竞价词落地页置顶
//
// 存储：zhichi_ads（广告位+推荐位+竞价词，统一表结构，用 kind 区分）

const KEY = 'zhichi_ads';

/* ============================================================
 * 位置字典（新建广告位/推荐位时可选）
 * ============================================================ */
const POSITIONS = [
  { id: 'home_hero',   name: '首页 · Hero 轮播',   slots: 3, price: 'CPM 起投 ¥60 / 千次', desc: '首页首屏左右分屏大卡，转化最高' },
  { id: 'home_splash', name: '首页 · 开屏横幅',     slots: 2, price: 'CPM 起投 ¥45 / 千次', desc: '进入首页顶部一次性曝光' },
  { id: 'market_feed', name: '市集 · 信息流插入',   slots: 4, price: 'CPM 起投 ¥38 / 千次', desc: '市集列表每 8 件插入一张原生卡' },
  { id: 'market_hot',  name: '市集 · 搜索热词条',   slots: 5, price: 'CPC 起投 ¥0.8 / 次',  desc: '搜索框下方热词胶囊，点击直达' },
  { id: 'shop_banner', name: '店铺页 · 顶部横幅',   slots: 1, price: 'CPM 起投 ¥30 / 千次', desc: '店铺介绍区上方的品牌横幅' },
  { id: 'home_rec',    name: '推荐位 · 首页本期推荐', slots: 1, price: '按坑位结算',           desc: '首页"本期推荐"区块的作品排序' },
  { id: 'category_rec', name: '推荐位 · 分类页推荐', slots: 1, price: '按坑位结算',           desc: '市集"推荐"排序下的置顶权重' },
  { id: 'shop_rec',    name: '推荐位 · 店铺页推荐', slots: 3, price: '按坑位结算',           desc: '店铺页"店主推荐"作品位' }
];
const AD_POSITIONS = ['home_hero', 'home_splash', 'market_feed', 'market_hot', 'shop_banner'];

/* ============================================================
 * 通用存储
 * ============================================================ */
function load() { return storage.get(KEY) || []; }
function save(a) { storage.set(KEY, a); return a; }
function rid(prefix) {
  return (prefix || 'AD') + Date.now() + Math.floor(Math.random() * 1000).toString().padStart(3, '0');
}

function positionOf(id) {
  return POSITIONS.find((p) => p.id === id) || { id, name: id, slots: 1 };
}

/* ============================================================
 * 投放时段 / 人群
 * ============================================================ */
const PERIODS = { all: '全天投放', weekday: '工作日投放', weekend: '周末投放', custom: '自定义时段' };
const AUDIENCES = { all: '全部人群', new: '新客首次访问', member: '已注册会员', artisan: '匠人商家', highvalue: '高消费人群' };

function inPeriod(item) {
  const p = item.period || 'all';
  if (p === 'all') return true;
  const d = new Date().getDay(); // 0=周日
  const weekend = d === 0 || d === 6;
  if (p === 'weekday') return !weekend;
  if (p === 'weekend') return weekend;
  return true; // custom 原型不细分
}

function inSchedule(item) {
  const now = Date.now();
  if (item.startAt && now < +new Date(item.startAt)) return false;
  if (item.endAt && now > +new Date(item.endAt) + 86400000 - 1) return false;
  return true;
}

// 状态：投放中 / 已暂停 / 待开始 / 已结束 / 预算耗尽
function statusOf(item) {
  if (item.enabled === false) return 'paused';
  if (!inSchedule(item)) {
    const now = Date.now();
    if (item.startAt && now < +new Date(item.startAt)) return 'pending';
    return 'ended';
  }
  if (item.budget > 0 && item.spent >= item.budget) return 'exhausted';
  return 'running';
}

const STATUS_TEXT = {
  running: '投放中', paused: '已暂停', pending: '待开始', ended: '已结束', exhausted: '预算耗尽'
};

/* ============================================================
 * 列表 / 详情
 * ============================================================ */
function list(kind) {
  const all = load();
  return kind ? all.filter((x) => x.kind === kind) : all;
}
function get(id) {
  return load().find((x) => x.id === id) || null;
}

// 装饰：补齐展示用派生字段（WXML 不支持函数调用，必须预计算）
function decorate(item) {
  const pos = positionOf(item.position);
  const st = statusOf(item);
  const ctr = item.impressions ? Math.round((item.clicks / item.impressions) * 1000) / 10 : 0;
  const budgetRate = item.budget > 0 ? Math.min(100, Math.round((item.spent / item.budget) * 100)) : 0;
  const budgetLeft = item.budget > 0 ? Math.max(0, item.budget - item.spent) : 0;
  const dayRate = (item.dailyBudget > 0 && item.spentToday !== undefined)
    ? Math.min(100, Math.round((item.spentToday / item.dailyBudget) * 100)) : 0;
  return Object.assign({}, item, {
    _posName: pos.name,
    _status: st,
    _statusText: STATUS_TEXT[st] || '未知',
    _periodText: PERIODS[item.period || 'all'] || '全天投放',
    _audienceText: AUDIENCES[item.audience || 'all'] || '全部人群',
    _ctr: ctr,
    _ctrText: ctr + '%',
    _budgetRate: budgetRate,
    _budgetLeft: budgetLeft,
    _budgetLeftText: item.budget > 0 ? '¥' + budgetLeft.toLocaleString('zh-CN') : '不限',
    _budgetText: item.budget > 0 ? '¥' + Number(item.budget).toLocaleString('zh-CN') : '不限',
    _spentText: '¥' + Number(item.spent || 0).toLocaleString('zh-CN'),
    _dailyRate: dayRate,
    _dailyText: item.dailyBudget > 0 ? '¥' + Number(item.dailyBudget).toLocaleString('zh-CN') : '不限',
    _impText: Number(item.impressions || 0).toLocaleString('zh-CN'),
    _clkText: Number(item.clicks || 0).toLocaleString('zh-CN'),
    _cpc: item.clicks ? Math.round((item.spent / item.clicks) * 100) / 100 : 0,
    _slots: pos.slots,
    _slotsText: pos.slots + ' 席'
  });
}

function listDecorated(kind) {
  return list(kind).map((x) => decorate(x));
}

/* ============================================================
 * 增删改
 * ============================================================ */
function create(payload) {
  const pos = positionOf(payload.position);
  const item = Object.assign({
    id: rid(payload.kind === 'rec' ? 'RC' : 'AD'),
    kind: (payload.kind === 'rec' ? 'rec' : 'ad'),   // ad=广告位 rec=推荐位
    position: pos.id,
    title: '',
    sub: '',
    cta: '查看详情',
    img: '',
    bg: '#B06550',
    link: '',                 // 跳转：内页路径或详情 id
    linkType: 'work',         // work / shop / page / none
    linkId: '',
    advertiser: '执瓷平台',    // 广告主
    period: 'all',
    audience: 'all',
    startAt: '',
    endAt: '',
    budget: 0,                // 总预算，0=不限
    dailyBudget: 0,           // 日预算，0=不限
    spent: 0,
    spentToday: 0,
    impressions: 0,
    clicks: 0,
    weight: 50,               // 推荐位权重 1-100
    enabled: true,
    createdAt: new Date().toISOString()
  }, payload || {});
  list_ = load();
  list_.unshift(item);
  save(list_);
  return item;
}

// 仅落库业务字段，避免把 _xxx 派生字段写进存储
const EDITABLE = ['kind', 'position', 'title', 'sub', 'cta', 'img', 'bg', 'link', 'linkType',
  'linkId', 'advertiser', 'period', 'audience', 'startAt', 'endAt', 'budget', 'dailyBudget', 'weight', 'enabled'];

// 统计类字段单独放行：resetStats 需要清零，track 需要累加
const STAT_FIELDS = ['impressions', 'clicks', 'spent', 'spentToday'];

function update(id, patch) {
  const all = load();
  const i = all.findIndex((x) => x.id === id);
  if (i < 0) return null;
  const clean = {};
  EDITABLE.concat(STAT_FIELDS).forEach((k) => { if (patch[k] !== undefined) clean[k] = patch[k]; });
  all[i] = Object.assign({}, all[i], clean);
  save(all);
  return all[i];
}

function remove(id) {
  save(load().filter((x) => x.id !== id));
  return true;
}

function toggle(id, enabled) {
  const cur = get(id);
  if (!cur) return null;
  return update(id, { enabled: enabled != null ? !!enabled : cur.enabled === false });
}

function resetStats(id) {
  return update(id, { impressions: 0, clicks: 0, spent: 0, spentToday: 0 });
}

/* ============================================================
 * 席位占用（同一位置可投多条，按顺序占位）
 * ============================================================ */
function occupancy(position) {
  const pos = positionOf(position);
  const used = list().filter((x) => x.position === position);
  const running = used.filter((x) => statusOf(x) === 'running');
  return {
    position,
    name: pos.name,
    slots: pos.slots,
    used: running.length,
    total: used.length,
    free: Math.max(0, pos.slots - running.length),
    full: running.length >= pos.slots,
    items: used
  };
}

/* ============================================================
 * 前台取数：按位置取"正在投放"的素材，未配置时由调用方回落静态数据
 * ============================================================ */
function liveAt(position, ctx) {
  const aud = (ctx && ctx.audience) || 'all';
  return list().filter((x) => {
    if (x.position !== position) return false;
    if (statusOf(x) !== 'running') return false;
    if (!inPeriod(x)) return false;
    if (x.audience && x.audience !== 'all' && x.audience !== aud) return false;
    return true;
  });
}

// 首页 Hero 卡（回落：调用方传入静态 heroCards）
function homeHero(staticCards) {
  const live = liveAt('home_hero');
  if (!live.length) return staticCards || [];
  return live.map((x) => ({
    id: x.id,
    type: x.linkType === 'none' ? 'banner' : 'banner',
    title: x.title,
    sub: x.sub,
    cta: x.cta,
    img: x.img,
    bg: x.bg,
    linkType: x.linkType,
    linkId: x.linkId,
    link: x.link,
    _ad: true,
    _advertiser: x.advertiser
  }));
}

// 推荐位：按权重降序给出置顶作品 id 列表
function recList(position) {
  const live = liveAt(position).filter((x) => x.kind === 'rec' || true);
  return live.slice().sort((a, b) => (b.weight || 0) - (a.weight || 0));
}

// 按推荐位置顶排序作品：命中推荐位的作品排前面（权重降序），其余保持原序
function applyRec(items, position) {
  const recs = recList(position);
  if (!recs.length) return items;
  const rank = {};
  recs.forEach((r, i) => {
    const key = String(r.linkId || '');
    if (key) rank[key] = (r.weight || 0) * 1000 + (100 - i);
  });
  const boosted = [];
  const rest = [];
  items.forEach((w) => {
    if (rank[String(w.id)] !== undefined) boosted.push(Object.assign({}, w, { _recWeight: rank[String(w.id)] }));
    else rest.push(w);
  });
  boosted.sort((a, b) => b._recWeight - a._recWeight);
  return boosted.concat(rest);
}

// 市集信息流插入：每 feedGap 件插入一张原生广告卡
function injectFeed(items, position, gap) {
  const ads = liveAt(position || 'market_feed');
  if (!ads.length) return items;
  const step = gap || 8;
  const out = items.slice();
  ads.forEach((ad, i) => {
    const at = Math.min(out.length, step * (i + 1) + i);
    out.splice(at, 0, {
      _isAd: true,
      id: 'ADSLOT-' + ad.id,
      title: ad.title,
      sub: ad.sub,
      img: ad.img,
      cta: ad.cta,
      bg: ad.bg,
      linkType: ad.linkType,
      linkId: ad.linkId,
      link: ad.link,
      advertiser: ad.advertiser
    });
  });
  return out;
}

/* ============================================================
 * 曝光 / 点击打点（供前台埋点，驱动统计与预算）
 * ============================================================ */
function track(id, type) {
  const all = load();
  const i = all.findIndex((x) => x.id === id);
  if (i < 0) return null;
  if (type === 'click') {
    all[i].clicks = (all[i].clicks || 0) + 1;
    // 原型按 CPC 0.8 元计消耗
    const cost = 0.8;
    all[i].spent = Math.round(((all[i].spent || 0) + cost) * 100) / 100;
    all[i].spentToday = Math.round(((all[i].spentToday || 0) + cost) * 100) / 100;
  } else {
    all[i].impressions = (all[i].impressions || 0) + 1;
    const cost = 0.06; // CPM 60 → 每次曝光 0.06 元
    all[i].spent = Math.round(((all[i].spent || 0) + cost) * 100) / 100;
    all[i].spentToday = Math.round(((all[i].spentToday || 0) + cost) * 100) / 100;
  }
  save(all);
  return all[i];
}

/* ============================================================
 * 关键词竞价
 *   quality 质量分 1-10；rankScore = 出价 × 质量分，决定预估排名
 *   出价最高者排第 1，前台搜索命中该词时其落地页置顶
 * ============================================================ */
const MATCH = { exact: '精确匹配', phrase: '短语匹配', broad: '广泛匹配' };
const REGIONS = ['全国', '江西 · 景德镇', '广东', '浙江', '江苏', '北京', '上海', '四川'];

function decorateKw(k) {
  const score = Math.round((Number(k.bid || 0) * Number(k.quality || 1)) * 100) / 100;
  const competitors = load().filter((x) => x.kind === 'kw' && x.keyword === k.keyword && x.id !== k.id);
  const better = competitors.filter((x) => (x.bid * x.quality) > score).length;
  const rank = better + 1;
  const ctr = k.impressions ? Math.round((k.clicks / k.impressions) * 1000) / 10 : 0;
  return Object.assign({}, k, {
    _score: score,
    _scoreText: score.toFixed(2),
    _rank: rank,
    _rankText: '第 ' + rank + ' 位',
    _matchText: MATCH[k.match] || '精确匹配',
    _regionText: k.region || '全国',
    _bidText: '¥' + Number(k.bid || 0).toFixed(2),
    _ctr: ctr,
    _ctrText: ctr + '%',
    _impText: Number(k.impressions || 0).toLocaleString('zh-CN'),
    _clkText: Number(k.clicks || 0).toLocaleString('zh-CN'),
    _spentText: '¥' + Number(k.spent || 0).toLocaleString('zh-CN'),
    _landingText: k.landingTitle || '未设置落地页',
    _statusText: k.enabled === false ? '已暂停' : '推广中',
    _status: k.enabled === false ? 'paused' : 'running'
  });
}

function listKeywords() {
  return list('kw').map((k) => decorateKw(k)).sort((a, b) => a._rank - b._rank || b._score - a._score);
}

function listKeywordsDecorated() { return listKeywords(); }

function createKeyword(payload) {
  const kw = Object.assign({
    id: rid('KW'),
    kind: 'kw',
    keyword: '',
    match: 'exact',
    bid: 1.0,
    quality: 6,
    region: '全国',
    period: 'all',
    dailyBudget: 0,
    spent: 0,
    spentToday: 0,
    impressions: 0,
    clicks: 0,
    landingType: 'work',
    landingId: '',
    landingTitle: '',
    enabled: true,
    createdAt: new Date().toISOString()
  }, payload || {});
  const all = load();
  all.unshift(kw);
  save(all);
  return kw;
}

const KW_EDITABLE = ['keyword', 'match', 'bid', 'quality', 'region', 'period', 'dailyBudget',
  'landingType', 'landingId', 'landingTitle', 'enabled'];

function updateKeyword(id, patch) {
  const all = load();
  const i = all.findIndex((x) => x.id === id);
  if (i < 0) return null;
  const clean = {};
  KW_EDITABLE.forEach((k) => { if (patch[k] !== undefined) clean[k] = patch[k]; });
  all[i] = Object.assign({}, all[i], clean);
  save(all);
  return all[i];
}

function removeKeyword(id) { return remove(id); }

function toggleKeyword(id, enabled) {
  const cur = get(id);
  if (!cur) return null;
  return updateKeyword(id, { enabled: enabled != null ? !!enabled : cur.enabled === false });
}

// 竞价统计
function kwMetrics() {
  const kws = list('kw');
  const bidSum = kws.reduce((s, k) => s + Number(k.bid || 0), 0);
  return {
    total: kws.length,
    running: kws.filter((k) => k.enabled !== false).length,
    avgBid: kws.length ? Math.round((bidSum / kws.length) * 100) / 100 : 0,
    impressions: kws.reduce((s, k) => s + (k.impressions || 0), 0),
    clicks: kws.reduce((s, k) => s + (k.clicks || 0), 0),
    spent: Math.round(kws.reduce((s, k) => s + (k.spent || 0), 0) * 100) / 100
  };
}

/* ============================================================
 * 搜索热词（搜索框下方胶囊）：竞价词里取排名靠前的 + 启用的热词条广告
 * ============================================================ */
function hotKeywords(limit) {
  const kws = list('kw')
    .filter((k) => k.enabled !== false)
    .map((k) => ({ keyword: k.keyword, score: Number(k.bid || 0) * Number(k.quality || 1), _bid: true }))
    .sort((a, b) => b.score - a.score);
  const fromAds = liveAt('market_hot').map((x) => ({ keyword: x.title, score: 9999, _bid: true, _adId: x.id }));
  const merged = fromAds.concat(kws);
  const seen = {};
  const out = [];
  merged.forEach((k) => {
    if (!k.keyword || seen[k.keyword]) return;
    seen[k.keyword] = 1;
    out.push(k);
  });
  return limit ? out.slice(0, limit) : out;
}

// 关键词竞价落地：搜索词命中某竞价词时，返回该词绑定的置顶作品
function bidWinner(kwText) {
  const k = String(kwText || '').trim();
  if (!k) return null;
  const hits = list('kw').filter((x) => {
    if (x.enabled === false) return false;
    const w = String(x.keyword || '');
    if (!w) return false;
    if (x.match === 'exact') return w === k;
    if (x.match === 'phrase') return k.indexOf(w) >= 0 || w.indexOf(k) >= 0;
    return k.indexOf(w) >= 0 || w.indexOf(k) >= 0; // broad
  });
  if (!hits.length) return null;
  // 出价 × 质量分最高者胜出
  hits.sort((a, b) => (b.bid * b.quality) - (a.bid * a.quality));
  const win = hits[0];
  return decorateKw(win);
}

/* ============================================================
 * 后台概览指标
 * ============================================================ */
function metrics() {
  const ads = list('ad');
  const recs = list('rec');
  const running = ads.filter((x) => statusOf(x) === 'running');
  const imp = ads.reduce((s, x) => s + (x.impressions || 0), 0);
  const clk = ads.reduce((s, x) => s + (x.clicks || 0), 0);
  const spent = ads.reduce((s, x) => s + (x.spent || 0), 0);
  return {
    adTotal: ads.length,
    adRunning: running.length,
    recTotal: recs.length,
    recRunning: recs.filter((x) => statusOf(x) === 'running').length,
    impressions: imp,
    clicks: clk,
    ctr: imp ? Math.round((clk / imp) * 1000) / 10 : 0,
    spent: Math.round(spent * 100) / 100,
    spentText: '¥' + Math.round(spent).toLocaleString('zh-CN'),
    impText: imp.toLocaleString('zh-CN'),
    clkText: clk.toLocaleString('zh-CN')
  };
}

/* ============================================================
 * 种子数据
 * ============================================================ */
function seedImgs() {
  const { works } = require('../data/products');
  return {
    w0: works[0] ? works[0].cover : '',
    w1: works[1] ? works[1].cover : '',
    w2: works[2] ? works[2].cover : '',
    w3: works[3] ? works[3].cover : ''
  };
}

function ensureSeed() {
  if (load().length) return;
  const { works } = require('../data/products');
  const img = seedImgs();
  const now = Date.now();
  const iso = (d) => new Date(d).toISOString();
  const seeds = [
    {
      id: 'AD-SEED-001', kind: 'ad', position: 'home_hero',
      title: '大师手作 · 景德镇', sub: '柴烧季 · 孤品首发', cta: '立即选购',
      img: img.w0, bg: '#B06550', linkType: 'page', linkId: 'market', link: '',
      advertiser: '执瓷平台自营', period: 'all', audience: 'all',
      startAt: iso(now - 86400000 * 10), endAt: iso(now + 86400000 * 20),
      budget: 20000, dailyBudget: 800, spent: 14260, spentToday: 386,
      impressions: 186420, clicks: 6248, weight: 90, enabled: true,
      createdAt: iso(now - 86400000 * 10)
    },
    {
      id: 'AD-SEED-002', kind: 'ad', position: 'home_hero',
      title: '优选匠人认证', sub: '每一件都经过程见证', cta: '了解认证',
      img: img.w1, bg: '#4E7499', linkType: 'page', linkId: 'apply', link: '',
      advertiser: '执瓷平台自营', period: 'all', audience: 'all',
      startAt: iso(now - 86400000 * 5), endAt: iso(now + 86400000 * 25),
      budget: 12000, dailyBudget: 500, spent: 4380, spentToday: 210,
      impressions: 92460, clicks: 2891, weight: 70, enabled: true,
      createdAt: iso(now - 86400000 * 5)
    },
    {
      id: 'AD-SEED-003', kind: 'ad', position: 'market_hot',
      title: '柴烧主人杯', sub: '搜索直达', cta: '去看看',
      img: '', bg: '#8C4A38', linkType: 'page', linkId: 'search', link: '柴烧',
      advertiser: '景泰天青窑', period: 'all', audience: 'all',
      startAt: iso(now - 86400000 * 3), endAt: iso(now + 86400000 * 30),
      budget: 3000, dailyBudget: 120, spent: 862, spentToday: 46,
      impressions: 42180, clicks: 1932, weight: 60, enabled: true,
      createdAt: iso(now - 86400000 * 3)
    },
    {
      id: 'AD-SEED-004', kind: 'ad', position: 'market_feed',
      title: '匠人 · 一窑一色专场', sub: '进店逛更多柴烧孤品', cta: '进店选购',
      img: img.w2, bg: '#6E3B2A', linkType: 'shop', linkId: 's1', link: '',
      advertiser: '景泰天青窑', period: 'all', audience: 'all',
      startAt: iso(now - 86400000 * 2), endAt: iso(now + 86400000 * 15),
      budget: 6000, dailyBudget: 300, spent: 1240, spentToday: 168,
      impressions: 28640, clicks: 1106, weight: 55, enabled: true,
      createdAt: iso(now - 86400000 * 2)
    },
    {
      id: 'AD-SEED-005', kind: 'ad', position: 'home_splash',
      title: '新人首单立减 30', sub: '领券即用 · 无门槛叠加', cta: '立即领取',
      img: '', bg: '#7A8C5E', linkType: 'page', linkId: 'coupons', link: '',
      advertiser: '执瓷平台自营', period: 'all', audience: 'new',
      startAt: iso(now - 86400000), endAt: iso(now + 86400000 * 30),
      budget: 0, dailyBudget: 0, spent: 0, spentToday: 0,
      impressions: 0, clicks: 0, weight: 100, enabled: false,
      createdAt: iso(now - 86400000)
    },
    {
      id: 'RC-SEED-001', kind: 'rec', position: 'home_rec',
      title: '首页本期推荐 · 置顶位', sub: '权重越高越靠前', cta: '',
      img: '', bg: '#B06550', linkType: 'work', linkId: String(works[0] ? works[0].id : ''), link: '',
      advertiser: '平台运营', period: 'all', audience: 'all',
      startAt: '', endAt: '', budget: 0, dailyBudget: 0, spent: 0, spentToday: 0,
      impressions: 0, clicks: 0, weight: 88, enabled: true, createdAt: iso(now)
    },
    {
      id: 'RC-SEED-002', kind: 'rec', position: 'shop_rec',
      title: '店铺页推荐 · 匠人自荐', sub: '', cta: '',
      img: '', bg: '#4E7499', linkType: 'work', linkId: String(works[1] ? works[1].id : ''), link: '',
      advertiser: '素云粉彩工作室', period: 'all', audience: 'all',
      startAt: '', endAt: '', budget: 0, dailyBudget: 0, spent: 0, spentToday: 0,
      impressions: 0, clicks: 0, weight: 65, enabled: true, createdAt: iso(now)
    },
    // ---- 关键词竞价 ----
    {
      id: 'KW-SEED-001', kind: 'kw', keyword: '柴烧主人杯', match: 'phrase', bid: 3.2, quality: 8,
      region: '全国', period: 'all', dailyBudget: 200, spent: 186.4, spentToday: 32.8,
      impressions: 12480, clicks: 386, landingType: 'work',
      landingId: String(works[0] ? works[0].id : ''), landingTitle: works[0] ? works[0].title : '',
      enabled: true, createdAt: '2026-09-01T09:00:00.000Z'
    },
    {
      id: 'KW-SEED-002', kind: 'kw', keyword: '柴烧主人杯', match: 'phrase', bid: 2.6, quality: 6,
      region: '广东', period: 'all', dailyBudget: 120, spent: 92.8, spentToday: 18.4,
      impressions: 8460, clicks: 214, landingType: 'shop',
      landingId: 's2', landingTitle: '素云粉彩工作室',
      enabled: true, createdAt: '2026-09-02T09:00:00.000Z'
    },
    {
      id: 'KW-SEED-003', kind: 'kw', keyword: '手绘盖碗', match: 'exact', bid: 2.1, quality: 7,
      region: '全国', period: 'all', dailyBudget: 100, spent: 74.6, spentToday: 12.0,
      impressions: 6240, clicks: 168, landingType: 'work',
      landingId: String(works[1] ? works[1].id : ''), landingTitle: works[1] ? works[1].title : '',
      enabled: true, createdAt: '2026-09-03T09:00:00.000Z'
    },
    {
      id: 'KW-SEED-004', kind: 'kw', keyword: '景德镇 茶器', match: 'broad', bid: 1.8, quality: 5,
      region: '浙江', period: 'workday', dailyBudget: 80, spent: 46.2, spentToday: 8.6,
      impressions: 5120, clicks: 96, landingType: 'page',
      landingId: 'market', landingTitle: '执瓷市集 · 茶事雅集',
      enabled: true, createdAt: '2026-09-04T09:00:00.000Z'
    },
    {
      id: 'KW-SEED-005', kind: 'kw', keyword: '无铅釉餐具', match: 'exact', bid: 1.2, quality: 6,
      region: '全国', period: 'all', dailyBudget: 60, spent: 21.6, spentToday: 4.2,
      impressions: 2180, clicks: 42, landingType: 'work',
      landingId: String(works[2] ? works[2].id : ''), landingTitle: works[2] ? works[2].title : '',
      enabled: false, createdAt: '2026-09-05T09:00:00.000Z'
    }
  ];
  save(seeds);
}

module.exports = {
  // 字典
  POSITIONS, AD_POSITIONS, PERIODS, AUDIENCES, STATUS_TEXT, MATCH, REGIONS,
  positionOf,
  // 广告位 / 推荐位
  list, listDecorated, get, create, update, remove, toggle, resetStats, decorate,
  statusOf, occupancy, metrics,
  // 前台
  liveAt, homeHero, recList, applyRec, injectFeed, track,
  // 关键词竞价
  listKeywords, listKeywordsDecorated, createKeyword, updateKeyword, removeKeyword,
  toggleKeyword, kwMetrics, hotKeywords, bidWinner,
  // 种子
  ensureSeed
};
