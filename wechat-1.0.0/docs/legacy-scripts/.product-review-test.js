// .product-review-test.js — P3-B 平台商品审核前端逻辑测试（Node 单测，不连后端）
//
// 覆盖（与验收重点一一对应）：
//   1. 接口契约：只打 /admin/products 三条路径，参数名/分页字段/决策体与 A 线一致；
//   2. 不假装：本地数据源读与写一律拒绝，零请求、零假数据；
//   3. 驳回校验：原因必填、trim、≤512 字；通过不强制原因；
//   4. 重复操作防护：非 pending 预检拦截；同作品并发第二次直接拒绝，只发一次请求；
//   5. 错误映射：40302 / 40901 / 50100 / 40401 / 超时各自可读，失败不显示成功；
//   6. 展示字段：封面兜底、媒体概要、图集去重、视频时长、审核流转文案；
//   7. 页面状态：加载/空/失败/重试、分页追加、筛选重置、驳回面板校验、结果态、按钮锁。
//
// 真实后端行为由 A 线接口与后续联调验证；本脚本只保证前端这半边"不该假装的绝不假装"。

const path = require('path');
const { bootstrap } = require('./test-shim');

const ROOT = process.cwd();
const { instantiate, pages, log } = bootstrap({ capture: true });

const env = require(path.join(ROOT, 'config/env'));
env.setApiBase('http://api.test/api/v1');
env.setDataSource('remote');

const service = require(path.join(ROOT, 'services/productReview.service'));
const repo = require(path.join(ROOT, 'repositories/productReview.repository'));

/* ============================================================
 * 请求桩件：记录 URL / method / body，按 responder 返回
 * ============================================================ */
let calls = [];
let responder = null;

global.wx.request = (o) => {
  const req = { url: o.url, method: o.method, data: o.data };
  calls.push(req);
  const r = responder ? responder(req) : { status: 200, body: { code: 0, message: 'ok', data: {} } };
  const delay = r && r.delay ? r.delay : 0;
  setTimeout(() => {
    if (r && r.fail) { o.fail({ errMsg: r.fail }); return; }
    o.success({ statusCode: (r && r.status) || 200, data: r && r.body });
  }, delay);
};

function reset(nextResponder) {
  calls = [];
  responder = nextResponder || null;
}

const tick = (ms) => new Promise((r) => setTimeout(r, ms || 10));

/* ============================================================
 * 断言收集
 * ============================================================ */
let pass = 0;
let fail = 0;
const failures = [];

function ok(cond, name, info) {
  if (cond) { pass += 1; console.log('  \u2713 ' + name + (info ? '  ' + info : '')); }
  else { fail += 1; failures.push(name + (info ? '  ' + info : '')); console.log('  \u2717 ' + name + (info ? '  ' + info : '')); }
}

async function rejects(promise, name, expectCode) {
  try {
    await promise;
    ok(false, name, '期望 reject，实际 resolve');
  } catch (e) {
    const codeOk = expectCode == null || String(e && e.code) === String(expectCode);
    ok(codeOk, name, 'reject: ' + (e && (e.code || e.message)) + (codeOk ? '' : '（期望 code=' + expectCode + '）'));
  }
}

/* ============================================================
 * 后端 VO 样例（字段名逐字取自 ProductManageVO）
 * ============================================================ */
function vo(over) {
  return Object.assign({
    id: 1026,
    productNo: 'P20261113001',
    shopId: 3,
    sid: 'S000021',
    shopName: '天青工作室',
    title: '天青釉茶盏',
    description: '手作天青釉，口径 9cm。',
    price: 368,
    originalPrice: 428,
    scene: 'tea', sceneName: '茶席',
    craft: 'glaze', craftName: '釉色', craftSub: '汝窑天青',
    region: 'jingdezhen', regionName: '景德镇',
    stockMode: 'spot', inventory: 5, salesCount: 0,
    sizeNote: '口径 9cm',
    status: 'pending', statusText: '待审核',
    rejectReason: '',
    submittedAt: '2026-11-13 10:20',
    hue: ['#B06550', '#7A4A3A'],
    cover: 'http://cdn/c.jpg', coverKey: 'products/1/c.jpg',
    gallery: ['http://cdn/c.jpg', 'http://cdn/g1.jpg'],
    galleryKeys: ['products/1/c.jpg', 'products/1/g1.jpg'],
    introImgs: ['http://cdn/i1.jpg'], introKeys: ['products/1/i1.jpg'],
    video: {
      key: 'v1', url: 'http://cdn/v.mp4',
      posterKey: 'p1', posterUrl: 'http://cdn/p.jpg',
      durationSeconds: 75, duration: '01:15'
    },
    videoKey: 'v1',
    vessels: ['茶盏'], tags: ['手作'],
    spec: { '容量': '120ml' },
    material: { body: '高岭土', firing: '还原焰', surface: '天青', pigment: '玛瑙' },
    publishedAt: '',
    createdAt: '2026-11-12 09:00',
    updatedAt: '2026-11-13 10:20',
    auditLogs: [
      { actorUserId: '3', fromStatus: 'draft', toStatus: 'pending', note: '提交平台审核', createdAt: '2026-11-13 10:20' }
    ]
  }, over || {});
}

