// .env-switch.js — 环境开关自检：数据源优先级 / 地址规范化 / 正式版隔离 / 网络失败不回退
// 用法: node .env-switch.js
const path = require('path');
const ROOT = process.cwd();

const storage = require('./core/storage');
const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));
let store = {};
let envVersion = 'develop';
const noop = () => {};

global.wx = {
  getStorageSync: (k) => (k in store ? clone(store[k]) : ''),
  setStorageSync: (k, v) => { store[k] = clone(v); },
  removeStorageSync: (k) => { delete store[k]; },
  getAccountInfoSync: () => ({ miniProgram: { appId: 'wxTEST', envVersion } }),
  setClipboardData: noop,
  request: (o) => {
    if (o && o.fail) o.fail({ errMsg: 'request:fail timeout' });
  }
};

let pass = 0;
const fails = [];
function eq(actual, expected, label) {
  if (actual === expected) { pass++; return; }
  fails.push(label + '  →  actual=' + JSON.stringify(actual) + ' expected=' + JSON.stringify(expected));
}
function ok(cond, label, extra) {
  if (cond) { pass++; return; }
  fails.push(label + (extra === undefined ? '' : '  →  ' + JSON.stringify(extra).slice(0, 160)));
}

// 每次重新加载，模拟「刚刚启动小程序」
function freshEnv() {
  const p = require.resolve(path.join(ROOT, 'config/env'));
  delete require.cache[p];
  return require(p);
}

async function main() {
  /* 1. 开发版默认 */
  let env = freshEnv();
  eq(env.dataSource(), 'local', '开发版默认：本地模拟数据');
  eq(env.describe().reason, 'env', '开发版默认：命中「运行模式映射」');
  eq(env.apiBase(), 'http://' + env.DEV_HOST + ':8080/api/v1', '开发版默认接口地址用局域网 IP，不是 127.0.0.1');
  ok(env.apiBase().indexOf('127.0.0.1') < 0, '开发版默认接口地址不含 127.0.0.1');

  /* 2. 本地调试覆盖优先级最高 */
  // T0-8：走 storage 层写入，物理 key 为 zhichi:dev:token / zhichi:dev:user
  storage.set('zhichi_token', 'T-LOCAL');
  storage.set('zhichi_user', { no: 'U1', nickname: '本地用户' });
  let res = env.setDataSource('remote');
  ok(res.ok, '切换数据源返回成功');
  eq(env.dataSource(), 'remote', '调试覆盖优先级高于运行模式默认');
  eq(env.describe().reason, 'override', '命中原因标记为 override');
  eq(storage.get('zhichi_token'), undefined, '切换数据源后清空旧数据源的 token');
  eq(storage.get('zhichi_user'), undefined, '切换数据源后清空旧数据源的用户身份');

  // 重新加载模块（等于重启小程序），覆盖依然生效 = 覆盖压过常量与映射
  env = freshEnv();
  eq(env.dataSource(), 'remote', '重启后覆盖仍生效（来自本机存储）');

  /* 3. 清除覆盖回到默认 */
  env.clearDataSourceOverride();
  eq(env.dataSource(), 'local', '清除覆盖后回到开发版默认 local');
  eq(env.describe().reason, 'env', '清除覆盖后命中原因回到 env');

  /* 4. 地址规范化 */
  eq(env.normalizeBase('192.168.1.6:8080'), 'http://192.168.1.6:8080/api/v1', '补全协议与 /api/v1');
  eq(env.normalizeBase('http://192.168.1.6:8080/'), 'http://192.168.1.6:8080/api/v1', '去掉末尾斜杠后补 /api/v1');
  eq(env.normalizeBase('https://api.zhichi.com/api/v1'), 'https://api.zhichi.com/api/v1', '已是标准地址则原样保留');
  eq(env.normalizeBase('https://api-staging.zhichi.com/api/v1/'), 'https://api-staging.zhichi.com/api/v1', '去掉末尾斜杠');
  eq(env.normalizeBase('  '), '', '空串规范化后为空');

  /* 5. 自定义地址保存 / 生效 / 清除 */
  env.setApiBase('127.0.0.1:8080');
  eq(env.apiBase(), 'http://127.0.0.1:8080/api/v1', '保存本机地址后 apiBase 用它');
  eq(env.apiBaseIsCustom(), true, '标记为自定义地址');
  env = freshEnv();
  eq(env.apiBase(), 'http://127.0.0.1:8080/api/v1', '重启后自定义地址仍生效');
  env.clearApiBase();
  eq(env.apiBaseIsCustom(), false, '清除后不再标记自定义');
  eq(env.apiBase(), 'http://' + env.DEV_HOST + ':8080/api/v1', '清除后回到运行模式默认地址');

  /* 6. 正式版隔离：本地模拟数据不允许上线上 */
  envVersion = 'release';
  env = freshEnv();
  eq(env.dataSource(), 'remote', '正式版强制 remote');
  eq(env.describe().reason, 'release', '正式版命中隔离规则');
  res = env.setDataSource('local');
  eq(res.ok, false, '正式版拒绝切到 local');
  eq(env.dataSource(), 'remote', '被拒绝后仍是 remote');
  store.zhichi_data_source = 'local';   // 模拟历史遗留的覆盖值
  env = freshEnv();
  eq(env.dataSource(), 'remote', '正式版忽略历史遗留的 local 覆盖');

  /* 7. 网络失败不回退 local，且给出明确提示 */
  envVersion = 'develop';
  env = freshEnv();
  const http = require(path.join(ROOT, 'core/http'));
  const probe = await http.probe({ timeout: 100 });
  eq(probe.ok, false, '后端不可达时探测失败');
  eq(probe.message, http.MSG_TIMEOUT, '超时给出「请求超时」提示');
  ok(!!probe.raw, '原始 errMsg 保留在 raw 字段供排查');

  let thrown = null;
  try {
    await http.get('/products');
  } catch (e) { thrown = e; }
  ok(!!thrown, '请求失败会抛出 ApiError');
  eq(thrown && thrown.offline, true, '错误标记为 offline');
  eq(env.dataSource(), 'local', '请求失败后数据源没有偷偷变成 local（仍是原值）');

  /* 8. 恢复默认 */
  env.setDataSource('remote');
  const d = env.resetAll();
  eq(d.dataSource, 'local', '恢复默认后回到 local');
  eq(d.apiBaseIsCustom, false, '恢复默认后地址不再自定义');

  console.log(fails.length ? '✗ 失败项：\n  - ' + fails.join('\n  - ') : '');
  console.log('通过 ' + pass + ' 项，失败 ' + fails.length + ' 项');
  if (fails.length) process.exit(1);
  console.log('✓ 环境开关自检通过');
}

main().catch((e) => { console.error(e); process.exit(1); });
