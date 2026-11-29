#!/usr/bin/env node
/**
 * 接口冒烟测试（阶段一：商品查询 + 店铺查询 + 商品溯源）
 *
 * 用法：
 *   node scripts/smoke-test.mjs
 *   node scripts/smoke-test.mjs http://127.0.0.1:8080
 *
 * 断言口径：
 *   · 统一响应体 code = 0
 *   · 关键字段存在且类型正确
 *   · 数据来自 MySQL（与库中真实值对齐，不依赖 Mock）
 *
 * 计时（T-OPT）：打印 `[计时]` 一行，并（给了 --out 时）写入 JSON 的 `timing`。
 *   只记录、不参与断言、不改变退出码。
 *
 * 用法补充：node scripts/smoke-test.mjs --out=var/smoke-run.json
 */

import { writeFileSync } from 'node:fs';
import { createTimer, formatTiming } from './lib/timing.mjs';

const argv = process.argv.slice(2);
const OUT = (argv.find((a) => a.startsWith('--out=')) || '').replace('--out=', '') || null;

const BASE = ((argv.find((a) => !a.startsWith('--')) || 'http://127.0.0.1:8080')).replace(/\/$/, '');

const timer = createTimer();
let currentSection = null;
function section(name) {
  if (currentSection) timer.end(currentSection);
  currentSection = name;
  timer.start(name);
}

let pass = 0;
let fail = 0;
const failures = [];

function check(name, cond, detail) {
  if (cond) {
    pass += 1;
    console.log(`  \u2713 ${name}`);
  } else {
    fail += 1;
    failures.push(name + (detail ? ` — ${detail}` : ''));
    console.log(`  \u2717 ${name}${detail ? ' — ' + detail : ''}`);
  }
}

async function call(path) {
  const res = await fetch(BASE + path);
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch (e) { /* 非 JSON */ }
  return { status: res.status, body: json, raw: text };
}