/* ============================================================
 * 1. 接口契约
 * ============================================================ */
async function testContract() {
  console.log('\n[1] 接口契约（路径 / 参数 / 响应解包）');

  reset(() => ({ status: 200, body: { code: 0, message: 'ok', data: { list: [vo()], total: 1, page: 1, pageSize: 20 } } }));
  const r = await service.list({ status: 'pending', keyword: '青瓷', page: 1, pageSize: 20 });

  ok(calls.length === 1, '列表只发一次请求');
  const url = calls[0].url;
  ok(calls[0].method === 'GET', '列表用 GET');
  ok(url.indexOf('/api/v1/admin/products?') >= 0, '路径为 /api/v1/admin/products', url);
  ok(/status=pending/.test(url), '携带 status');
  ok(/keyword=%E9%9D%92%E7%93%B7/.test(url), 'keyword 已编码');
  ok(/page=1/.test(url) && /page_size=20/.test(url), '分页参数为 page / page_size');
  ok(r.list.length === 1 && r.total === 1 && r.list[0].canAudit === true, '响应解包为 {list,total,page,pageSize}');

  reset(() => ({ status: 200, body: { code: 0, data: { list: [], total: 0, page: 1, pageSize: 20 } } }));
  await service.list({ status: 'all' });
  ok(calls[0].url.indexOf('status=') < 0, 'status=all 不传参（后端只认白名单，传 all 会 400）');

  reset(() => ({ status: 200, body: { code: 0, data: vo() } }));
  const d = await service.detail(1026);
  ok(calls[0].method === 'GET' && /\/api\/v1\/admin\/products\/1026$/.test(calls[0].url), '详情路径 /admin/products/{id}');
  ok(d.imgs.length === 2, '封面与画廊去重（后端可能把封面也放进 gallery）', 'imgs=' + d.imgs.length);
  ok(d.video && d.video.durationText === '01:15', '视频时长优先用后端 duration');
  ok(d.auditLogs[0].flowText === '草稿 → 待审核', '审核流转文案由状态码翻译');

  reset(() => ({ status: 200, body: { code: 0, data: vo({ status: 'on_sale', statusText: '在售' }) } }));
  const approved = await service.approve(1026, '', 'pending');
  ok(calls[0].method === 'POST' && /\/admin\/products\/1026\/audit$/.test(calls[0].url), '审核路径 /admin/products/{id}/audit');
  ok(calls[0].data.decision === 'approve' && !('note' in calls[0].data), '通过：decision=approve，空备注不传 note');
  ok(approved.canAudit === false && approved.statusText === '在售', '通过后状态为在售且不可再审');

  reset(() => ({ status: 200, body: { code: 0, data: vo({ status: 'rejected', statusText: '已驳回' }) } }));
  await service.reject(1026, '  主图色差过大  ', 'pending');
  ok(calls[0].data.decision === 'reject' && calls[0].data.note === '主图色差过大', '驳回：原因 trim 后随 decision 提交');

  const arr = repo.normalizePage([{ id: 1 }], 2, 10);
  ok(arr.total === 1 && arr.page === 2, 'normalizePage 兼容数组');
  const items = repo.normalizePage({ items: [{ id: 1 }], total: 9 }, 1, 20);
  ok(items.list.length === 1 && items.total === 9, 'normalizePage 兼容 items/total');
}

/* ============================================================
 * 2. 待审角标
 * ============================================================ */
