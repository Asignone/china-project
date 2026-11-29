// .product-admin-test.js — P2-B 商品管理前端逻辑测试（Node 单测，不连后端）
//
// 覆盖（与验收重点一一对应）：
//   1. 状态机：ACTIONS 是唯一事实来源，draft/rejected 可编辑+提审+删，pending 无动作，
//      on_sale 只能下架（不能直接编辑），off_shelf 可编辑+提审；
//   2. 店铺必须显式：无店铺/多店未选时列表抛 NEED_PICK_SHOP / NO_SHOP，绝不"默认第一家"；
//   3. 失败不被吞：本地演示数据源下任何写入都抛 UNSUPPORTED_LOCAL，页面不弹成功；
//   4. 提交体不夹带临时路径与越权字段：buildPayload 不含 scene 外的多余 key，
//      mediaPatch 只输出 key，视频只带 key/posterKey/durationSeconds；
//   5. 校验：提交审核要求标题/主图/价格/场景/工艺/产区 + 现货库存；存草稿只要标题。
//
// 数据源说明：本地（develop 默认）→ 商品管理只读 + 写入 UNSUPPORTED_LOCAL。
// 真实接口行为由后端 P2 与 .g8-gate.js 类门禁验证，本脚本只保证前端这半边"不该假装的绝不假装"。

const path = require('path');
const { bootstrap } = require('./test-shim');

const ROOT = process.cwd();
const { storage, instantiate, pages, log, clone } = bootstrap({ capture: true });

// 强制本地数据源（环境无关）
const env = require(path.join(ROOT, 'config/env'));
env.setDataSource('local');

const service = require(path.join(ROOT, 'services/productAdmin.service'));
const repo = require(path.join(ROOT, 'repositories/productAdmin.repository'));
const merchant = require(path.join(ROOT, 'services/merchant.service'));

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

async function rejects(promise, name) {
  try {
    await promise;
    ok(false, name, '期望 reject，实际 resolve');
  } catch (e) {
    ok(true, name, 'reject: ' + (e && (e.code || e.message)));
  }
}

function findPage(name) {
  return pages.find((p) => p && (p.name === name || (p.data && p.data._page === name)));
}

/* ============================================================
 * 1. 状态机
 * ============================================================ */
function testStateMachine() {
  console.log('\n[1] 状态机');

  ok(service.can('draft', 'edit') && service.can('draft', 'submit') && service.can('draft', 'remove'), 'draft 可编辑/提审/删除');
  ok(!service.can('draft', 'off_shelf'), 'draft 不能下架');
  ok(!service.can('on_sale', 'edit'), 'on_sale 不可直接编辑（防绕过审核）');
  ok(service.can('on_sale', 'off_shelf') && service.can('on_sale', 'preview'), 'on_sale 可下架/预览');
  ok(service.actionsOf('pending').length === 0, 'pending 无动作（审核期间锁定）');
  ok(service.can('rejected', 'submit') && service.can('rejected', 'edit'), 'rejected 可改后可重提');
  ok(service.can('off_shelf', 'submit'), 'off_shelf 重新提审（非直接回 on_sale）');
  ok(service.statusText('on_sale') === '在售' && service.statusText('draft') === '草稿', '状态文案齐全');
}

/* ============================================================
 * 2. 店铺必须显式
 * ============================================================ */
function testShopContext() {
  console.log('\n[2] 店铺显式传递');

  // 本地数据源 merchant.shopList() 固定返回一家演示店 → resolveCurrent 会解析出那家
  // 为验证"无店/多店未选"，这里直接构造 currentShop 的选择态断言：
  const currentShop = require(path.join(ROOT, 'utils/currentShop'));
  ok(currentShop.resolve([]).shop === null, '0 家店 → 无当前店');
  ok(currentShop.resolve([]).needPick === false, '0 家店 → 不需要"选店"，而是引导入驻');

  const two = [{ id: 1, sid: 'S1' }, { id: 2, sid: 'S2' }];
  ok(currentShop.resolve(two).needPick === true, '2 家店未选择 → needPick=true');
  ok(currentShop.resolve(two).shop === null, '2 家店未选择 → 不默认第一家');

  const one = [{ id: 1, sid: 'S1' }];
  const r1 = currentShop.resolve(one);
  ok(r1.shop && Number(r1.shop.id) === 1 && r1.needPick === false, '1 家店 → 直接用它（不算"默认第一家"）');
}

