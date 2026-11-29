// .w6-1-user-writes-test.js — W6-1 两条用户侧接线的前端逻辑测试（Node 单测，不连后端）
//
// 覆盖：
//   1. POST /shops/applications/{no}/withdraw：repository 路径/方法/URL 编码、service 归一化、
//      失败不抛、本地数据源明确不可用；
//   2. 服务层 applyStatus 把远端「我的申请」数组归一成页面要的形状，pending → canWithdraw；
//   3. apply 页撤回按钮：二次确认 → 真实接口 → 回到表单态；
//   4. DELETE /media/{objectKey}：repository 路径、非法 key 拦截、service best-effort；
//   5. publish 页移除素材时只清理「本次会话上传且未被引用」的 key，历史素材绝不被误删。
//
// 运行：node .w6-1-user-writes-test.js

// 离线脚本专用：本文件只校验仓储/服务的契约形状，跑在 Node 里，不进入小程序运行链路。
// 运行链路没有这个开关（core/mock.js 会直接抛 MOCK_DISABLED），所以假数据不会漏到线上。
globalThis.__ZHICHI_ALLOW_MOCK__ = true;

const path = require('path');
const { bootstrap } = require('./test-shim');

const { ROOT, instantiate, pages, log } = bootstrap({ capture: true });
const env = require(path.join(ROOT, 'config/env'));
const http = require(path.join(ROOT, 'core/http'));

let pass = 0;
let fail = 0;
const failures = [];
function ok(cond, name, info) {
  if (cond) { pass += 1; console.log('  \u2713 ' + name + (info ? '  ' + info : '')); }
  else { fail += 1; failures.push(name + (info ? '  ' + info : '')); console.log('  \u2717 ' + name + (info ? '  ' + info : '')); }
}
const tick = () => new Promise((r) => setTimeout(r, 10));

/* ---------------- 请求桩件 ---------------- */
const calls = [];
let postImpl = async () => ({ applyNo: 'SQ-W6-1', status: 'withdrawn' });
let getImpl = async () => ([]);
let delImpl = async () => ({ objectKey: 'users/117/202611/a.png', deleted: true });

http.post = (p, b) => { calls.push({ m: 'POST', p, b }); return Promise.resolve(postImpl(p, b)); };
http.get = (p, q) => { calls.push({ m: 'GET', p, q }); return Promise.resolve(getImpl(p, q)); };
http.del = (p, d) => { calls.push({ m: 'DELETE', p, d }); return Promise.resolve(delImpl(p, d)); };

// 数据源恒为真实后端（切换机制已移除），无需再声明 remote。

const accountRepo = require(path.join(ROOT, 'repositories/account.repository'));
const accountService = require(path.join(ROOT, 'services/account.service'));
const productRepo = require(path.join(ROOT, 'repositories/productAdmin.repository'));
const productService = require(path.join(ROOT, 'services/productAdmin.service'));