async function testPendingCount() {
  console.log('\n[2] 待审角标');

  env.setDataSource('remote');
  reset(() => ({ status: 200, body: { code: 0, data: { list: [], total: 7, page: 1, pageSize: 1 } } }));
  const n = await service.pendingCount();
  ok(n === 7, '角标取队列 total');
  ok(/status=pending/.test(calls[0].url) && /page_size=1/.test(calls[0].url), '只取 1 条，不拉整页');

  env.setDataSource('local');
  reset();
  ok((await service.pendingCount()) === null, '本地数据源角标返回 null（不伪造数字）');
  ok(calls.length === 0, '本地角标零请求');
  env.setDataSource('remote');

  reset(() => ({ status: 403, body: { code: 40301, message: 'forbidden' } }));
  ok((await service.pendingCount()) === null, '无权限时返回 null 且不抛错');
}

/* ============================================================
 * 3. 本地数据源：不假装
 * ============================================================ */
async function testLocalHonesty() {
  console.log('\n[3] 本地数据源不假装');

  env.setDataSource('local');
  reset();

  await rejects(service.list({ status: 'pending' }), 'local 列表拒绝（UNSUPPORTED_LOCAL）', repo.UNSUPPORTED_LOCAL);
  await rejects(service.detail(1026), 'local 详情拒绝', repo.UNSUPPORTED_LOCAL);
  await rejects(service.approve(1026, '', 'pending'), 'local 通过拒绝', repo.UNSUPPORTED_LOCAL);
  await rejects(service.reject(1026, '色差', 'pending'), 'local 驳回拒绝', repo.UNSUPPORTED_LOCAL);
  await rejects(repo.local.list(), 'local 仓储读拒绝', repo.UNSUPPORTED_LOCAL);

  ok(calls.length === 0, '本地数据源下零请求、零假数据');

  env.setDataSource('remote');
}

/* ============================================================
 * 3. 驳回原因校验
 * ============================================================ */
async function testRejectValidation() {
  console.log('\n[4] 驳回原因校验');

  ok(service.validateReject('') !== '', '空原因被拦截');
  ok(service.validateReject('   ') !== '', '纯空白原因被拦截');
  ok(service.validateReject('主图色差') === '', '正常原因通过');
  ok(service.validateReject('x'.repeat(service.REJECT_REASON_MAX)) === '', '512 字边界通过');
  ok(service.validateReject('x'.repeat(service.REJECT_REASON_MAX + 1)) !== '', '513 字被拦截');

  env.setDataSource('remote');
  reset(() => ({ status: 200, body: { code: 0, data: vo() } }));
  await rejects(service.reject(1026, '   ', 'pending'), 'service 层再拦一次空原因', 'INVALID_PARAM');
  await rejects(service.reject(1026, 'x'.repeat(513), 'pending'), 'service 层拦超长原因', 'INVALID_PARAM');
  ok(calls.length === 0, '校验失败不发请求');

  await rejects(service.decide(1026, 'unknown', '', 'pending'), '未知决策被拒绝', 'INVALID_PARAM');
}

/* ============================================================
 * 4. 状态预检 + 重复操作
 * ============================================================ */
async function testDuplicateGuard() {
  console.log('\n[5] 状态预检与重复操作');

  reset(() => ({ status: 200, body: { code: 0, data: vo() } }));
  await rejects(service.approve(1026, '', 'on_sale'), '非 pending 预检直接拒绝', 40901);
  ok(calls.length === 0, '非 pending 不发请求');

  reset(() => ({ status: 200, body: { code: 0, data: vo({ status: 'on_sale', statusText: '在售' }) }, delay: 40 }));
  const first = service.approve(1026, '', 'pending');
  await tick(5);
  await rejects(service.approve(1026, '', 'pending'), '同作品并发第二次被拒绝', 'DUPLICATE_ACTION');
  await first;
  ok(calls.length === 1, '并发重复只发一次请求', 'calls=' + calls.length);
  ok(service.busy(1026) === false, '请求结束后释放在途标记');
}

/* ============================================================
 * 5. 错误映射
 * ============================================================ */