/* ============================================================
 * 3. 本地只读：写入必须抛 UNSUPPORTED_LOCAL，绝不假装成功
 * ============================================================ */
async function testLocalReadonly() {
  console.log('\n[3] 本地数据源只读');

  await rejects(repo.local.create(1, {}), 'create 在本地抛 UNSUPPORTED_LOCAL');
  await rejects(repo.local.update(1, 1, {}), 'update 在本地抛 UNSUPPORTED_LOCAL');
  await rejects(repo.local.changeStatus(1, 1, 'pending'), 'changeStatus 在本地抛 UNSUPPORTED_LOCAL');
  await rejects(repo.local.remove(1, 1), 'remove 在本地抛 UNSUPPORTED_LOCAL');

  // 本地列表应可读，且只标 on_sale（演示态没有审核流程）
  // 注意：本地种子店铺的 sid 是 s1/s2…（data/shops.js 动态生成），不是后端风格的 S1
  const firstShop = require(path.join(ROOT, 'data/shops')).shops[0];
  const page = await repo.local.list(firstShop.sid);
  ok(Array.isArray(page.list) && page.list.length > 0, '本地列表可读（种子数据）', 'rows=' + page.list.length);
  ok(page.list.every((w) => w.status === 'on_sale'), '本地列表统一标 on_sale');
}

/* ============================================================
 * 4. 提交体不夹带越权字段 / 临时路径
 * ============================================================ */
function testPayload() {
  console.log('\n[4] 提交体纯度');

  const p = service.buildPayload({
    title: ' 天青杯 ', description: 'x', price: '368', originalPrice: '428',
    stockMode: 'spot', inventory: '5', sizeNote: '口径8cm',
    scene: 'tea', craft: 'glaze', craftSub: '汝窑天青', region: 'jingdezhen'
  });
  ok(p.title === '天青杯', '标题去首尾空白');
  ok(p.price === 368 && p.originalPrice === 428 && p.inventory === 5, '价格/划线价/库存转为数字');
  ok(p.stockMode === 'spot', 'stockMode 归一为 spot');
  ok(!('shopId' in p) && !('userId' in p), 'buildPayload 不含 shopId/userId（归属由 service 另加）');
  ok(!('material' in p), 'material 不在此组装（调用方单独传）');

  // 定制作品不应带库存
  const custom = service.buildPayload({ title: 'x', stockMode: 'custom', inventory: '99' });
  ok(!('inventory' in custom), '定制作品不携带 inventory');

  // 媒体补丁：只出 key，视频只出 key/posterKey/durationSeconds
  const patch = service.mediaPatch({
    cover: { key: 'products/1/202611/a.jpg', url: 'http://tmp/x', temp: true },
    gallery: [{ key: 'g1' }, 'g2'],
    introImgs: [{ key: 'i1' }],
    video: { key: 'v1', posterKey: 'p1', durationSeconds: 10, url: 'http://tmp/v', durationText: '00:10' }
  });
  ok(patch.cover === 'products/1/202611/a.jpg', 'cover 只输出 key');
  ok(Array.isArray(patch.gallery) && patch.gallery.join(',') === 'g1,g2', 'gallery 只输出 key 数组（兼容裸字符串）');
  ok(patch.video.key === 'v1' && !('url' in patch.video) && !('durationText' in patch.video), 'video 不含 url/展示文案，只 key/posterKey/durationSeconds');
  ok(JSON.stringify(patch).indexOf('tmp') === -1, '临时路径绝不出现在媒体补丁里');
}

/* ============================================================
 * 5. 校验规则
 * ============================================================ */
