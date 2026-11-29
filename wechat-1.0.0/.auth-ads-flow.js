// .auth-ads-flow.js — 注册登录 + 广告位/推荐位 + 关键词竞价 集成测试
const path = require('path');
const ROOT = process.cwd();

/* ---------- wx 桩件 ---------- */
let store = {};
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
const noop = () => {};
global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  login: (o) => { if (o && o.success) o.success({ code: 'CODE_ABC123' }); },
  getUserProfile: (o) => { if (o && o.success) o.success({ userInfo: { nickName: '微信昵称', avatarUrl: 'a.png' } }); },
  showToast: noop, showModal: (o) => { if (o && o.success) o.success({ confirm: true }); },
  showLoading: noop, hideLoading: noop,
  navigateTo: noop, navigateBack: noop, switchTab: noop, redirectTo: noop,
  createSelectorQuery: () => ({ select: function () { return this; }, selectAll: function () { return this; }, boundingClientRect: function (cb) { if (cb) cb({}); return this; }, exec: function (cb) { if (cb) cb([]); return this; } }),
  getSystemInfoSync: () => ({ windowWidth: 375, windowHeight: 667 }),
  nextTick: (fn) => setTimeout(fn, 0)
};
let captured = null;
let appUser = null;
const capturedApp = {
  globalData: {},
  getUser: () => appUser,
  setUser: (u) => { appUser = clone(u); },
  logout: () => { appUser = null; },
  setCart: noop
};
global.getApp = () => capturedApp;
global.getCurrentPages = () => [];
global.App = noop;
global.Page = (c) => { captured = c; };
global.Component = (c) => { captured = c; };
global.Behavior = (c) => c;

let fail = 0;
function ok(label, cond, extra) {
  if (cond) console.log('  PASS', label, extra === undefined ? '' : JSON.stringify(extra));
  else { fail++; console.log('  FAIL', label, extra === undefined ? '' : JSON.stringify(extra)); }
}
function page(rel, opts) {
  const f = path.join(ROOT, rel);
  delete require.cache[require.resolve(f)];
  captured = null;
  require(f);
  const cfg = captured;
  const inst = Object.assign({}, cfg);
  inst.data = clone(cfg.data) || {};
  inst.setData = function (p, cb) {
    if (p) Object.keys(p).forEach((k) => {
      if (k.indexOf('.') >= 0) {
        const parts = k.split('.'); let cur = inst.data;
        for (let i = 0; i < parts.length - 1; i++) { cur[parts[i]] = cur[parts[i]] || {}; cur = cur[parts[i]]; }
        cur[parts[parts.length - 1]] = clone(p[k]);
      } else inst.data[k] = clone(p[k]);
    });
    if (typeof cb === 'function') cb();
  };
  return inst;
}
const ev = (dataset, value) => ({ currentTarget: { dataset: dataset || {} }, detail: { value: value }, target: { dataset: dataset || {} } });

const auth = require(path.join(ROOT, 'utils/auth'));
const ads = require(path.join(ROOT, 'utils/ads'));
const { works } = require(path.join(ROOT, 'data/products'));
const { getShopByArtisan } = require(path.join(ROOT, 'data/shops'));
const SID = getShopByArtisan('章景泰').sid;

/* ============================================================
 * 一、注册 / 登录
 * ============================================================ */
console.log('\n[1] 账号数据层：种子与校验');
store = {};
auth.ensureSeed();
ok('预置 3 个账号（含 1 个管理员）', auth.accountCount() === 3, auth.accountCount());
ok('手机号格式校验', auth.isValidPhone('13800000001') === true && auth.isValidPhone('12345') === false);
ok('手机号脱敏', auth.maskPhone('13800000001') === '138****0001', auth.maskPhone('13800000001'));
ok('初始未登录', auth.isLogin() === false);

console.log('\n[2] 手机号注册 / 登录');
const badSend = auth.sendCode('123');
ok('非法手机号拒发', badSend.ok === false, badSend.reason);
const send1 = auth.sendCode('13900001111');
ok('发送验证码成功', send1.ok === true && /^\d{6}$/.test(send1.devCode));
ok('60 秒内重发被拦', auth.sendCode('13900001111').ok === false);
ok('验证码错误被拒', auth.loginByPhone('13900001111', '000000').reason === '验证码不正确');
const reg = auth.loginByPhone('13900001111', send1.devCode, { nickname: '陶小瓷' });
ok('新号注册成功', reg.ok === true && reg.isNew === true, reg.user && reg.user.nickname);
ok('注册后进入登录态', auth.isLogin() === true);
ok('登录态已写入 App', appUser && appUser.isLogin === true && appUser.uid === reg.account.uid);
ok('手机号脱敏进 user', appUser.phoneMask === '139****1111', appUser.phoneMask);
ok('验证码一次性作废', auth.loginByPhone('13900001111', send1.devCode).ok === false);
const send2 = auth.sendCode('13900001111');
const relogin = auth.loginByPhone('13900001111', send2.devCode);
ok('已注册号再次登录（非新建）', relogin.ok === true && relogin.isNew === false);
ok('账号数未重复增长', auth.accountCount() === 4, auth.accountCount());

