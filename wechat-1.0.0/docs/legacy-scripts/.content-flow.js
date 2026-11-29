// .content-flow.js — 运营内容（公告 / 活动）前端链路验证（本地数据源，无需后端）
// 用法: node .content-flow.js
//
// 目的：在"不连后端"的前提下，验证
//   1. 页面只经 services/content.service 读写（不直接调 utils/platform 的写函数）；
//   2. 服务层与仓库层的状态机、失败语义与后端一致（本地不再默默成功）；
//   3. 折扣/枚举换算只发生在适配层（折 ↔ 0–1 比率、页面枚举 ↔ 库枚举）。
// 真实后端接口由 scripts/content-check.mjs（后端仓库）负责，两者不重叠。

const path = require('path');
const fs = require('fs');
const { bootstrap } = require('./test-shim');

bootstrap({ capture: true });

const ROOT = process.cwd();
const env = require(path.join(ROOT, 'config/env'));
const content = require(path.join(ROOT, 'services/content.service'));
const repo = require(path.join(ROOT, 'repositories/content.repository'));
const platform = require(path.join(ROOT, 'utils/platform'));

// 固定走本地数据源（不连后端、不产生真实业务）
env.setDataSource('local');
platform.ensureSeed();

let failed = 0;
const ok = (cond, label, extra) => {
  console.log((cond ? '  ✓ ' : '  ✗ ') + label + (extra !== undefined ? '  → ' + JSON.stringify(extra) : ''));
  if (!cond) failed++;
};
const sec = (t) => console.log('\n' + t);
const throws = async (fn, re) => {
  try { await fn(); return false; } catch (e) { return re ? re.test(String(e.message)) : true; }
};