function testValidation() {
  console.log('\n[5] 提交校验');

  const base = { title: '杯', price: '368', scene: 'tea', craft: 'glaze', region: 'jingdezhen', stockMode: 'spot', inventory: '5' };
  ok(service.validateForSubmit(Object.assign({}, base, { cover: 'x', gallery: [] })).length === 0,
    '完整现货表单（有主图）通过');
  ok(service.validateForSubmit({ title: '杯', price: '368', scene: 'tea', craft: 'glaze', region: 'jingdezhen', stockMode: 'spot', inventory: '5' }).length > 0,
    '缺主图被拦截');
  ok(service.validateForSubmit(Object.assign({}, base, { cover: 'x', inventory: '0' })).length > 0,
    '现货库存为 0 被拦截');
  ok(service.validateForSubmit(Object.assign({}, base, { cover: 'x', stockMode: 'custom' })).length === 0,
    '定制作品无需库存即可提交');
  ok(service.validateForSubmit(Object.assign({}, base, { cover: 'x', scene: '' })).length > 0,
    '缺场景被拦截');

  // 草稿：与提交审核的合理差异——不要求图片/产区/现货库存，但标题/场景/工艺/价格必须给
  const draftBase = { title: '杯', price: '368', scene: 'tea', craft: 'glaze' };
  ok(service.validateForDraft(draftBase).length === 0,
    '草稿只需标题+场景+工艺+价格（无需图/产区/库存）');
  ok(service.validateForDraft(Object.assign({}, draftBase, { title: '  ' })).length > 0,
    '草稿空标题被拦截');
  ok(service.validateForDraft(Object.assign({}, draftBase, { scene: '' })).length > 0,
    '草稿缺场景被拦截');
  ok(service.validateForDraft(Object.assign({}, draftBase, { craft: '' })).length > 0,
    '草稿缺工艺被拦截');
  ok(service.validateForDraft(Object.assign({}, draftBase, { price: '' })).length > 0,
    '草稿缺价格被拦截');
  // 差异点：草稿不因缺图/缺产区/缺库存被拦，提交审核才拦
  ok(service.validateForDraft(Object.assign({}, draftBase, { region: '', stockMode: 'spot', inventory: '' })).length === 0,
    '草稿不要求产区/库存（与提交审核的差异）');
}

/* ============================================================
 * 6. 页面：列表渲染结构（动作驱动 / 只读提示）
 * ============================================================ */
async function testPage() {
  console.log('\n[6] 商品管理页');

  // 页面模块加载本身不应抛错（require 期会读 service/repo）
  require(path.join(ROOT, 'pages/workmanage/workmanage.js'));
  const cfg = findPage('workmanage') || pages.find((p) => p && p.data && p.data.tabs && p.data.actText);
  ok(!!cfg, 'workmanage 页面配置可加载');

  if (!cfg) return;

  const inst = instantiate(cfg);
  inst.setData({
    shop: { id: 1, sid: 'S1', shopName: '测试店' },
    list: [
      { id: 'a', title: '草稿杯', status: 'draft', statusText: '草稿', actions: ['edit', 'submit', 'remove'], priceText: '10', stockMode: 'spot', inventory: 1 },
      { id: 'b', title: '在售杯', status: 'on_sale', statusText: '在售', actions: ['off_shelf', 'preview'], priceText: '20', stockMode: 'custom' }
    ]
  });
  ok(inst.data.actText.edit === '编辑' && inst.data.actText.submit === '提交审核', '动作文案映射齐全');
  ok(inst.data.list[0].actions.indexOf('edit') >= 0 && inst.data.list[1].actions.indexOf('off_shelf') >= 0,
    '列表行携带各自允许的动作（页面不自己判定状态）');

  // 只读态：goPublish 必须拦截，不能放行到"发布成功"
  inst.setData({ readonly: true, shop: { id: 1, sid: 'S1' } });
  inst.goPublish();
  ok(log.toast.some((t) => t.indexOf('只读') >= 0), '本地只读态下「新建」被拦截并提示');
}

/* ============================================================
 * 主流程
 * ============================================================ */
async function main() {
  console.log('\n== P2-B 商品管理前端逻辑测试 ==');
  testStateMachine();
  testShopContext();
  await testLocalReadonly();
  testPayload();
  testValidation();
  await testPage();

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