async function main() {
  console.log(`\n== 接口冒烟测试 @ ${BASE} ==\n`);

  /* ---------- 1. 类目字典 ---------- */
  section('1:catalog');
  console.log('[1] GET /api/v1/catalog/categories');
  {
    const r = await call('/api/v1/catalog/categories');
    check('HTTP 200', r.status === 200, String(r.status));
    check('code = 0', r.body && r.body.code === 0);
    const d = (r.body && r.body.data) || {};
    check('scenes 含 all 首项 + 5 个场景', Array.isArray(d.scenes) && d.scenes.length === 6, String((d.scenes || []).length));
    check('scene.subs 来自器形子类目', Array.isArray(d.scenes?.[1]?.subs) && d.scenes[1].subs.includes('盖碗'));
    check('crafts 含鉴定标准 check', typeof d.crafts?.[1]?.check === 'string' && d.crafts[1].check.length > 0);
    check('regions 含 feature/sub 拆分', !!d.regions?.[1]?.feature && !!d.regions?.[1]?.sub);
    check('materials 4 组（取自 product_attribute）', Array.isArray(d.materials) && d.materials.length > 0);
    check('levels 为码表', d.levels && d.levels.master === '陶瓷大师');
    check('vessels 为字符串数组', Array.isArray(d.vessels) && typeof d.vessels[0] === 'string');
  }

  /* ---------- 2. 作品列表 ---------- */
  section('2:products');
  console.log('\n[2] GET /api/v1/products');
  {
    const r = await call('/api/v1/products');
    check('HTTP 200', r.status === 200);
    check('code = 0', r.body?.code === 0);
    const d = r.body?.data || {};
    check('返回 20 件在售作品', d.total === 20 && d.list?.length === 20, `total=${d.total}`);
    const w = d.list?.[0] || {};
    check('字段名对齐前端 works 契约',
      w.id && w.title && w.scene && w.craft && w.region
      && Array.isArray(w.sub) && Array.isArray(w.tags) && Array.isArray(w.hue)
      && w.artisan && w.material && w.spec,
      JSON.stringify(Object.keys(w)));
    check('price 为数字（来自 decimal）', typeof w.price === 'number', typeof w.price);
    check('cover 来自 product_media', typeof w.cover === 'string' && w.cover.startsWith('http'));
  }

  /* ---------- 3. 筛选与排序 ---------- */
  section('3:filter-sort');
  console.log('\n[3] GET /api/v1/products 筛选/排序');
  {
    const r = await call('/api/v1/products?scene=tea&craft=glaze');
    const list = r.body?.data?.list || [];
    check('scene=tea & craft=glaze 命中', list.length > 0 && list.every((x) => x.scene === 'tea' && x.craft === 'glaze'), `n=${list.length}`);

    const r2 = await call('/api/v1/products?vessel=' + encodeURIComponent('盖碗'));
    const l2 = r2.body?.data?.list || [];
    check('vessel=盖碗 按器形过滤', l2.length > 0 && l2.every((x) => x.sub.includes('盖碗')), `n=${l2.length}`);

    const r3 = await call('/api/v1/products?craft_sub=' + encodeURIComponent('汝窑天青'));
    const l3 = r3.body?.data?.list || [];
    check('craft_sub=汝窑天青 按细分过滤', l3.length > 0 && l3.every((x) => x.craftSub === '汝窑天青'), `n=${l3.length}`);

    const r4 = await call('/api/v1/products?keyword=' + encodeURIComponent('青花'));
    const l4 = r4.body?.data?.list || [];
    check('keyword=青花 命中标题/标签', l4.length > 0, `n=${l4.length}`);

    const r5 = await call('/api/v1/products?sort=priceAsc&page_size=5');
    const prices = (r5.body?.data?.list || []).map((x) => x.price);
    check('sort=priceAsc 升序', prices.length === 5 && prices.every((p, i) => i === 0 || prices[i - 1] <= p), String(prices));

    const r6 = await call('/api/v1/products?sort=priceDesc&page_size=5');
    const prices2 = (r6.body?.data?.list || []).map((x) => x.price);
    check('sort=priceDesc 降序', prices2.every((p, i) => i === 0 || prices2[i - 1] >= p), String(prices2));

    const r7 = await call('/api/v1/products?shop_id=S1');
    const l7 = r7.body?.data?.list || [];
    check('shop_id=S1（对外编号）可用', l7.length > 0, `n=${l7.length}`);

    const r8 = await call('/api/v1/products?page=1&page_size=3');
    const d8 = r8.body?.data || {};
    check('分页 page_size 生效且 total 不变', d8.list?.length === 3 && d8.total === 20, `len=${d8.list?.length},total=${d8.total}`);
  }

  /* ---------- 4. 作品详情 ---------- */
  section('4:detail');
  console.log('\n[4] GET /api/v1/products/1001');
  {
    const r = await call('/api/v1/products/1001');
    check('HTTP 200', r.status === 200);
    const w = r.body?.data || {};
    check('标题与库一致', w.title === '天青釉柴烧主人杯', w.title);
    check('价格 368.00', w.price === 368, String(w.price));
    check('店铺编号 S1', w.shopId === 'S1', w.shopId);
    check('匠人 章景泰（店主昵称）', w.artisan?.name === '章景泰', w.artisan?.name);
    check('从业年限来自 shop.years_in_business', w.artisan?.years === 24, String(w.artisan?.years));
    check('好评率来自 shop.good_rate', w.artisan?.rate === 99.2, String(w.artisan?.rate));
    check('material 四要素齐备', w.material?.body === '硬质瓷' && w.material?.firing === '柴窑' && w.material?.surface === '哑光' && w.material?.pigment === '原矿');
    check('spec 含尺寸/烧成', !!w.spec?.尺寸 && !!w.spec?.烧成);
    check('gallery 非空', Array.isArray(w.gallery) && w.gallery.length > 0);
  }

  /* ---------- 5. 相似推荐 ---------- */
  section('5:similar');
  console.log('\n[5] 相似推荐');
  {
    const r = await call('/api/v1/products/similar?base_ids=1001&exclude_ids=1001&limit=3');
    const list = r.body?.data || [];
    check('/products/similar 返回 3 条', Array.isArray(list) && list.length === 3, `n=${list?.length}`);
    check('排除 exclude_ids', list.every((x) => x.id !== 1001));
    check('同场景优先（tea）', list.filter((x) => x.scene === 'tea').length >= 1);

    const r2 = await call('/api/v1/products/1001/related?limit=4');
    const l2 = r2.body?.data || [];
    check('/products/{id}/related 返回 4 条', l2.length === 4, `n=${l2.length}`);
  }

  /* ---------- 6. 店铺 ---------- */
  section('6:shops');
  console.log('\n[6] GET /api/v1/shops');
  {
    const r = await call('/api/v1/shops');
    const list = r.body?.data || [];
    check('16 家店铺', list.length === 16, `n=${list.length}`);
    const s = list[0] || {};
    check('字段名对齐前端 shops 契约',
      s.sid && s.shopName && s.artisan && s.level && s.levelText
      && Array.isArray(s.tags) && Array.isArray(s.hue) && s.video,
      JSON.stringify(Object.keys(s)));
    check('sid = shop_no（S1）', s.sid === 'S1', s.sid);
    check('avatarText 取昵称首字', s.avatarText === '章');
    check('coverUrl 来自 shop_profile_media', typeof s.coverUrl === 'string' && s.coverUrl.startsWith('http'));
    check('fans 来自 fans_count', typeof s.fans === 'number');
    check('since 来自 founded_year', s.since === 2019, String(s.since));

    const r2 = await call('/api/v1/shops/S1');
    const d2 = r2.body?.data || {};
    check('/shops/S1 详情', d2.shopName === '景泰天青窑', d2.shopName);
    check('worksCount 统计在售作品', typeof d2.worksCount === 'number' && d2.worksCount > 0, String(d2.worksCount));

    const r3 = await call('/api/v1/shops?artisan=' + encodeURIComponent('章景泰'));
    const l3 = r3.body?.data || [];
    check('artisan=章景泰 反查店铺', l3.length === 1 && l3[0].sid === 'S1', `n=${l3.length}`);

    const r4 = await call('/api/v1/shops/S1/products');
    const d4 = r4.body?.data || {};
    check('/shops/S1/products 只含本店作品', d4.list?.length > 0 && d4.list.every((x) => x.shopId === 'S1'), `n=${d4.list?.length}`);
  }

  /* ---------- 7. 溯源 ---------- */
  section('7:trace');
  console.log('\n[7] 商品溯源');
  {
    const r = await call('/api/v1/products/1001/trace');
    check('HTTP 200', r.status === 200);
    const t = r.body?.data || {};
    check('溯源码 ZCP1001', t.traceCode === 'ZCP1001', t.traceCode);
    check('关联作品/店铺/匠人', t.productId === 1001 && t.shop?.sid === 'S1' && t.shop?.artisan === '章景泰');
    check('产区来自 origin_region_id', t.origin?.code === 'jingdezhen', t.origin?.code);
    check('工艺 + 细分', t.craft?.name === '颜色釉' && t.craft?.sub === '汝窑天青', `${t.craft?.name}/${t.craft?.sub}`);
    check('溯源节点 5 个', Array.isArray(t.nodes) && t.nodes.length === 5, `n=${t.nodes?.length}`);
    check('节点按工序排序', t.nodes?.[0]?.type === 'material' && t.nodes?.[4]?.type === 'qc');
    check('证书未编造（pending）', t.certificate?.status === 'pending' && t.certificate?.no === '', t.certificate?.no);

    const r2 = await call('/api/v1/trace/ZCP1001');
    check('/trace/{code} 与作品维度一致', r2.body?.data?.traceCode === 'ZCP1001');
  }

  /* ---------- 8. 错误处理 ---------- */
  section('8:errors');
  console.log('\n[8] 错误处理');
  {
    const r = await call('/api/v1/products/999999');
    check('不存在的作品 → 404 + 业务码', r.status === 404 && r.body?.code === 40401, `${r.status}/${r.body?.code}`);
    check('错误体含可读 message', typeof r.body?.message === 'string' && r.body.message.length > 0, r.body?.message);

    const r2 = await call('/api/v1/trace/NOT-EXIST');
    check('不存在的溯源码 → 404', r2.status === 404 && r2.body?.code === 40401, `${r2.status}/${r2.body?.code}`);

    const r3 = await call('/api/v1/shops/NOT-EXIST');
    check('不存在的店铺 → 404', r3.status === 404, String(r3.status));

    const r4 = await call('/api/v1/products/abc');
    check('非数字 id → 400', r4.status === 400, String(r4.status));
  }

  /* ---------- 汇总 ---------- */
  if (currentSection) {
    timer.end(currentSection);
    currentSection = null;
  }
  console.log(`\n== 结果：${pass} 通过 / ${fail} 失败 ==`);
  if (fail > 0) {
    console.log('\n失败明细：');
    failures.forEach((f) => console.log('  - ' + f));
  }

  const timing = timer.finish();
  console.log(`[计时] ${formatTiming(timing)}`);

  if (OUT) {
    writeFileSync(OUT, JSON.stringify({
      base: BASE,
      generatedAt: new Date().toISOString(),
      totals: { pass, fail, skip: 0, total: pass + fail },
      failures,
      timing,
    }, null, 2), 'utf8');
    console.log(`[证据] 已写入 ${OUT}`);
  }

  if (fail > 0) process.exit(1);
}

main().catch((e) => {
  console.error('测试执行异常：', e.message);
  process.exit(1);
});
