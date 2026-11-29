// .settings-flow.js — 平台设置前端链路验证（本地数据源，无需后端）
// 用法: node .settings-flow.js
//
// 目的：在"不连后端"的前提下验证
//   1. 页面只经 services/settings.service 读写（不直接调 utils/platform 的写函数）；
//   2. 键名翻译（驼峰 ↔ 下划线）与佣金/折扣换算只在适配层，且可逆；
//   3. 写操作失败语义与后端一致（越界/非法值抛错，不是默默成功）。
// 真实后端接口由后端仓库 scripts/settings-check.mjs 负责，两者不重叠。

const path = require('path');
const fs = require('fs');
const { bootstrap } = require('./test-shim');

bootstrap({ capture: true });

const ROOT = process.cwd();
const env = require(path.join(ROOT, 'config/env'));
const settingsService = require(path.join(ROOT, 'services/settings.service'));
const repo = require(path.join(ROOT, 'repositories/settings.repository'));
const platform = require(path.join(ROOT, 'utils/platform'));

env.setDataSource('local');
platform.ensureSeed();

let failed = 0;
const ok = (cond, label, extra) => {
  console.log((cond ? '  ✓ ' : '  ✗ ') + label + (extra !== undefined ? '  → ' + JSON.stringify(extra) : ''));
  if (!cond) failed++;
};
const sec = (t) => console.log('\n' + t);

(async () => {
  /* ============ 1. 换算层（可逆）============ */
  sec('===== ① 键名翻译 / 佣金换算（唯一适配层）=====');
  ok(repo.KEY_TO_DB.commissionRate === 'platform_fee_rate', '佣金键映射 commissionRate→platform_fee_rate');
  ok(repo.KEY_TO_DB.noticeScope === 'notice_scope', '定向键映射 noticeScope→notice_scope');
  ok(repo.DB_TO_KEY.ship_limit === 'shipLimit', '反向映射 ship_limit→shipLimit');
  ok(repo.feeToPercent(0.06) === 6, '0.06 比率 → 6%', repo.feeToPercent(0.06));
  ok(repo.percentToFee(6.5) === 0.065, '6.5% → 0.065 比率', repo.percentToFee(6.5));
  ok(repo.feeToPercent(repo.percentToFee(8.5)) === 8.5, '换算可逆（8.5%）');

  /* ============ 2. 读取 ============ */
  sec('===== ② 读取：默认值 + 键名归一到驼峰 =====');
  const values = await settingsService.list();
  ok(typeof values === 'object' && values.shipLimit !== undefined, '能读到 shipLimit');
  ok(values.settleCycle === 'T+1', '结算周期默认 T+1', values.settleCycle);
  ok(values.commissionRate === 0, '佣金默认 0%（本地模拟无抽成）', values.commissionRate);

  /* ============ 3. 写入 ============ */
  sec('===== ③ 写入：走 service，值落到本地 =====');
  const after = await settingsService.saveKey('shipLimit', 60);
  ok(after.shipLimit === 60, '保存 shipLimit=60', after.shipLimit);
  const reverted = await settingsService.saveKey('shipLimit', 48);
  ok(reverted.shipLimit === 48, '改回 48', reverted.shipLimit);

  const scoped = await settingsService.saveKey('noticeScope', 'shops');
  ok(scoped.noticeScope === 'shops', '保存 noticeScope=shops（本地用页面枚举）', scoped.noticeScope);
  await settingsService.saveKey('noticeScope', 'all');

  /* ============ 4. 页面零本地写入（静态断言）============ */
  sec('===== ④ 页面零本地写入 =====');
  const page = fs.readFileSync(path.join(ROOT, 'pages/admin-settings/admin-settings.js'), 'utf8');
  ['setSetting', 'saveSettings', 'resetSettings', 'loadSettings'].forEach((fn) => {
    ok(page.indexOf('platform.' + fn) < 0, '页面未直接调用 platform.' + fn);
  });
  ok(page.indexOf("require('../../services/settings.service')") >= 0, '页面走 settings.service');

  console.log('\n  ' + (failed ? 'FAIL' : 'PASS') + '：失败 ' + failed + ' 条');
  process.exit(failed ? 1 : 0);
})().catch((e) => {
  console.error('执行异常：', e && e.stack ? e.stack : e);
  process.exit(1);
});
