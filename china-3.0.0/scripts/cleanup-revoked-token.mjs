#!/usr/bin/env node
/**
 * revoked_token 过期记录清理（W6-0.2 / 方案 C1）
 * ============================================================================
 *
 * 定位：**运维脚本**，不参与任何 HTTP 请求，也不由应用调度（项目没有 @Scheduled，
 * 本轮刻意不引入——加调度等于给应用加一条后台写链路）。
 *
 * 安全设计（逐条对应 W6-0.2 任务 A.6）：
 *   1. **默认只读预览**：不带 `--execute` 时只执行 SELECT COUNT，不删任何行；
 *   2. **删除必须显式**：`--execute` 才进入 DELETE 分支；
 *   3. **只删已过期**：`expires_at < NOW() - INTERVAL n HOUR`，未过期行永不触碰；
 *   4. **分批**：每批 `LIMIT n`（默认 1000），最多 `--max-batches` 批，避免长事务锁表；
 *   5. **不连 china**：库名走 db-guard 白名单（china 是保留名，直接拒绝）；
 *   6. **运行前自报**：先打印目标 host/port/database/user，再执行任何语句；
 *   7. **不打印口令**：只输出账号名；
 *   8. **不写文件**：结果只打到 stdout（`--json` 便于采集），不落盘、不改仓库。
 *
 * 用法：
 *   node scripts/cleanup-revoked-token.mjs                 # 预览（默认，只 SELECT）
 *   node scripts/cleanup-revoked-token.mjs --execute       # 真正删除
 *   node scripts/cleanup-revoked-token.mjs --older-than-hours=0 --batch=500 --execute
 *   node scripts/cleanup-revoked-token.mjs --self-test     # 纯本地校验（不连库）
 *
 * 环境变量（或 .env）：DB_URL / DB_USERNAME / DB_PASSWORD
 *   DB_URL 必须指向白名单内的隔离库；指向 china 会被拒绝。
 */

import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import {
  EXIT,
  IsolationError,
  approvedDatabases,
  assertIsolatedDatabase,
  assertWritableStatement,
  execSelect,
  execUpdate,
  resolveSqlTarget
} from './lib/db-guard.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');

/* ============================================================
 * 0. 参数
 * ============================================================ */

const argv = process.argv.slice(2);

function flag(name) {
  return argv.includes(`--${name}`);
}

function option(name, fallback) {
  const hit = argv.find((a) => a.startsWith(`--${name}=`));
  return hit ? hit.slice(name.length + 3) : fallback;
}

const EXECUTE = flag('execute');
const SELF_TEST = flag('self-test');
const JSON_OUT = flag('json');
const BATCH = Number(option('batch', '1000'));
const MAX_BATCHES = Number(option('max-batches', '10'));
const OLDER_THAN_HOURS = Number(option('older-than-hours', '24'));

/* ============================================================
 * 1. .env（显式环境变量优先，不被文件覆盖）
 * ============================================================ */