async function main() {
  console.log('\n[1] 入驻撤回 · repository');
  calls.length = 0;
  const vo = await accountRepo.remote.withdrawShopApply('SQ102169180739993601');
  ok(calls.length === 1 && calls[0].m === 'POST', '发出一条 POST', JSON.stringify(calls[0]));
  ok(calls[0].p === '/shops/applications/SQ102169180739993601/withdraw', '路径带申请编号 + /withdraw', calls[0].p);
  ok(vo && vo.status === 'withdrawn', '返回服务端 VO', JSON.stringify(vo));

  calls.length = 0;
  await accountRepo.remote.withdrawShopApply('SQ 1/2');
  ok(calls[0].p === '/shops/applications/SQ%201%2F2/withdraw', '编号做 URL 编码，不破坏路径', calls[0].p);

  console.log('\n[2] 入驻撤回 · service 与本地数据源');
  calls.length = 0;
  const good = await accountService.withdrawShopApply('SQ-W6-1');
  ok(good.ok === true && good.applyNo === 'SQ-W6-1', '成功返回 { ok:true, applyNo }', JSON.stringify(good));
  const empty = await accountService.withdrawShopApply('');
  ok(empty.ok === false && !!empty.reason, '空编号不发请求并给出原因', JSON.stringify(empty));

  postImpl = async () => { throw new Error('当前状态不允许该操作'); };
  const bad = await accountService.withdrawShopApply('SQ-W6-1');
  ok(bad.ok === false && bad.reason === '当前状态不允许该操作', '服务端拒绝时不抛错、原因可读', JSON.stringify(bad));
  postImpl = async () => ({ applyNo: 'SQ-W6-1', status: 'withdrawn' });

  const local = await accountRepo.local.withdrawShopApply('SQ-W6-1');
  ok(local.ok === false && local.unavailable === true, '本地数据源明确不可用，不假装成功', JSON.stringify(local));

  console.log('\n[3] applyStatus 归一化（远端返回数组）');
  getImpl = async () => ([
    { applyNo: 'SQ-OLD', status: 'withdrawn' },
    { applyNo: 'SQ-PENDING', status: 'pending', shopName: '验收窑口' }
  ]);
  const st = await accountService.applyStatus();
  ok(st.submitted === true && st.applyNo === 'SQ-PENDING', '优先取 pending 那条', JSON.stringify(st));
  ok(st.canWithdraw === true && st.approved === false, 'pending 可撤回、未通过', JSON.stringify(st));

  getImpl = async () => ([{ applyNo: 'SQ-APPROVED', status: 'approved' }]);
  const st2 = await accountService.applyStatus();
  ok(st2.submitted === true && st2.approved === true && st2.canWithdraw === false, '已通过不可撤回', JSON.stringify(st2));

  getImpl = async () => ([]);
  const st3 = await accountService.applyStatus();
  ok(st3.submitted === false, '无申请 → 未提交', JSON.stringify(st3));

  console.log('\n[4] apply 页撤回交互');
  require(path.join(ROOT, 'pages/apply/apply.js'));
  const applyCfg = pages.find((c) => c && c.data && c.data.entityTypes && typeof c.withdraw === 'function');
  ok(!!applyCfg, 'apply 页暴露 withdraw 处理器');
  const applyPage = instantiate(applyCfg);
  applyPage.setData({ submitted: true, applyNo: 'SQ-PENDING', canWithdraw: true, withdrawing: false });
  log.modal.length = 0;
  log.toast.length = 0;
  applyPage.withdraw();
  await tick();
  ok(log.modal.indexOf('撤回入驻申请') >= 0, '先弹二次确认', log.modal.join(','));
  ok(applyPage.data.submitted === false && applyPage.data.applyNo === '', '成功后回到表单态', JSON.stringify(applyPage.data));
  ok(applyPage.data.canWithdraw === false, '撤回按钮随之隐藏');
  ok(log.toast.indexOf('已撤回申请') >= 0, '给出成功提示', log.toast.join(','));

  const locked = instantiate(applyCfg);
  locked.setData({ submitted: true, canWithdraw: false, applyNo: 'SQ-APPROVED' });
  calls.length = 0;
  locked.withdraw();
  await tick();
  ok(calls.length === 0, '非 pending 不发撤回请求');

  console.log('\n[5] 媒体删除 · repository / service');
  calls.length = 0;
  const del = await productRepo.remote.deleteMedia('users/117/202611/a.png');
  ok(calls[0].m === 'DELETE' && calls[0].p === '/media/users/117/202611/a.png', '多级目录 key 完整拼进 URL', calls[0].p);
  ok(del && del.deleted === true, '返回服务端结果');

  let rejected = false;
  try { await productRepo.remote.deleteMedia('../etc/passwd'); } catch (e) { rejected = true; }
  ok(rejected, '含 .. 的 key 在本地即被拒绝');

  const realRemove = productService.removeUploadedMedia;
  calls.length = 0;
  const svcOk = await realRemove('users/117/202611/b.png');
  ok(svcOk.ok === true && calls.length === 1, 'service 走远端 DELETE', JSON.stringify(svcOk));

  delImpl = async () => { throw new Error('媒体不存在或已删除'); };
  let threw = false;
  let svcFail;
  try { svcFail = await realRemove('users/117/202611/b.png'); } catch (e) { threw = true; }
  ok(!threw && svcFail.ok === false, '删除失败不抛错（best-effort）', JSON.stringify(svcFail));
  delImpl = async () => ({ deleted: true });

  console.log('\n[6] publish 页只清理会话内误传素材');
  const cleaned = [];
  // 页面层只关心「清理被调用了几次、传了哪个 key」，请求桩件已在 [5] 单独验证
  productService.removeUploadedMedia = async (key) => { cleaned.push(key); return { ok: true, objectKey: key }; };
  require(path.join(ROOT, 'pages/publish/publish.js'));
  const pubCfg = pages.find((c) => c && c.data && c.data.form && typeof c._cleanupUploaded === 'function');
  ok(!!pubCfg, 'publish 页提供素材清理钩子');

  cleaned.length = 0;
  const pub = instantiate(pubCfg);
  pub.setData({ editable: true, imgs: [{ key: 'session-key', url: 'x', temp: false }], video: null });
  pub._uploadedKeys = ['session-key'];
  pub.removeImg({ currentTarget: { dataset: { i: 0 } } });
  ok(pub.data.imgs.length === 0, '图片从表单移除');
  ok(cleaned.indexOf('session-key') >= 0, '会话内上传的 key 被清理', cleaned.join(','));

  cleaned.length = 0;
  const pub2 = instantiate(pubCfg);
  pub2.setData({ editable: true, imgs: [{ key: 'history-key', url: 'x', temp: false }], video: null });
  pub2._uploadedKeys = [];
  pub2.removeImg({ currentTarget: { dataset: { i: 0 } } });
  ok(cleaned.length === 0, '编辑回填的历史素材不被误删', cleaned.join(','));

  cleaned.length = 0;
  const pub3 = instantiate(pubCfg);
  pub3.setData({
    editable: true,
    imgs: [{ key: 'cover-key', url: 'x', temp: false }],
    video: { key: 'video-key', posterKey: 'cover-key' }
  });
  pub3._uploadedKeys = ['cover-key'];
  pub3.removeImg({ currentTarget: { dataset: { i: 0 } } });
  ok(cleaned.length === 0, '仍被视频封面引用的 key 不删', cleaned.join(','));

  console.log(`\n共 ${pass + fail} 项，通过 ${pass}，失败 ${fail}`);
  if (fail) {
    console.log('\n失败项：');
    failures.forEach((f) => console.log('  - ' + f));
    process.exit(1);
  }
  console.log('✓ W6-1 用户侧两条接线前端逻辑全通过');
}

main().catch((e) => {
  console.error('测试脚本异常：', e && (e.stack || e.message || e));
  process.exit(1);
});