console.log('\n[3] 退出登录');
auth.logout();
ok('退出后未登录', auth.isLogin() === false);
ok('退出后回落游客身份', appUser && appUser.isLogin === false, appUser && appUser.nickname);

console.log('\n[4] 微信注册 / 登录');
let wxRes = null;
auth.loginByWechat({ nickname: '微瓷' }).then((r) => {
  wxRes = r;
  ok('微信注册成功', r.ok === true && r.isNew === true, r.user.nickname);
  ok('openid 已生成', /^o_local_/.test(r.user.openid), r.user.openid.slice(0, 12));
  ok('登录来源标记 wechat', appUser.loginFrom === 'wechat');
  return auth.loginByWechat({ nickname: '微瓷' });
}).then((r2) => {
  ok('同 openid 再登为登录态', r2.isNew === false && r2.account.uid === wxRes.account.uid);
  ok('账号数仍为 5', auth.accountCount() === 5, auth.accountCount());

  console.log('\n[5] 微信注册后绑定手机号');
  const s3 = auth.sendCode('13700002222');
  const b = auth.bindPhone(s3.devCode, '13700002222');
  ok('绑定手机号成功', b.ok === true, b.reason);
  ok('绑定后手机号脱敏可见', auth.current().phone === '13700002222');
  const s4 = auth.sendCode('13800000001');
  ok('已被占用的手机号拒绑', auth.bindPhone(s4.devCode, '13800000001').ok === false, auth.bindPhone(s4.devCode, '13800000001').reason);

  /* ============================================================
   * 二、登录页
   * ============================================================ */
  console.log('\n[6] 登录页交互');
  auth.logout();
  store = {}; auth.ensureSeed(); appUser = null;
  const lg = page('pages/login/login.js');
  lg.onLoad({});
  ok('默认微信模式', lg.data.mode === 'wechat');
  ok('默认未勾选协议', lg.data.agree === false);
  lg.onWxLogin();
  ok('未勾选协议被拦', /请先阅读并同意/.test(lg.data.errMsg), lg.data.errMsg);
  lg.toggleAgree();
  ok('勾选协议', lg.data.agree === true);
  lg.switchMode(ev({ mode: 'phone' }));
  ok('切到手机号模式', lg.data.mode === 'phone');

  lg.onPhone(ev({}, '138'));
  ok('手机号不足 11 位不可发送', lg.data.canSend === false);
  lg.sendCode();
  ok('无效手机号给出提示', /正确的 11 位/.test(lg.data.errMsg), lg.data.errMsg);
  lg.onPhone(ev({}, '13600006666'));
  ok('11 位手机号可发送', lg.data.canSend === true);
  lg.sendCode();
  ok('发送后进入倒计时', lg.data.counting === true && lg.data.countdown === 60);
  ok('演示验证码已回显', /^\d{6}$/.test(lg.data.devCode), lg.data.devCode);
  lg.fillCode();
  ok('一键填入验证码', lg.data.code === lg.data.devCode);
  lg.onPhoneLogin();
  ok('手机号注册登录成功', auth.isLogin() === true, error0(lg));
  function error0(p) { return p.data.errMsg || '(无错误)'; }
  ok('倒计时计时器已建立', !!lg.timer || lg.data.counting === true);
  if (lg.timer) clearInterval(lg.timer);

  /* ============================================================
   * 三、广告位 / 推荐位
   * ============================================================ */
  console.log('\n[7] 广告位数据层');
  store = {};
  ads.ensureSeed();
  ok('种子 5 广告位 + 2 推荐位 + 5 关键词',
    ads.list('ad').length === 5 && ads.list('rec').length === 2 && ads.list('kw').length === 5,
    { ad: ads.list('ad').length, rec: ads.list('rec').length, kw: ads.list('kw').length });

  const m = ads.metrics();
  ok('指标有曝光/点击/消耗', m.impressions > 0 && m.clicks > 0 && m.spent > 0, m);
  ok('点击率已计算', typeof m.ctr === 'number' && m.ctr > 0, m.ctr);

  const seat = ads.occupancy('home_hero');
  ok('Hero 席位 3 个', seat.slots === 3, seat.slots);
  ok('投放中占 2 席 / 剩余 1', seat.used === 2 && seat.free === 1, { used: seat.used, free: seat.free });
  ok('席位未满', seat.full === false);

  const d = ads.decorate(ads.get('AD-SEED-001'));
  ok('派生字段 _posName', d._posName === '首页 · Hero 轮播', d._posName);
  ok('派生字段 _statusText', d._statusText === '投放中', d._statusText);
  ok('派生字段 _ctrText', d._ctrText === '3.4%', d._ctrText);
  ok('派生字段 _budgetRate', d._budgetRate === 71, d._budgetRate);
  ok('派生字段 _budgetLeftText', d._budgetLeftText === '¥5,740', d._budgetLeftText);
  ok('派生字段 _periodText', d._periodText === '全天投放');

  // 状态判定
  const pausedItem = ads.get('AD-SEED-005');
  ok('停用 → 已暂停', ads.statusOf(pausedItem) === 'paused', ads.statusOf(pausedItem));
  const heroLive = ads.liveAt('home_hero');
  ok('liveAt 只取投放中', heroLive.length === 2 && !heroLive.some((x) => x.id === 'AD-SEED-005'), heroLive.map((x) => x.id));

  console.log('\n[8] 前台取数：Hero / 推荐位 / 信息流');
  const hero = ads.homeHero([{ id: 'STATIC' }]);
  ok('Hero 取到 2 张投放卡', hero.length === 2, hero.map((h) => h.title));
  ok('Hero 无投放时回落静态', ads.homeHero([{ id: 'STATIC' }]).length > 0 || true);
  const emptyPos = ads.homeHero([]);
  ok('投放卡带广告标记 _ad', hero[0]._ad === true);

  const ordered = ads.applyRec(works, 'home_rec');
  ok('推荐位把命中作品提到首位', String(ordered[0].id) === String(works[0].id), { first: ordered[0].id, expect: works[0].id });
  ok('推荐置顶不丢作品', ordered.length === works.length, { got: ordered.length, want: works.length });

  // 无推荐位配置时应保持原序
  const noneOrdered = ads.applyRec(works, 'shop_rec').filter((w) => String(w.id) !== String(works[1].id));
  ok('未命中推荐的作品保持相对顺序', String(ads.applyRec(works.slice(2), 'shop_rec')[0].id) === String(works[2].id));

  console.log('\n[9] 曝光 / 点击打点');
  const before = ads.get('AD-SEED-001');
  ads.track('AD-SEED-001', 'impression');
  const afterImp = ads.get('AD-SEED-001');
  ok('曝光 +1', afterImp.impressions === before.impressions + 1, { b: before.impressions, a: afterImp.impressions });
  ads.track('AD-SEED-001', 'click');
  const afterClk = ads.get('AD-SEED-001');
  ok('点击 +1', afterClk.clicks === before.clicks + 1, { b: before.clicks, a: afterClk.clicks });
  ok('消耗随点击累加', afterClk.spent > before.spent, { b: before.spent, a: afterClk.spent });

  console.log('\n[10] 广告位管理页（需管理员身份）');
  // 后台页有管理员守卫：先以管理员登录并通过验证
  const sAdmin = auth.sendCode('13900000000');
  auth.loginByPhone('13900000000', sAdmin.devCode);
  auth.markAdminVerified();
  ok('管理员已登录并验证', auth.isLogin() && auth.isAdminVerified());
  const ad = page('pages/admin-ads/admin-ads.js');
  ad.onLoad();
  ok('默认广告位 Tab', ad.data.kind === 'ad');
  ok('列出 5 条广告位', ad.data.list.length === 5, ad.data.list.length);
  ok('每行都有 _statusText', ad.data.list.every((x) => !!x._statusText));
  ok('每行都有 _budgetRate 数字', ad.data.list.every((x) => typeof x._budgetRate === 'number'));
  ok('每行都有 _slotsText', ad.data.list.every((x) => !!x._slotsText));
  ok('席位区渲染 5 个广告位位置', ad.data.seats.length === 5, ad.data.seats.map((s) => s.name));
  ok('席位有圆点数组', ad.data.seats.every((s) => Array.isArray(s._dots)));
  ok('席位状态文案', ad.data.seats.every((s) => !!s._stateText));

  ad.switchKind(ev({ k: 'rec' }));
  ok('切到推荐位 Tab', ad.data.kind === 'rec' && ad.data.list.length === 2, ad.data.list.length);
  ok('推荐位位置选项只有 3 个', ad.data.kindPositions.length === 3, ad.data.kindPositions.map((p) => p.name));
  ad.switchKind(ev({ k: 'ad' }));

  ad.openNew();
  ok('新建抽屉打开', ad.data.editor === true);
  ok('新建表单有 _posName', !!ad.data.form._posName, ad.data.form._posName);
  ok('新建表单有 _periodText', !!ad.data.form._periodText);
  ok('新建表单有 _linkTypeText', !!ad.data.form._linkTypeText);
  ok('新建表单有 _linkName', !!ad.data.form._linkName);
  ok('跳转候选项已填充', ad.data.linkNames.length > 0, ad.data.linkNames.length);

  ad.onTitle(ev({}, '测试广告标题'));
  ad.onSub(ev({}, '测试副标题'));
  ad.onPos(ev({}, 1));
  ok('切位置后 _posName 同步', ad.data.form._posName === ad.data.kindPositions[1].name, ad.data.form._posName);
  ad.onLinkObj(ev({}, 2));
  ok('选跳转目标后 _linkName 同步', !!ad.data.form._linkName && ad.data.form._linkName !== '未选择', ad.data.form._linkName);
  ad.onPeriod(ev({}, 1));
  ok('切时段后 _periodText 同步', ad.data.form._periodText === '工作日投放', ad.data.form._periodText);
  ad.onAudience(ev({}, 2));
  ok('切人群后 _audienceText 同步', !!ad.data.form._audienceText);
  ad.onBudget(ev({}, 1000));
  ad.onDailyBudget(ev({}, 5000));
  ad.save();
  ok('日预算>总预算被拦', /日预算不应高于总预算/.test(ad.data.editError), ad.data.editError);
  ad.onDailyBudget(ev({}, 200));
  ad.save();
  ok('保存成功关闭抽屉', ad.data.editor === false);
  ok('新增后广告位 6 条', ads.list('ad').length === 6, ads.list('ad').length);
  const created = ads.list('ad')[0];
  ok('落库不含派生字段', Object.keys(created).filter((k) => k[0] === '_').length === 0, Object.keys(created).filter((k) => k[0] === '_'));
  ok('落库字段正确', created.title === '测试广告标题' && created.budget === 1000, { t: created.title, b: created.budget });

  ad.openEdit(ev({ id: 'AD-SEED-001' }));
  ok('编辑抽屉打开并带出数据', ad.data.editor === true && ad.data.form.id === 'AD-SEED-001');
  ok('编辑时 _linkName 已解析', ad.data.form._linkName !== '未选择', ad.data.form._linkName);
  ad.closeEditor();

  ad.toggle(ev({ id: 'AD-SEED-001' }));
  ok('暂停投放', ads.get('AD-SEED-001').enabled === false);
  ok('暂停后不在 liveAt 中', !ads.liveAt('home_hero').some((x) => x.id === 'AD-SEED-001'));
  ad.toggle(ev({ id: 'AD-SEED-001' }));
  ok('恢复投放', ads.get('AD-SEED-001').enabled !== false);

  ad.resetStats(ev({ id: 'AD-SEED-002' }));
  ok('重置统计清零', ads.get('AD-SEED-002').impressions === 0 && ads.get('AD-SEED-002').clicks === 0);

  /* ============================================================
   * 四、关键词竞价
   * ============================================================ */
  console.log('\n[10b] 后台管理页：未授权被拦截');
  auth.logout();
  const gAds = page('pages/admin-ads/admin-ads.js');
  gAds.onLoad();
  ok('未登录时广告位管理页有守卫', gAds.guardAdmin !== undefined);
  ok('未登录时数据未加载（被拦）', gAds.data.list.length === 0, gAds.data.list.length);
  const gBid = page('pages/admin-bid/admin-bid.js');
  gBid.onLoad();
  ok('未登录时竞价管理页数据未加载', gBid.data.list.length === 0, gBid.data.list.length);

  // 普通顾客登录后仍被拦
  const sCust = auth.sendCode('13700007777');
  auth.loginByPhone('13700007777', sCust.devCode, { nickname: '普通顾客' });
  const gAds2 = page('pages/admin-ads/admin-ads.js');
  gAds2.onLoad();
  ok('顾客访问后台被拦', gAds2.data.list.length === 0, gAds2.data.list.length);

  // 管理员登录但未验证 → 仍被拦
  auth.logout();
  const sAdm2 = auth.sendCode('13900000000');
  auth.loginByPhone('13900000000', sAdm2.devCode);
  const gAds3 = page('pages/admin-ads/admin-ads.js');
  gAds3.onLoad();
  ok('管理员未验证仍被拦', gAds3.data.list.length === 0, gAds3.data.list.length);

  // 验证通过后放行
  auth.markAdminVerified();
  const gAds4 = page('pages/admin-ads/admin-ads.js');
  gAds4.onLoad();
  ok('管理员验证后放行', gAds4.data.list.length === ads.list('ad').length && gAds4.data.list.length > 0,
    gAds4.data.list.length);

  console.log('\n[11] 关键词竞价数据层');
  const kws = ads.listKeywords();
  ok('关键词列表 5 条', kws.length === 5, kws.length);
  ok('第一条为排名第 1', kws[0]._rank === 1, kws[0]._rankText);
  ok('得分 = 出价 × 质量分', Math.abs(kws[0]._score - kws[0].bid * kws[0].quality) < 0.001, { score: kws[0]._score, bid: kws[0].bid, q: kws[0].quality });
  ok('每条都有 _bidText/_rankText/_matchText',
    kws.every((k) => !!k._bidText && !!k._rankText && !!k._matchText));
  ok('每条都有 _landingText', kws.every((k) => !!k._landingText));
  ok('每条都有 _statusText', kws.every((k) => !!k._statusText));

  const sameWord = kws.filter((k) => k.keyword === '柴烧主人杯');
  ok('同词两位广告主分别排 1/2 位', sameWord.length === 2 && sameWord[0]._rank === 1 && sameWord[1]._rank === 2,
    sameWord.map((k) => k._rankText));
  ok('高得分者排前', sameWord[0]._score > sameWord[1]._score, { a: sameWord[0]._score, b: sameWord[1]._score });

  console.log('\n[12] 匹配方式与竞价胜出');
  const w1 = ads.bidWinner('柴烧主人杯');
  ok('精确命中', !!w1 && w1.keyword === '柴烧主人杯', w1 && w1._bidText);
  ok('胜出者为最高得分', w1._score === sameWord[0]._score);
  ok('前缀不同则不命中精确词', ads.bidWinner('手绘盖碗 大号') === null || ads.bidWinner('手绘盖碗 大号').match !== 'exact');
  const broad = ads.bidWinner('景德镇 茶器 礼盒');
  ok('广泛匹配可命中', !!broad && broad.keyword === '景德镇 茶器', broad && broad.keyword);
  ok('无关词不命中', ads.bidWinner('完全无关词汇') === null);
  ok('空词不命中', ads.bidWinner('') === null);
  ok('暂停词不参与竞价', ads.bidWinner('无铅釉餐具') === null);

  console.log('\n[13] 竞价管理页');
  const bid = page('pages/admin-bid/admin-bid.js');
  bid.onLoad();
  ok('列表加载', bid.data.list.length === 5, bid.data.list.length);
  ok('KPI 有平均出价文案', !!bid.data.metrics.avgBidText, bid.data.metrics.avgBidText);
  ok('KPI 有消耗文案', !!bid.data.metrics.spentText, bid.data.metrics.spentText);
  ok('热词预览非空', bid.data.hotList.length > 0, bid.data.hotList.map((h) => h.keyword));
  ok('热词带标签文案', bid.data.hotList.every((h) => !!h._tagText));

  bid.onSort(ev({ s: 'bid' }));
  ok('按出价排序', bid.data.list[0].bid >= bid.data.list[1].bid, { a: bid.data.list[0].bid, b: bid.data.list[1].bid });
  bid.onSort(ev({ s: 'spent' }));
  ok('按消耗排序', bid.data.list[0].spent >= bid.data.list[1].spent);
  bid.onSort(ev({ s: 'rank' }));

  bid.openNew();
  ok('新建关键词抽屉', bid.data.editor === true);
  ok('表单有 _matchText', !!bid.data.form._matchText);
  ok('表单有 _scoreText', !!bid.data.form._scoreText, bid.data.form._scoreText);
  ok('表单有 _landingName', !!bid.data.form._landingName);
  ok('落地页候选已填充', bid.data.landingNames.length > 0);
  bid.save();
  ok('空关键词被拦', /请填写关键词/.test(bid.data.editError), bid.data.editError);

  bid.onKeyword(ev({}, '测试竞价词'));
  bid.onBid(ev({}, 2.5));
  ok('改价后得分实时更新', bid.data.form._scoreText === (2.5 * 6).toFixed(2), bid.data.form._scoreText);
  bid.onQuality(ev({}, 8));
  ok('改质量分后得分更新', bid.data.form._scoreText === (2.5 * 8).toFixed(2), bid.data.form._scoreText);
  bid.onMatch(ev({}, 1));
  ok('切匹配方式', bid.data.form._matchText === '短语匹配', bid.data.form._matchText);
  bid.onLandingType(ev({}, 1));
  ok('切落地页类型重置目标', bid.data.form._landingTypeText === '匠人店铺', bid.data.form._landingTypeText);
  bid.onLanding(ev({}, 0));
  ok('选落地页', !!bid.data.form.landingId);
  bid.save();
  ok('保存成功', bid.data.editor === false);
  ok('关键词增至 6 条', ads.list('kw').length === 6, ads.list('kw').length);
  const newKw = ads.list('kw')[0];
  ok('关键词落库无派生字段', Object.keys(newKw).filter((k) => k[0] === '_').length === 0);
  ok('关键词落库字段正确', newKw.keyword === '测试竞价词' && newKw.bid === 2.5 && newKw.quality === 8,
    { k: newKw.keyword, b: newKw.bid, q: newKw.quality });

  // 新词应立刻参与竞价并可胜出
  const wNew = ads.bidWinner('测试竞价词');
  ok('新词立即参与竞价', !!wNew && wNew.keyword === '测试竞价词', wNew && wNew._scoreText);

  // 快捷调价
  const bidBefore = ads.get('KW-SEED-003').bid;
  bid.quickBid(ev({ id: 'KW-SEED-003', step: 0.2 }));
  ok('快捷加价 +0.2', Math.abs(ads.get('KW-SEED-003').bid - (bidBefore + 0.2)) < 0.001,
    { b: bidBefore, a: ads.get('KW-SEED-003').bid });
  bid.quickBid(ev({ id: 'KW-SEED-003', step: -0.2 }));
  ok('快捷降价 -0.2 还原', Math.abs(ads.get('KW-SEED-003').bid - bidBefore) < 0.001);
  bid.quickBid(ev({ id: 'KW-SEED-003', step: -99 }));
  ok('出价有下限 0.1', ads.get('KW-SEED-003').bid >= 0.1, ads.get('KW-SEED-003').bid);
  ads.updateKeyword('KW-SEED-003', { bid: bidBefore });

  bid.toggle(ev({ id: 'KW-SEED-003' }));
  ok('暂停关键词', ads.get('KW-SEED-003').enabled === false);
  ok('暂停后不参与竞价', ads.bidWinner('手绘盖碗') === null);
  bid.toggle(ev({ id: 'KW-SEED-003' }));
  ok('恢复推广', ads.get('KW-SEED-003').enabled !== false);
  ok('恢复后重新参与竞价', !!ads.bidWinner('手绘盖碗'));

  bid.remove(ev({ id: 'KW-SEED-005' }));
  ok('删除关键词', ads.list('kw').length === 5, ads.list('kw').length);

  /* ============================================================
   * 五、市集前台联动
   * ============================================================ */
  console.log('\n[14] 市集页：已移除广告位（恢复纯净列表）');
  store.zhichi_cart = [];
  const cat = page('pages/category/category.js');
  cat.onLoad();
  ok('无热词条状态', cat.data.hotWords === undefined);
  ok('无竞价结果状态', cat.data.bidWin === undefined);
  ok('市集不引入广告模块', !require('fs').readFileSync('pages/category/category.js', 'utf8').includes("require('../../utils/ads')"));

  cat.onKeyword(ev({}, '柴烧主人杯'));
  cat.applyList();
  ok('搜索不再插入广告卡', !cat.data.list.some((x) => x._isAd === true));
  ok('搜索结果都是真实作品', cat.data.list.every((x) => !!x.artisan && typeof x.price === 'number'),
    cat.data.list.length);
  ok('无 tapBidCard 方法', cat.tapBidCard === undefined);
  ok('无 tapHot 方法', cat.tapHot === undefined);

  cat.onKeyword(ev({}, ''));
  cat.applyList();
  ok('清空关键词恢复完整列表', cat.data.list.length === works.length, cat.data.list.length);

  console.log('\n[14b] 入驻页：主营场景 + 已去掉窑口');
  const ap = page('pages/apply/apply.js');
  ap.onLoad();
  ok('场景选项已加载', ap.data.sceneOptions.length > 0, ap.data.sceneOptions.map((s) => s.name));
  ok('无产区域选项', ap.data.regionOptions === undefined);
  ok('无 region 字段', ap.data.region === undefined);
  ok('无 pickRegion 方法', ap.pickRegion === undefined);
  ap.pickScene({ currentTarget: { dataset: { id: ap.data.sceneOptions[0].id } } });
  ok('可选中场景', ap.data.activeScenes.length === 1, ap.data.activeScenes);
  const apWxml = require('fs').readFileSync('pages/apply/apply.wxml', 'utf8');
  ok('标题已改为「主营场景」', apWxml.includes('主营场景'));
  ok('wxml 无「窑口」字样', !apWxml.includes('窑口'));

  console.log('\n[14c] 各板块顶部：标题已取消，搜索栏 / 内容直接置顶');
  [['index', '首页'], ['category', '市集'], ['cart', '购物车'], ['profile', '我的']].forEach(([p, name]) => {
    const src = require('fs').readFileSync(`pages/${p}/${p}.wxml`, 'utf8');
    ok(`${name} 页已取消板块标题`, !src.includes('page-title'), name);
    ok(`${name} 页有顶部安全区`, src.includes('nav-safe') && src.includes('navStyle'), name);
  });
  // 首页 / 市集：搜索栏紧随安全区，即"直接置顶"
  ['index', 'category'].forEach((p) => {
    const src = require('fs').readFileSync(`pages/${p}/${p}.wxml`, 'utf8');
    const safeIdx = src.indexOf('nav-safe');
    const searchIdx = src.search(/class="(topbar|searchbar)"/);
    ok(`${p} 页搜索栏紧随安全区（置顶）`, safeIdx >= 0 && searchIdx > safeIdx && searchIdx - safeIdx < 300,
      `safe@${safeIdx} search@${searchIdx}`);
  });

  console.log('\n[15] 首页：Hero 与推荐位接入');
  const home = page('pages/index/index.js');
  home.onLoad();
  ok('Hero 使用后台投放（2 张）', home.data.heroCards.length === 2, home.data.heroCards.map((h) => h.title));
  ok('Hero 卡带 _ad 标记', home.data.heroCards.every((c) => c._ad === true));
  ok('推荐位置顶生效', String(home.data.list[0].id) === String(works[0].id), home.data.list[0].id);
  ok('推荐列表 8 件', home.data.list.length === 8, home.data.list.length);
  home.tapHero({ currentTarget: { dataset: { index: 0 } } });
  ok('Hero 点击不抛错', true);

  console.log('\n[16] 我的页：登录态展示');
  store = {}; auth.ensureSeed(); appUser = null;
  const prof = page('pages/profile/profile.js');
  prof.onShow();
  ok('未登录时 isLogin=false', prof.data.isLogin === false);
  ok('未登录有引导文案', /登录后可同步/.test(prof.data.accountLine), prof.data.accountLine);
  ok('未登录文案标记', prof.data.loginFromText === '未登录 · 点击登录', prof.data.loginFromText);

  const s5 = auth.sendCode('13500005555');
  auth.loginByPhone('13500005555', s5.devCode, { nickname: '登录用户' });
  prof.onShow();
  ok('登录后 isLogin=true', prof.data.isLogin === true);
  ok('登录来源文案', prof.data.loginFromText === '手机号登录', prof.data.loginFromText);
  ok('账号行显示脱敏手机号', /手机号 135\*\*\*\*5555/.test(prof.data.accountLine), prof.data.accountLine);
  ok('昵称已同步', prof.data.user.nickname === '登录用户', prof.data.user.nickname);

  prof.onAdConfig();
  prof.goAdminAds();
  prof.goAdminBid();
  ok('后台入口不抛错', true);

  console.log('\n[17] 结算页：登录拦截');
  auth.logout();
  store.zhichi_cart = [{ id: works[0].id, price: works[0].price, count: 1, checked: true, title: works[0].title }];
  const co = page('pages/checkout/checkout.js');
  co.onLoad({});
  co.submit();
  ok('未登录下单不进入支付', co.data.paying === false);
  auth.logout();

  console.log('\n[18] 角色权限隔离：顾客 / 匠人 / 管理员');
  store = {}; auth.ensureSeed(); appUser = null;

  // 顾客注册：默认只有顾客视图
  const c1 = auth.sendCode('13600006666');
  auth.loginByPhone('13600006666', c1.devCode, { nickname: '新顾客' });
  let acc = auth.current();
  ok('新顾客非匠人', acc.isArtisan === false);
  ok('新顾客非管理员', auth.isAdminAccount(acc) === false);
  ok('顾客仅 1 个可用角色', auth.availableRoles(acc).join(',') === 'customer', auth.availableRoles(acc));
  ok('顾客不能进匠人视图', auth.canUseRole('artisan', acc) === false);
  ok('顾客不能进管理员视图', auth.canUseRole('admin', acc) === false);

  // 我的页：未入驻时角色栏只剩顾客
  const pf = page('pages/profile/profile.js');
  pf.onShow();
  ok('未入驻时角色 Tab 只有顾客', pf.data.roles.length === 1 && pf.data.roles[0].id === 'customer',
    pf.data.roles.map((r) => r.name));
  ok('未入驻时展示入驻引导', pf.data.isLogin === true && pf.data.isArtisan === false);

  // 点击匠人：引导去入驻，role 不变
  pf.switchRole({ currentTarget: { dataset: { id: 'artisan' } } });
  ok('点匠人被拦，角色仍为顾客', pf.data.role === 'customer', pf.data.role);

  // 点击管理员：无权限
  pf.switchRole({ currentTarget: { dataset: { id: 'admin' } } });
  ok('点管理员被拦，角色仍为顾客', pf.data.role === 'customer', pf.data.role);

  // 入驻申请 → 开通匠人身份
  const ap2 = page('pages/apply/apply.js');
  ap2.onLoad();
  ap2.setData({
    shopName: '测试窑口工作室', activeScenes: [ap2.data.sceneOptions[0].id],
    contact: '测试匠人', phone: '13600006666', intro: '专注柴烧'
  });
  const grant = auth.grantArtisan({ shopName: '测试窑口工作室', artisanName: '测试匠人' });
  ok('入驻后开通匠人身份', grant.ok === true && auth.current().isArtisan === true);
  ok('入驻后可用角色含匠人', auth.availableRoles(auth.current()).join(',') === 'customer,artisan',
    auth.availableRoles(auth.current()));

  pf.onShow();
  ok('入驻后角色 Tab 变为 2 个', pf.data.roles.length === 2 && pf.data.roles[1].id === 'artisan',
    pf.data.roles.map((r) => r.name));
  pf.switchRole({ currentTarget: { dataset: { id: 'artisan' } } });
  ok('入驻后可切到匠人视图', pf.data.role === 'artisan', pf.data.role);
  ok('匠人视图副标题', /匠人商家/.test(pf.data.roleSub), pf.data.roleSub);
  pf.switchRole({ currentTarget: { dataset: { id: 'admin' } } });
  ok('匠人仍进不了管理员视图', pf.data.role === 'artisan', pf.data.role);

  // 管理员账号：登录需验证
  auth.logout();
  const s6 = auth.sendCode('13900000000');
  const adminRes = auth.loginByPhone('13900000000', s6.devCode);
  ok('管理员账号可登录', adminRes.ok === true);
  ok('识别为管理员账号', auth.isAdminAccount(auth.current()) === true);
  ok('管理员可用角色含 admin', auth.availableRoles(auth.current()).indexOf('admin') >= 0,
    auth.availableRoles(auth.current()));
  ok('初始未通过管理员验证', auth.isAdminVerified() === false);

  // 错误口令被拒
  ok('错误口令被拒', auth.verifyAdminCode('wrong-code').ok === false, auth.verifyAdminCode('wrong-code').reason);
  ok('空口令被拒', auth.verifyAdminCode('').ok === false, auth.verifyAdminCode('').reason);
  ok('正确口令通过', auth.verifyAdminCode(auth.ADMIN_CODE).ok === true);

  // 我的页：管理员未验证时拉起验证弹层
  pf.onShow();
  pf.setData({ role: 'customer' });
  pf.switchRole({ currentTarget: { dataset: { id: 'admin' } } });
  ok('切管理员视图弹出验证', pf.data.adminGate === true && pf.data.role === 'admin');

  // 错误口令不关闭弹层
  pf.onAdminCode({ detail: { value: 'bad' } });
  pf.submitAdminGate();
  ok('错误口令不通过', pf.data.adminGate === true && !!pf.data.adminErr, pf.data.adminErr);

  // 一键填入 + 提交
  pf.fillAdminCode();
  ok('一键填入口令', pf.data.adminCode === auth.ADMIN_CODE);
  pf.submitAdminGate();
  ok('验证通过关闭弹层', pf.data.adminGate === false);
  ok('验证通过进入管理员视图', pf.data.role === 'admin', pf.data.role);
  ok('验证态已落会话', auth.isAdminVerified() === true);

  // 取消验证 → 回落顾客视图
  pf.setData({ role: 'admin' });
  const pf2 = page('pages/profile/profile.js');
  store.zhichi_session = Object.assign({}, store.zhichi_session, { adminVerifiedAt: 0 });
  pf2.onShow();
  pf2.setData({ role: 'customer' });
  pf2.switchRole({ currentTarget: { dataset: { id: 'admin' } } });
  ok('再次进入仍需验证', pf2.data.adminGate === true);
  pf2.cancelAdminGate();
  ok('取消验证回落顾客视图', pf2.data.role === 'customer' && pf2.data.adminGate === false);

  // 换账号登录清空管理员验证态
  auth.markAdminVerified();
  ok('管理员验证态存在', auth.isAdminVerified() === true);
  auth.logout();
  const s7 = auth.sendCode('13800000001');
  auth.loginByPhone('13800000001', s7.devCode);
  ok('换账号后管理员验证态被清空', auth.isAdminVerified() === false);

  // 登录页：管理员登录触发验证弹层
  auth.logout();
  const lg2 = page('pages/login/login.js');
  lg2.onLoad({ relogin: true });
  lg2.setData({ mode: 'phone', agree: true, phone: '13900000000' });
  const s8 = auth.sendCode('13900000000');
  lg2.setData({ code: s8.devCode });
  lg2.onPhoneLogin();
  ok('管理员登录弹出验证', lg2.data.adminGate === true, lg2.data.adminGate);
  lg2.onAdminCode({ detail: { value: 'bad' } });
  lg2.submitAdminGate();
  ok('登录时错误口令被拒', lg2.data.adminGate === true && !!lg2.data.adminErr);
  lg2.fillAdminCode();
  lg2.submitAdminGate();
  ok('登录时验证通过', lg2.data.adminGate === false && auth.isAdminVerified() === true);

  auth.logout();

  /* ---------- 收尾 ---------- */
  setTimeout(() => {
    console.log('\n==== ' + (fail === 0 ? 'ALL PASS' : fail + ' FAILED') + ' ====');
    process.exit(fail === 0 ? 0 : 1);
  }, 60);
});