async function testErrors() {
  console.log('\n[6] 错误映射');

  reset(() => ({ status: 200, body: { code: 40302, message: 'step-up required' } }));
  await rejects(service.detail(1026), '40302 可识别', 40302);

  reset(() => ({ status: 409, body: { code: 40901, message: 'only pending' } }));
  try { await service.approve(1026, '', 'pending'); ok(false, '409 应 reject'); }
  catch (e) { ok(e.message.indexOf('状态已变化') >= 0, '409 → 状态已变化提示', e.message); }

  reset(() => ({ status: 501, body: { code: 50100, message: 'not implemented' } }));
  try { await service.detail(1026); ok(false, '501 应 reject'); }
  catch (e) { ok(e.message.indexOf('尚未就绪') >= 0, '501 → 接口未就绪，不伪装成功', e.message); }

  reset(() => ({ status: 404, body: { code: 40401, message: 'not found' } }));
  try { await service.detail(1026); ok(false, '404 应 reject'); }
  catch (e) { ok(e.message.indexOf('不存在') >= 0, '404 → 作品不存在', e.message); }

  reset(() => ({ fail: 'request:fail timeout' }));
  try { await service.detail(1026); ok(false, '超时应 reject'); }
  catch (e) { ok(e.message.indexOf('超时') >= 0 && e.offline === undefined, '超时 → 可读文案（不回退本地）', e.message); }
}

/* ============================================================
 * 6. 展示字段
 * ============================================================ */
function testDecorate() {
  console.log('\n[7] 展示字段');

  const row = service.decorate({
    id: 1, title: '杯', status: 'rejected', rejectReason: '色差',
    price: null, stockMode: 'custom', gallery: ['http://cdn/g.jpg']
  });
  ok(row.cover === 'http://cdn/g.jpg', '无封面时用画廊第一张兜底');
  ok(row.priceText === '-' && row.stockText === '定制', '价格/库存兜底文案');
  ok(row.canAudit === false && row.rejectText === '色差', '驳回件不可审且展示原因');
  ok(row.mediaSummary.indexOf('图片 1') >= 0, '媒体概要按去重后张数计', row.mediaSummary);
  const two = service.decorate({ cover: 'a', gallery: ['a', 'b'] });
  ok(two.mediaSummary.indexOf('图片 2') >= 0, '封面与画廊重复时不重复计数', two.mediaSummary);

  const d = service.decorateDetail(vo());
  ok(d.infoRows.length >= 10, '资料行预计算（WXML 不做逻辑）', 'rows=' + d.infoRows.length);
  ok(d.materialRows.length === 4, '材质四行齐全');
  ok(d.hasAuditLogs === true, '有流转历史');

  const noLog = service.decorateDetail(vo({ auditLogs: null, video: { key: '', url: '', posterKey: '', posterUrl: '', durationSeconds: 0, duration: '' } }));
  ok(noLog.hasAuditLogs === false && noLog.video === null, '无历史/无视频时降级正常');
}

/* ============================================================
 * 7. 列表页
 * ============================================================ */
function findCfg(predicate) {
  return pages.slice().reverse().find(predicate);
}

async function testListPage() {
  console.log('\n[8] 审核队列页');

  require(path.join(ROOT, 'pages/admin-products/admin-products.js'));
  const cfg = findCfg((p) => p && p.data && p.data.emptyTitle);
  ok(!!cfg, '页面配置可加载');
  if (!cfg) return;

  const inst = instantiate(cfg);
  let lastQuery = null;

  service.list = async (q) => {
    lastQuery = q;
    return { list: [service.decorate(vo())], total: 3, page: 1, pageSize: 20 };
  };

  await inst.load();
  ok(inst.data.loading === false && inst.data.list.length === 1, '加载成功写入列表');
  ok(inst.data.total === 3 && inst.data.hasMore === true, 'total / hasMore 正确');
  ok(lastQuery.status === 'pending', '默认只拉待审核');

  // 分页追加
  service.list = async (q) => ({ list: [service.decorate(vo({ id: 1027 }))], total: 3, page: q.page, pageSize: 20 });
  inst.loadMore();
  await tick(20);
  ok(inst.data.list.length === 2 && inst.data.page === 2, '加载更多为追加而非覆盖');

  // 失败态
  service.list = async () => { throw new Error('队列加载失败'); };
  await inst.load();
  ok(inst.data.errorText === '队列加载失败', '失败写入 errorText');
  ok(inst.data.list.length === 0, '失败不保留旧数据冒充成功');

  // 空态文案
  service.list = async () => ({ list: [], total: 0, page: 1, pageSize: 20 });
  inst.setData({ keyword: '青瓷' });
  await inst.load();
  ok(inst.data.emptyTitle === '没有匹配的作品', '有关键词时空态文案区分');

  // 切换筛选重置分页
  let switched = null;
  service.list = async (q) => { switched = q; return { list: [], total: 0, page: 1, pageSize: 20 }; };
  inst.setData({ status: 'pending', page: 2 });
  inst.switchStatus({ currentTarget: { dataset: { key: 'rejected' } } });
  await tick(20);
  ok(inst.data.status === 'rejected' && switched.status === 'rejected' && switched.page === 1,
    '切换筛选回到第 1 页');
}