(async () => {
  /* ============ 1. 换算层 ============ */
  sec('===== ① 枚举 / 折扣换算（唯一适配层）=====');
  ok(repo.zheToRatio(8.5) === 0.85, '8.5 折 → 0.85 比率', repo.zheToRatio(8.5));
  ok(repo.ratioToZhe(0.9) === 9, '0.90 比率 → 9 折', repo.ratioToZhe(0.9));
  ok(repo.ratioToZhe(0) === 0, '0 表示不限');

  /* ============ 2. 公告 ============ */
  sec('===== ② 公告：新增 → 列表 → 下架 → 转草稿 → 发布 → 删除 =====');
  const created = await content.announcements.create({
    title: '前端链路·平台维护公告',
    content: '这是一条前端链路测试创建的公告正文，用于验证服务层与仓库层的状态机。',
    type: 'maintain',
    scope: 'shops',
    top: true,
    scheduledAt: 0
  });
  ok(created.status === 'published', '新建即发布', created.status);
  ok(created._statusText === '已发布', '状态文案预计算', created._statusText);
  ok(created._scopeText === '仅商家', '定向文案预计算', created._scopeText);

  const listed = await content.announcements.list({ status: 'all' });
  ok(listed.list.some((a) => a.id === created.id), '列表能查到新公告');
  ok(typeof listed.stats.published === 'number', 'KPI 统计可用', listed.stats);
  ok(!!listed._tabCounts && !!listed._scopeCounts, 'Tab 与定向分布计数可用');

  ok(await throws(() => content.announcements.update(created.id, {
    title: '改标题测试一下', content: '已发布公告不应允许直接编辑，必须报错。'
  }), /下架/), '已发布不可直接编辑（抛错而非假成功）');

  ok(await throws(() => content.announcements.remove(created.id), /删除/), '已发布不可删除');

  const withdrawn = await content.announcements.withdraw(created.id);
  ok(withdrawn.status === 'withdrawn', '下架成功', withdrawn.status);
  const restored = await content.announcements.restore(created.id);
  ok(restored.status === 'draft', '转草稿成功', restored.status);

  const edited = await content.announcements.update(created.id, {
    title: '草稿编辑后的公告标题', content: '草稿编辑后仍应是草稿，不能顺手发布。', type: 'rule', scope: 'all', top: false, scheduledAt: 0
  });
  ok(edited.status === 'draft' && edited.type === 'rule', '草稿编辑后仍是草稿', edited.status);

  const published = await content.announcements.publish(created.id);
  ok(published.status === 'published', '草稿发布成功');
  ok(await throws(() => content.announcements.publish(created.id), /已发布/), '重复发布被拒');

  await content.announcements.withdraw(created.id);
  await content.announcements.remove(created.id);
  ok(await throws(() => content.announcements.detail(created.id), /不存在/), '删除后详情报不存在');

  /* ============ 3. 活动 ============ */
  sec('===== ③ 活动：状态机 → 报名 → 审核 → 上线 → 效果回收 → 删除 =====');
  const act = await content.activities.create({
    title: '前端链路·秋日茶器季', type: 'festival', desc: '链路测试',
    startAt: '2026-11-20', endAt: '2026-11-27', slots: 3, minDiscount: 9
  });
  ok(act.status === 'draft' && act._statusText === '筹备中', '新建活动为筹备中', act.status);

  ok(await throws(() => content.activities.changeStatus(act.id, 'online'), /不允许/), '非法流转被拒（draft→online）');

  const enrolling = await content.activities.changeStatus(act.id, 'enroll');
  ok(enrolling.status === 'enroll' && enrolling._statusText === '报名中', '开放报名', enrolling.status);

  ok(await throws(() => content.activities.changeStatus(act.id, 'online'), /审核通过/), '无审核通过不可上线');

  const shops = await content.activities.shopOptions();
  ok(Array.isArray(shops) && shops.length > 0, '可选店铺清单可用', shops.length);
  await content.activities.addApplication(act.id, { id: shops[0].id, sid: shops[0].sid, name: shops[0].name, worksCount: 2, discount: 0 });
  const withJoin = await content.activities.detail(act.id);
  ok(withJoin._joinCount === 1 && withJoin._pendingCount === 1, '代报名成功且待审 1 家', withJoin._joinCount);

  ok(await throws(() => content.activities.addApplication(act.id, {
    id: shops[0].id, sid: shops[0].sid, name: shops[0].name, worksCount: 1, discount: 0
  }), /已报名/), '重复报名被拒');

  const appId = withJoin._joinList[0].id;
  ok(await throws(() => content.activities.reviewApplication(act.id, appId, false, ''), /意见/), '驳回未填意见被拒');
  await content.activities.reviewApplication(act.id, appId, true, '');
  const reviewed = await content.activities.detail(act.id);
  ok(reviewed._approvedCount === 1, '审核通过 1 家', reviewed._approvedCount);

  const online = await content.activities.changeStatus(act.id, 'online');
  ok(online.status === 'online' && online._canEnd === true, '上线成功', online.status);

  const ended = await content.activities.collectResult(act.id, { gmv: 12800, orders: 12, buyers: 9, note: '链路复盘' });
  ok(ended.status === 'ended', '效果回收后活动结束', ended.status);
  ok(ended._result && ended._result.orders === 12 && ended._result.buyers === 9, '效果数据落到视图模型', ended._result);

  await content.activities.remove(act.id);
  ok(await throws(() => content.activities.detail(act.id), /不存在/), '已结束活动可删除');

  /* ============ 4. 页面不再直连本地写接口 ============ */
  sec('===== ④ 页面零本地写入（静态断言）=====');
  const announcePage = fs.readFileSync(path.join(ROOT, 'pages/admin-announce/admin-announce.js'), 'utf8');
  const opsPage = fs.readFileSync(path.join(ROOT, 'pages/admin-operations/admin-operations.js'), 'utf8');
  const banned = [
    'createAnnounce', 'updateAnnounce', 'publishAnnounce', 'withdrawAnnounce',
    'restoreAnnounce', 'removeAnnounce', 'listAnnounces', 'getAnnounce',
    'createActivity', 'updateActivity', 'setActivityStatus', 'removeActivity',
    'joinActivity', 'reviewJoin', 'batchReviewJoins', 'collectResult', 'listActivities'
  ];
  banned.forEach((fn) => {
    ok(announcePage.indexOf('platform.' + fn) < 0 && opsPage.indexOf('platform.' + fn) < 0,
      '页面未直接调用 platform.' + fn);
  });
  ok(announcePage.indexOf("require('../../services/content.service')") >= 0, '公告页走 content.service');
  ok(opsPage.indexOf("require('../../services/content.service')") >= 0, '运营页走 content.service');

  console.log('\n  ' + (failed ? 'FAIL' : 'PASS') + '：失败 ' + failed + ' 条');
  process.exit(failed ? 1 : 0);
})().catch((e) => {
  console.error('执行异常：', e && e.stack ? e.stack : e);
  process.exit(1);
});