function loadDotEnv() {
  const file = path.join(ROOT, '.env');
  if (!existsSync(file)) return 0;
  let loaded = 0;
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = /^\s*([A-Za-z0-9_]+)\s*=\s*(.*)$/.exec(line);
    if (!m) continue;
    const key = m[1];
    if (process.env[key] !== undefined) continue; // 显式环境变量优先
    process.env[key] = m[2].trim().replace(/^["']|["']$/g, '');
    loaded++;
  }
  return loaded;
}

/* ============================================================
 * 2. SQL 构造（集中一处，便于 self-test 断言）
 * ============================================================ */

/**
 * 过期条件：**严格小于** 现在减 N 小时。
 * 用 `INTERVAL ? HOUR` 而不是把时间算在 JS 里，避免应用与数据库时钟/时区不一致。
 * 注意 MySQL 的 `INTERVAL ? HOUR` 不接受占位符时，改为直接拼数字（已用 Number 校验过）。
 */
function expiryPredicate(hours) {
  return `expires_at < (NOW() - INTERVAL ${hours} HOUR)`;
}

function buildCountSql(hours) {
  return `SELECT COUNT(*) FROM revoked_token WHERE ${expiryPredicate(hours)}`;
}

function buildDeleteSql(hours, batch) {
  return `DELETE FROM revoked_token WHERE ${expiryPredicate(hours)} LIMIT ${batch}`;
}

/* ============================================================
 * 3. self-test（不连库，纯函数校验）
 * ============================================================ */

function selfTest() {
  const problems = [];
  const check = (ok, msg) => {
    if (!ok) problems.push(msg);
  };

  // ① 写语句形态必须被现有闸门接受
  try {
    assertWritableStatement(buildDeleteSql(24, 1000));
  } catch (e) {
    check(false, `DELETE 形态被拒：${e.reason || e.message}`);
  }

  // ② 未过期行不得出现在条件里（只允许 expires_at < ...）
  const sql = buildDeleteSql(24, 1000);
  check(/expires_at\s*</.test(sql), 'DELETE 必须只按 expires_at < 过滤');
  check(!/expires_at\s*>=/.test(sql), 'DELETE 不得包含 expires_at >= 条件');

  // ③ 必须带 WHERE（db-guard 也会拦，这里再确认一次）
  check(/\bwhere\b/i.test(sql), 'DELETE 必须带 WHERE');

  // ④ 必须带 LIMIT（分批）
  check(/\blimit\s+\d+/i.test(sql), 'DELETE 必须带 LIMIT 分批');

  // ⑤ 主库必须被白名单拒绝
  let mainRejected = false;
  try {
    assertIsolatedDatabase('china');
  } catch (e) {
    mainRejected = e instanceof IsolationError && e.reason === 'DB_IS_MAIN';
  }
  check(mainRejected, '主库 china 必须被 db-guard 拒绝（DB_IS_MAIN）');

  // ⑥ 白名单里的库必须能通过
  const approved = approvedDatabases();
  check(approved.includes('china_contract'), 'china_contract 必须在白名单内');

  // ⑦ 参数边界
  check(Number.isFinite(BATCH) && BATCH > 0 && BATCH <= 10000, '--batch 必须在 1..10000');
  check(Number.isFinite(OLDER_THAN_HOURS) && OLDER_THAN_HOURS >= 0, '--older-than-hours 必须 >= 0');

  const result = {
    ok: problems.length === 0,
    checks: 7,
    problems,
    sampleDeleteSql: sql,
    sampleCountSql: buildCountSql(OLDER_THAN_HOURS),
    approvedDatabases: approved
  };
  emit(result);
  return problems.length === 0 ? 0 : EXIT.CONFIG;
}

/* ============================================================
 * 4. 主流程
 * ============================================================ */

function emit(payload) {
  if (JSON_OUT) {
    process.stdout.write(`${JSON.stringify(payload)}\n`);
    return;
  }
  for (const [k, v] of Object.entries(payload)) {
    if (Array.isArray(v)) {
      console.log(`${k}:`);
      v.forEach((item) => console.log(`  - ${item}`));
    } else {
      console.log(`${k}: ${v}`);
    }
  }
}

function main() {
  if (SELF_TEST) {
    return selfTest();
  }

  if (!Number.isFinite(BATCH) || BATCH <= 0 || BATCH > 10000) {
    console.error('[cleanup] --batch 必须在 1..10000');
    return EXIT.CONFIG;
  }
  if (!Number.isFinite(OLDER_THAN_HOURS) || OLDER_THAN_HOURS < 0) {
    console.error('[cleanup] --older-than-hours 必须 >= 0');
    return EXIT.CONFIG;
  }

  loadDotEnv();

  let target;
  try {
    target = resolveSqlTarget();
    // 白名单闸：china / mysql / sys 等保留名在这里被拒绝
    assertIsolatedDatabase(target.database);
  } catch (e) {
    console.error(`[cleanup] 目标库校验失败：${e.reason || ''} ${e.message}`);
    console.error('[cleanup] 提示：DB_URL 必须指向 approved-isolated-dbs.txt 内的库；本脚本拒绝连主库 china');
    return e.exitCode || EXIT.ISOLATION;
  }

  // 运行前自报（不含口令）
  console.log('[cleanup] 目标:');
  console.log(`  host     = ${target.host}:${target.port}`);
  console.log(`  database = ${target.database}`);
  console.log(`  user     = ${target.user}`);
  console.log(`  mode     = ${EXECUTE ? 'EXECUTE（会删除）' : 'DRY-RUN（只读预览）'}`);
  console.log(`  条件     = expires_at < NOW() - INTERVAL ${OLDER_THAN_HOURS} HOUR`);
  console.log(`  批量     = ${BATCH} 行/批，最多 ${MAX_BATCHES} 批`);

  // 表不存在时给出明确提示，而不是抛原始 SQL 错误
  let expired;
  try {
    expired = Number(execSelect(target, buildCountSql(OLDER_THAN_HOURS)) || 0);
  } catch (e) {
    const msg = String(e.message || e);
    if (/doesn't exist|1146/i.test(msg)) {
      console.error('[cleanup] 表 revoked_token 不存在（V5 迁移未执行）。无需清理。');
      return EXIT.CONFIG;
    }
    console.error(`[cleanup] 统计失败：${msg}`);
    return EXIT.CONFIG;
  }

  console.log(`[cleanup] 待清理（已过期 ${OLDER_THAN_HOURS}h 以上）：${expired} 行`);

  if (!EXECUTE) {
    console.log('[cleanup] DRY-RUN 结束：未删除任何行。确认无误后加 --execute。');
    emit({ ok: true, mode: 'dry-run', database: target.database, expired, deleted: 0 });
    return 0;
  }

  if (expired === 0) {
    console.log('[cleanup] 无需删除。');
    emit({ ok: true, mode: 'execute', database: target.database, expired: 0, deleted: 0, batches: 0 });
    return 0;
  }

  // 分批删除。
  //
  // 为什么用"删除后再数一次"而不是解析 mysqlsh 的 affected rows：
  //   execUpdate 返回的是 mysqlsh 的文本（`Query OK, 1 row affected` 之类），
  //   不同版本/结果格式下措辞不同，直接 Number() 会得到 NaN → 统计成 0（实测踩过）。
  //   多一次 COUNT 的成本远低于"报表说删了 0 行、实际删了"的误导。
  let deleted = 0;
  let batches = 0;
  let remaining = expired;
  while (batches < MAX_BATCHES && remaining > 0) {
    execUpdate(target, buildDeleteSql(OLDER_THAN_HOURS, BATCH));
    batches++;
    const after = Number(execSelect(target, buildCountSql(OLDER_THAN_HOURS)) || 0);
    const removed = Math.max(0, remaining - after);
    deleted += removed;
    console.log(`[cleanup] 第 ${batches} 批删除 ${removed} 行（累计 ${deleted}，剩余 ${after}）`);
    remaining = after;
    if (removed === 0) break; // 没有进展就停，避免空转
  }

  if (remaining > 0) {
    console.log(`[cleanup] 未清完（已删 ${deleted}/${expired}，剩余 ${remaining}），可重复执行或调大 --max-batches。`);
  }
  emit({
    ok: true,
    mode: 'execute',
    database: target.database,
    expired,
    deleted,
    batches,
    remaining,
    finished: remaining === 0
  });
  return 0;
}

process.exit(main());