/* ============================================================
 * 8. 详情 / 审核页
 * ============================================================ */
async function testReviewPage() {
  console.log('\n[9] 审核详情页');

  require(path.join(ROOT, 'pages/admin-product-review/admin-product-review.js'));
  const cfg = findCfg((p) => p && p.data && 'rejectOpen' in p.data);
  ok(!!cfg, '页面配置可加载');
  if (!cfg) return;

  const inst = instantiate(cfg);
  inst.onLoad({ id: '1026' });

  service.detail = async () => service.decorateDetail(vo());
  await inst.onShow();
  ok(inst.data.detail && inst.data.detail.canAudit === true, '详情加载后允许审核');
  ok(inst.data.id === '1026', '作品编号透传');

  // 失败态
  const bad = instantiate(cfg);
  bad.onLoad({ id: '1026' });
  service.detail = async () => { throw new Error('作品不存在'); };
  await bad.onShow();
  ok(bad.data.errorText === '作品不存在' && bad.data.detail === null, '详情失败态不展示伪造资料');

  // 驳回面板：空原因拦截
  service.detail = async () => service.decorateDetail(vo());
  await inst.load();
  inst.openReject();
  ok(inst.data.rejectOpen === true, '打开驳回面板');
  let rejectCalled = false;
  const originReject = service.reject;
  service.reject = async () => { rejectCalled = true; return service.decorateDetail(vo()); };
  inst.setData({ rejectReason: '   ' });
  inst.confirmReject();
  ok(inst.data.rejectError.length > 0, '空原因就地报错');
  ok(rejectCalled === false, '空原因不发请求');

  // 快捷原因追加
  inst.pickQuickReason({ currentTarget: { dataset: { text: '主图色差' } } });
  ok(inst.data.rejectReason.indexOf('主图色差') >= 0 && inst.data.reasonLen > 0, '快捷原因写入并计数');

  // 驳回成功 → 结果态
  service.reject = async (id, note) => {
    ok(note === '主图色差', '驳回原因原样提交');
    return service.decorateDetail(vo({ status: 'rejected', statusText: '已驳回', rejectReason: note }));
  };
  await inst.doAudit('reject', '主图色差');
  ok(inst.data.result && inst.data.result.decision === 'reject', '驳回后展示结果');
  ok(inst.data.detail.canAudit === false && inst.data.rejectOpen === false, '结果态关闭面板且不可再审');

  // 通过成功 → 结果态
  service.detail = async () => service.decorateDetail(vo());
  await inst.load();
  service.approve = async () => service.decorateDetail(vo({ status: 'on_sale', statusText: '在售' }));
  await inst.doAudit('approve', '');
  ok(inst.data.result && inst.data.result.title.indexOf('通过') >= 0, '通过后展示结果');
  ok(inst.data.detail.statusText === '在售', '结果态状态为在售');

  // 非 pending：动作被拦截
  inst.setData({ detail: service.decorateDetail(vo({ status: 'on_sale', statusText: '在售' })), result: null });
  let approveCalled = false;
  service.approve = async () => { approveCalled = true; return service.decorateDetail(vo()); };
  await inst.doAudit('approve', '');
  ok(approveCalled === false, '非待审不发审核请求');

  // 提交中重复点击：不再发请求
  inst.setData({ detail: service.decorateDetail(vo()), submitting: true });
  let second = false;
  service.approve = async () => { second = true; return service.decorateDetail(vo()); };
  await inst.doAudit('approve', '');
  ok(second === false, 'submitting 期间重复点击被忽略');

  service.reject = originReject;
}

/* ============================================================
 * 主流程
 * ============================================================ */
async function main() {
  console.log('\n== P3-B 平台商品审核前端逻辑测试 ==');
  await testContract();
  await testPendingCount();
  await testLocalHonesty();
  await testRejectValidation();
  await testDuplicateGuard();
  await testErrors();
  testDecorate();
  await testListPage();
  await testReviewPage();

  console.log(`\n== 合计 ${pass + fail} 项：PASS ${pass} / FAIL ${fail} ==`);
  if (failures.length) {
    console.log('失败项：');
    failures.forEach((f) => console.log('  · ' + f));
    process.exit(1);
  }
  process.exit(0);
}

main().catch((e) => {
  console.error('测试执行异常：', e && (e.stack || e.message || e));
  process.exit(1);
});
