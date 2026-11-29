#!/usr/bin/env node
/**
 * 验收工具数据库/HTTP 隔离守卫（唯一实现，禁止各脚本自行解析 DB_URL）
 * ============================================================================
 *
 * 背景：九组验收工具历史上各自解析 `.env` 的 `DB_URL`，其中 p2-product-manage.mjs
 * 在解析失败时会**静默回退到开发主库 china**，p3 解析失败则静默跳过清理。
 * 两者都属于"失败开放"（fail-open）：一旦环境变量缺失/写错，验收工具就会直接写主库。
 *
 * 本模块的原则：
 *   1) **fail-closed**：任何无法确定的连接目标一律抛错，不猜、不回退、不 try/catch 吞掉；
 *   2) **单一来源**：库名白名单在 `approved-isolated-dbs.txt`，Node 与 Shell 共用；
 *   3) **运行期自证**：SQL 侧用 `SELECT DATABASE()` 核对实际库，HTTP 侧用隔离运行器
 *      落盘的 attestation（含应用侧 jdbcUrl 自证）核对目标实例；
 *   4) **不做安全边界承诺**：attestation 只防"配错"，不防"本机恶意伪造"（同一用户可写）。
 *      这一点在交付文档里明确写了，不要当成沙箱。
 *
 * 不引入任何依赖：只用 node 内置模块，纯函数可单测（tests 见 ./__tests__/）。
 */

import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));

/* ============================================================
 * 0. 常量与错误类型
 * ============================================================ */

/** 开发主库名：任何验收工具都不得直连/直写。 */
export const MAIN_DATABASE = 'china';

/** 系统库：既不是业务库也不是隔离库。 */
export const SYSTEM_DATABASES = Object.freeze([
  'mysql', 'information_schema', 'performance_schema', 'sys'
]);

/** 进程退出码（脚本各处统一用这三个，便于 CI 与人工判断失败原因）。 */
export const EXIT = Object.freeze({
  /** 参数/配置缺失或格式错误（含"没给 base"这类用法问题） */
  CONFIG: 2,
  /** 无法证明目标是隔离库（缺 attestation / 实例不匹配 / 库未批准） */
  ISOLATION: 3,
  /** 目标库连接成功但身份不符（SELECT DATABASE() 与预期不一致） */
  IDENTITY: 4
});

export class IsolationError extends Error {
  /**
   * @param {string} reason 机器可读原因（测试按它断言，改动需同步测试）
   * @param {string} message 人读说明
   * @param {{hints?: string[], exitCode?: number}} [opts]
   */
  constructor(reason, message, opts = {}) {
    super(message);
    this.name = 'IsolationError';
    this.reason = reason;
    this.hints = opts.hints || [];
    this.exitCode = opts.exitCode || EXIT.ISOLATION;
  }
}

/* ============================================================
 * 1. 批准清单（Node / Shell 共用的唯一事实来源）
 * ============================================================ */

const APPROVED_FILE = path.join(HERE, 'approved-isolated-dbs.txt');

/**
 * 读取批准清单。解析口径：去 BOM、忽略空行与 `#` 注释、去行尾空白。
 * Shell 侧（isolated-runtime.sh）必须保持同一口径。
 * @returns {string[]}
 */
export function loadApprovedDatabases(file = APPROVED_FILE) {
  const text = readFileSync(file, 'utf8').replace(/^\uFEFF/, '');
  const out = [];
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    out.push(line);
  }
  return out;
}

const APPROVED = new Set(loadApprovedDatabases());

/** 供 CLI/文档展示（只读副本）。 */
export function approvedDatabases() {
  return [...APPROVED];
}

/* ============================================================
 * 2. 库名合法性（fail-closed 的第一道闸）
 * ============================================================ */

const DB_NAME_RE = /^[a-z][a-z0-9_]{1,63}$/;

/**
 * 校验"这是一个被批准的隔离库名"。
 *
 * 拒绝面（每条都有对应测试）：
 *   · 空值 / 非字符串 / 纯空白；
 *   · 大小写绕过（`China`、`CHINA_P2_ISO`）——MySQL 在部分平台对库名大小写不敏感，
 *     放行等于给出绕过通道，因此一律要求全小写；
 *   · 特殊字符（反引号、引号、分号、斜杠、反斜杠、逗号、括号、`%`、空白）；
 *   · JDBC 参数拼接（`china_p2_iso?useSSL=false`）——库名不是 URL；
 *   · 开发主库与系统库；
 *   · 不在批准清单内（拼写错误的隔离库名也在此拦下）。
 *
 * @param {string} name
 * @returns {string} 原样返回（已确认合法）
 */
export function assertIsolatedDatabase(name) {
  if (typeof name !== 'string') {
    throw new IsolationError('DB_NAME_NOT_STRING', `库名必须是字符串，实际=${typeof name}`, {
      hints: ['从 DB_URL 解析出的库名应为字符串']
    });
  }
  if (name.length === 0) {
    throw new IsolationError('DB_NAME_EMPTY', '库名为空（DB_URL 缺少 /<db> 段）', {
      hints: ['DB_URL 必须形如 jdbc:mysql://127.0.0.1:3306/china_p2_iso']
    });
  }
  if (name !== name.trim()) {
    throw new IsolationError('DB_NAME_WHITESPACE', `库名首尾含空白：${JSON.stringify(name)}`, {
      hints: ['粘贴 DB_URL 时常带入行尾空格；请修正 .env']
    });
  }
  if (/\s/.test(name)) {
    throw new IsolationError('DB_NAME_WHITESPACE', `库名含空白字符：${JSON.stringify(name)}`);
  }
  if (name !== name.toLowerCase()) {
    throw new IsolationError('DB_NAME_CASE', `库名必须全小写（拒绝大小写绕过）：${name}`, {
      hints: ['MySQL 库名在部分文件系统上大小写不敏感，混用会被当成同一个库']
    });
  }
  if (!DB_NAME_RE.test(name)) {
    throw new IsolationError('DB_NAME_CHARSET', `库名含非法字符：${name}（只允许 a-z0-9_，且以字母开头）`, {
      hints: ['不接受 JDBC 参数、反引号、引号、分号、斜杠等任何拼接']
    });
  }
  if (name === MAIN_DATABASE) {
    throw new IsolationError('DB_IS_MAIN', `拒绝使用开发主库 ${MAIN_DATABASE}`, {
      hints: ['验收工具只允许连隔离库，见 scripts/lib/approved-isolated-dbs.txt']
    });
  }
  if (SYSTEM_DATABASES.includes(name)) {
    throw new IsolationError('DB_IS_SYSTEM', `拒绝使用系统库 ${name}`);
  }
  if (!APPROVED.has(name)) {
    throw new IsolationError('DB_NOT_APPROVED', `库名 ${name} 不在批准清单内`, {
      hints: [
        `批准清单：scripts/lib/approved-isolated-dbs.txt（当前 ${APPROVED.size} 条）`,
        '新增隔离库需先在该文件登记并评审；拼写错误会在这一步被拦下'
      ]
    });
  }
  return name;
}

/* ============================================================
 * 3. DB_URL 解析（替代 p2 的"解析失败回退 china"）
 * ============================================================ */

/** 形如 jdbc:mysql://host:port/db?params 的严格解析；任何不满足即抛错。 */
const JDBC_RE = /^jdbc:mysql:\/\/(\[[0-9a-fA-F:.]+\]|[A-Za-z0-9.-]+):(\d{1,5})\/([^/?#]*)(\?[^#]*)?$/;

/**
 * 解析 JDBC URL，**不做任何默认值填充**。
 *
 * 历史缺陷对照（p2-product-manage.mjs 修复前）：
 *   const m = /jdbc:mysql:\/\/([^:/]+):(\d+)\/([^?]+)/.exec(url);
 *   db: m ? m[3] : 'china'        ← 解析失败 = 连主库
 *   host: m ? m[1] : '127.0.0.1'  ← 解析失败 = 连本机默认实例
 * 现在：解析失败 = 抛错退出，没有宿主/端口/库名默认值。
 *
 * @param {string} raw
 * @returns {{host: string, port: string, database: string, jdbcUrl: string}}
 */
export function parseJdbcUrl(raw) {
  if (typeof raw !== 'string' || raw.length === 0) {
    throw new IsolationError('DB_URL_MISSING', 'DB_URL 缺失或为空', {
      hints: ['在 .env 或环境变量中显式配置 DB_URL=jdbc:mysql://127.0.0.1:3306/china_p2_iso']
    });
  }
  if (raw !== raw.trim()) {
    throw new IsolationError('DB_URL_WHITESPACE', 'DB_URL 首尾含空白', {
      hints: ['`.env` 里 DB_URL 行尾可能带了空格/回车']
    });
  }
  if (/\s/.test(raw)) {
    throw new IsolationError('DB_URL_WHITESPACE', 'DB_URL 含空白字符', {
      hints: ['不要把多个值粘在一行，也不要用空格分隔参数']
    });
  }
  if (!raw.toLowerCase().startsWith('jdbc:mysql://')) {
    throw new IsolationError('DB_URL_SCHEME', `DB_URL 不是 jdbc:mysql:// 开头：${raw.slice(0, 40)}`, {
      hints: ['只接受 JDBC MySQL URL；不支持 mysql://、jdbc:mariadb:// 等变体']
    });
  }
  const m = JDBC_RE.exec(raw);
  if (!m) {
    throw new IsolationError('DB_URL_FORMAT', 'DB_URL 无法解析（需 host:port/database 三段齐全）', {
      hints: [
        '期望格式：jdbc:mysql://127.0.0.1:3306/china_p2_iso?useUnicode=true&serverTimezone=Asia/Shanghai',
        '缺端口、缺库名、库名段含额外 / 都会被拒绝'
      ]
    });
  }
  const [, host, port, database] = m;
  const portNum = Number(port);
  if (!Number.isInteger(portNum) || portNum < 1 || portNum > 65535) {
    throw new IsolationError('DB_URL_PORT', `DB_URL 端口非法：${port}`);
  }
  if (database.length === 0) {
    throw new IsolationError('DB_NAME_EMPTY', 'DB_URL 的库名段为空', {
      hints: ['jdbc:mysql://host:port/ 后面必须跟库名，不能留空']
    });
  }
  assertIsolatedDatabase(database);
  return { host, port: String(portNum), database, jdbcUrl: raw };
}

/**
 * 从环境变量解析出可用的隔离库连接目标。
 * 缺 DB_URL / 格式错 / 主库 / 未批准 —— 全部抛错，**没有回退分支**。
 *
 * @param {{env?: Record<string,string|undefined>}} [opts]
 * @returns {{host: string, port: string, database: string, user: string, password: string}}
 */
export function resolveSqlTarget({ env = process.env } = {}) {
  const parsed = parseJdbcUrl(env.DB_URL);
  return {
    host: parsed.host,
    port: parsed.port,
    database: parsed.database,
    user: env.DB_USERNAME || 'root',
    password: env.DB_PASSWORD || ''
  };
}

/* ============================================================
 * 4. MySQL 执行（身份自证 + 只读闸）
 * ============================================================ */

function mysqlBinary() {
  const candidates = [
    process.env.MYSQL_BIN,
    'D:/MySQL Server 8.0/bin/mysql.exe',
    'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe'
  ].filter(Boolean);
  return candidates.find((p) => existsSync(p)) || 'mysql';
}

const identityVerified = new Set();
const targetKey = (t) => `${t.host}:${t.port}/${t.database}`;

function runMysql(target, sql, extra = []) {
  // 关键：库名走独立 argv（--database=），不拼进 SQL/URL，也不经过 shell。
  return execFileSync(
    mysqlBinary(),
    [
      '-h', target.host, '-P', target.port, '-u', target.user,
      `--database=${target.database}`,
      '-N', '-B', '--default-character-set=utf8mb4',
      ...extra, '-e', sql
    ],
    { env: { ...process.env, MYSQL_PWD: target.password }, encoding: 'utf8' }
  ).trim();
}

/**
 * 运行期数据库身份自证：确认服务端实际选中的库 == 预期隔离库。
 * 只在同一进程内对同一目标做一次（结果缓存），失败不缓存。
 *
 * @param {{host: string, port: string, database: string, user: string, password: string}} target
 * @returns {{database: string}}
 */
export function assertMysqlIdentity(target) {
  const key = targetKey(target);
  if (identityVerified.has(key)) return { database: target.database };
  const actual = runMysql(target, 'SELECT DATABASE();').trim();
  if (actual.toLowerCase() !== target.database) {
    throw new IsolationError(
      'DB_IDENTITY_MISMATCH',
      `数据库身份不符：预期 ${target.database}，服务端返回 ${actual || '(空)'}`,
      { exitCode: EXIT.IDENTITY, hints: ['检查 DB_URL 与 mysql 客户端默认库是否被 --database 覆盖'] }
    );
  }
  identityVerified.add(key);
  return { database: actual };
}

/* ============================================================
 * 4.1 SQL 语句形态闸（只读 / 写入）
 * ============================================================ */

/**
 * 语句首关键字必须落在这三个里。
 *
 * 为什么**去掉 EXPLAIN**：MySQL 8.0.18+ 的 `EXPLAIN ANALYZE <DML>` 会**真实执行**内层语句
 * （`EXPLAIN ANALYZE DELETE FROM product` 就是一次删除）。原先的 `^\s*(select|...|explain)`
 * 前缀放行等于给写入留了后门。现有调用方没有任何一处需要 EXPLAIN，因此直接收窄。
 */
const READ_ONLY_HEAD = new Set(['select', 'show', 'describe', 'desc']);

/**
 * 只读语句里带副作用的子句：写文件、加锁。
 * 前缀正则管不了这些，必须单独拦。
 */
const READ_ONLY_FORBIDDEN = [
  { re: /\binto\s+(outfile|dumpfile)\b/i, reason: 'SQL_SIDE_EFFECT', what: 'INTO OUTFILE / DUMPFILE（写服务器文件）' },
  { re: /\bfor\s+update\b/i, reason: 'SQL_SIDE_EFFECT', what: 'FOR UPDATE（加排他锁）' },
  { re: /\bfor\s+share\b/i, reason: 'SQL_SIDE_EFFECT', what: 'FOR SHARE（加共享锁）' },
  { re: /\block\s+in\s+share\s+mode\b/i, reason: 'SQL_SIDE_EFFECT', what: 'LOCK IN SHARE MODE（加锁读）' }
];

/** 写语句里明确禁止的 DDL / 破坏性动作（首关键字判定后仍再扫一遍，防拼接绕过）。 */
const WRITE_FORBIDDEN = [
  { re: /\b(drop|truncate|rename|create|alter|grant|revoke)\b/i, reason: 'SQL_DDL_FORBIDDEN', what: 'DDL（DROP/TRUNCATE/CREATE/ALTER/RENAME/GRANT/REVOKE）' },
  { re: /\block\s+tables?\b/i, reason: 'SQL_DDL_FORBIDDEN', what: 'LOCK TABLES' }
];

const MULTI_STATEMENT = /;\s*\S/;

/**
 * 去掉字符串字面量后的"代码骨架"，用于关键字扫描。
 * 目的：避免 `WHERE note='drop'` 这类**值里带关键字**的误判；
 * 但 WHERE 判定仍用原句（否则 `SET a='x' WHERE ...` 会被误删条件）。
 */
function codeSkeleton(text) {
  return String(text).replace(/'(?:[^']|'')*'/g, "''").replace(/"[^"]*"/g, '""');
}

/** 首关键字（去 BOM/空白；遇到 `(` 或注释包裹直接判失败，宁可拒绝也不猜）。 */
function headKeyword(text) {
  const m = /^\s*([a-zA-Z]+)\b/.exec(String(text).replace(/^\uFEFF/, ''));
  return m ? m[1].toLowerCase() : '';
}

/**
 * 只读语句形态校验（纯函数，不连库 —— 供 execSelect 与单测共用）。
 *
 * 三道闸（缺一不可）：
 *   ① 首关键字 ∈ {SELECT, SHOW, DESCRIBE, DESC}（**不含 EXPLAIN**）；
 *   ② 不含 INTO OUTFILE/DUMPFILE、FOR UPDATE/SHARE、LOCK IN SHARE MODE；
 *   ③ 单语句（`;` 后不得再有内容）。
 *
 * 任何一道不过都在**连接数据库之前**抛错，不会产生副作用。
 *
 * @param {string} sql
 * @returns {string} 原样返回（已确认是只读形态）
 */
export function assertReadOnlyStatement(sql) {
  const text = String(sql || '');
  const head = headKeyword(text);
  if (!READ_ONLY_HEAD.has(head)) {
    throw new IsolationError('SQL_NOT_SELECT', `只允许只读语句（SELECT/SHOW/DESCRIBE），收到首关键字「${head || '(空)'}」`, {
      hints: [
        'EXPLAIN 不在白名单内：EXPLAIN ANALYZE 会真实执行内层 DML',
        `语句片段：${text.slice(0, 60)}`
      ]
    });
  }
  for (const rule of READ_ONLY_FORBIDDEN) {
    if (rule.re.test(codeSkeleton(text))) {
      throw new IsolationError(rule.reason, `只读语句含副作用子句：${rule.what}`, {
        hints: [`语句片段：${text.slice(0, 60)}`]
      });
    }
  }
  if (MULTI_STATEMENT.test(text)) {
    throw new IsolationError('SQL_MULTI_STATEMENT', '拒绝多语句（分号后仍有内容）');
  }
  return text;
}

/** 执行只读语句（先过形态闸，再自证身份，最后执行）。 */
export function execSelect(target, sql) {
  const text = assertReadOnlyStatement(sql);
  assertMysqlIdentity(target);
  return runMysql(target, text, ['--batch']);
}

/**
 * 写语句形态校验（纯函数，不连库）。
 *
 * 只放行三类**当前确有调用方**的形态（逐个核对过 p0/p1/p2/p3）：
 *   · `UPDATE <table> SET ... WHERE ...`（p0 状态改写、p1 成员状态回滚、p2/p3 软删）
 *   · `DELETE FROM <table> WHERE ...`（p0 角色/会话清理、p1 夹具删除）
 *   · `INSERT [IGNORE] INTO <table> ...`（p0 角色/会话夹具、p1 店铺夹具）
 *
 * 明确拒绝：DDL（DROP/TRUNCATE/CREATE/ALTER/RENAME/GRANT/REVOKE）、
 * 无 WHERE 的 UPDATE/DELETE（全表改写）、多语句。
 * 更宽的范围（例如允许改表结构）需要单独评审，不在这里开口子。
 *
 * @param {string} sql
 * @returns {string} 原样返回（已确认是允许的写入形态）
 */
export function assertWritableStatement(sql) {
  const text = String(sql || '');

  if (MULTI_STATEMENT.test(text)) {
    throw new IsolationError('SQL_MULTI_STATEMENT', '拒绝多语句写（分号后仍有内容）', {
      hints: ['夹具与清理都只允许单条语句；需要多条就多次调用']
    });
  }
  for (const rule of WRITE_FORBIDDEN) {
    if (rule.re.test(codeSkeleton(text))) {
      throw new IsolationError(rule.reason, `写语句含禁止动作：${rule.what}`);
    }
  }

  const head = headKeyword(text);
  if (head === 'insert') {
    if (!/^\s*insert\s+(ignore\s+)?into\s+\S+/i.test(text)) {
      throw new IsolationError('SQL_WRITE_SHAPE', 'INSERT 只允许 `INSERT [IGNORE] INTO <table>` 形态');
    }
  } else if (head === 'update') {
    if (!/^\s*update\s+\S+\s+set\s/i.test(text)) {
      throw new IsolationError('SQL_WRITE_SHAPE', 'UPDATE 只允许 `UPDATE <table> SET ...` 形态');
    }
    if (!/\bwhere\b/i.test(text)) {
      throw new IsolationError('SQL_WRITE_NO_WHERE', '拒绝无 WHERE 的 UPDATE（会改写整表）', {
        hints: [`语句片段：${text.slice(0, 60)}`]
      });
    }
  } else if (head === 'delete') {
    if (!/^\s*delete\s+from\s+\S+/i.test(text)) {
      throw new IsolationError('SQL_WRITE_SHAPE', 'DELETE 只允许 `DELETE FROM <table> ...` 形态');
    }
    if (!/\bwhere\b/i.test(text)) {
      throw new IsolationError('SQL_WRITE_NO_WHERE', '拒绝无 WHERE 的 DELETE（会清空整表）', {
        hints: [`语句片段：${text.slice(0, 60)}`]
      });
    }
  } else {
    throw new IsolationError('SQL_WRITE_FORBIDDEN', `写通道只允许 UPDATE/DELETE/INSERT，收到首关键字「${head || '(空)'}」`, {
      hints: ['DDL 与其它形态需要独立评审，不在验收工具里开口子']
    });
  }
  return text;
}

/** 执行写语句（先过形态闸 → 目标库白名单 → 身份自证）。 */
export function execUpdate(target, sql) {
  assertIsolatedDatabase(target.database);
  const text = assertWritableStatement(sql);
  assertMysqlIdentity(target);
  return runMysql(target, text);
}

/* ============================================================
 * 5. HTTP 目标校验（应用实例必须跑在隔离库上）
 * ============================================================ */

const LOOPBACK_HOSTS = new Set(['127.0.0.1', 'localhost', '::1', '[::1]']);

export function isLoopbackHost(host) {
  return LOOPBACK_HOSTS.has(String(host || '').toLowerCase());
}

/**
 * 解析验收工具的 base URL：**没有默认值**。
 *
 * 历史缺陷：九组脚本都写着 `|| 'http://127.0.0.1:8080'`，
 * 即"忘了给地址"就打到本机开发实例（连的是 china）——这正是审计里的核心风险。
 * 现在：没给就抛 CONFIG 错；给了但不是 http(s)、带路径、非回环地址，同样拒绝。
 *
 * @param {string} raw
 * @param {{label?: string}} [opts]
 */
export function parseBaseUrl(raw, { label = 'BASE' } = {}) {
  if (typeof raw !== 'string' || raw.trim() === '') {
    throw new IsolationError('BASE_MISSING', `未提供 ${label}（目标应用地址）`, {
      exitCode: EXIT.CONFIG,
      hints: [
        '本工具不再回退到 127.0.0.1:8080——那台实例连的通常是开发主库 china',
        '请用已批准的隔离库实例地址启动脚本后再运行'
      ]
    });
  }
  const value = raw.replace(/\/+$/, '');
  let url;
  try {
    url = new URL(value);
  } catch {
    throw new IsolationError('BASE_FORMAT', `${label} 不是合法 URL：${raw}`, { exitCode: EXIT.CONFIG });
  }
  if (!/^https?:$/.test(url.protocol)) {
    throw new IsolationError('BASE_PROTOCOL', `${label} 只允许 http/https：${raw}`, { exitCode: EXIT.CONFIG });
  }
  if (url.username || url.password) {
    throw new IsolationError('BASE_CREDENTIALS', `${label} 不得内嵌账号口令`, { exitCode: EXIT.CONFIG });
  }
  if (url.pathname !== '/' || url.search || url.hash) {
    throw new IsolationError('BASE_HAS_PATH', `${label} 只能是协议+主机+端口，不带路径/参数：${raw}`, {
      exitCode: EXIT.CONFIG,
      hints: ['脚本内部会自行拼 /api/v1；带路径会让拼接结果不可预期']
    });
  }
  if (!isLoopbackHost(url.hostname)) {
    throw new IsolationError('BASE_NOT_LOOPBACK', `${label} 指向非回环主机 ${url.hostname}，无法证明其数据库已隔离`, {
      hints: ['验收工具只允许打本机隔离实例；远端实例请在本机用同一隔离库启动']
    });
  }
  if (!url.port) {
    throw new IsolationError('BASE_NO_PORT', `${label} 必须显式带端口（避免落到默认 80/443 上的其它实例）`, {
      exitCode: EXIT.CONFIG
    });
  }
  return { base: `${url.protocol}//${url.hostname}:${url.port}`, host: url.hostname, port: url.port };
}

/** attestation 落盘路径（隔离运行器写、验收工具读）。 */
export function attestationFile() {
  return process.env.ZHICHI_ISOLATION_ATTESTATION
    || path.resolve(HERE, '..', '..', 'var', 'isolated-run', 'attestation.json');
}

const DEFAULT_MAX_AGE_MS = 2 * 60 * 60 * 1000;

/**
 * 进程存活探针：**平台相关**，这是已知限制，不是遗漏。
 *
 * POSIX 下 `$!` 与 Node 的 pid 同源，`kill(pid,0)` 可判定存活；
 * Windows 下 Git Bash 的 `$!` 是 shell 层 pid，Node 的 process.kill 认的是 Windows PID，
 * 两者不同源 —— 强行校验会把"实例明明在跑"误判成"进程已退出"。
 * 因此默认：POSIX 校验、Windows 不校验，改由「短时效 + 退出即删 attestation」兜底。
 */
const PID_CHECK_SUPPORTED = process.platform !== 'win32';

/** 读取 attestation；缺失/损坏返回 null（由调用方决定拒绝）。 */
export function readAttestation(file = attestationFile()) {
  try {
    if (!existsSync(file)) return null;
    return JSON.parse(readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

function pidAlive(pid) {
  if (!Number.isInteger(pid) || pid <= 0) return false;
  try {
    process.kill(pid, 0);
    return true;
  } catch (e) {
    return e.code === 'EPERM';
  }
}

/**
 * 校验 attestation 是否足以证明"该 base 指向的应用实例使用隔离库"。
 *
 * 要求七项同时成立（任一不成立即拒绝，不降级）：
 *   ① database 通过白名单校验；
 *   ② attestation 内 jdbcUrl 解析出的库名 == database（自洽）；
 *   ③ 应用端口 == base 端口；
 *   ④ 应用主机与 base 主机同为回环；
 *   ⑤ 应用侧自证：Hikari 运行期 jdbcUrl 中的库名 == database；
 *   ⑥ SQL 侧自证：SELECT DATABASE() == database；
 *   ⑦ 实例仍在运行（pid 存活）且未过期。
 *
 * @param {object|null} att
 * @param {{base: string, now?: number, maxAgeMs?: number, requirePidAlive?: boolean}} opts
 */
export function verifyAttestation(att, {
  base, now = Date.now(), maxAgeMs = DEFAULT_MAX_AGE_MS, requirePidAlive = PID_CHECK_SUPPORTED
} = {}) {
  if (!att || typeof att !== 'object') {
    throw new IsolationError('ATTESTATION_MISSING', '没有找到隔离实例的运行期自证文件（attestation）', {
      hints: [
        `期望路径：${attestationFile()}（可用 ZHICHI_ISOLATION_ATTESTATION 覆盖）`,
        '请先启动已批准的隔离库实例，再传入该实例地址运行脚本'
      ]
    });
  }
  if (att.version !== 1) {
    throw new IsolationError('ATTESTATION_VERSION', `attestation 版本不支持：${att.version}`);
  }
  const db = assertIsolatedDatabase(att.database);

  const parsed = parseJdbcUrl(att.jdbcUrl);
  if (parsed.database !== db) {
    throw new IsolationError('ATTESTATION_DB_MISMATCH', `attestation 自相矛盾：database=${db} 而 jdbcUrl 指向 ${parsed.database}`);
  }

  const target = parseBaseUrl(base);
  if (String(att.appPort) !== String(target.port)) {
    throw new IsolationError(
      'ATTESTATION_PORT_MISMATCH',
      `目标端口与隔离实例不符：base=${target.port}，隔离实例=${att.appPort}（库 ${db}）`,
      { hints: ['同一个端口可能被另一个（连主库的）实例占用，请确认没有打错地址'] }
    );
  }
  if (!isLoopbackHost(att.appHost)) {
    throw new IsolationError('ATTESTATION_HOST', `隔离实例主机不是回环地址：${att.appHost}`);
  }

  const ev = att.evidence || {};
  const appDb = ev.appDatasource && ev.appDatasource.database;
  if (appDb !== db) {
    throw new IsolationError(
      'ATTESTATION_APP_PROOF',
      `应用侧 jdbcUrl 自证缺失或不符：期望 ${db}，实际 ${appDb || '(未取得)'}`,
      { hints: ['启动实例时必须开启 com.zaxxer.hikari=DEBUG，运行器会从日志抽取实际 jdbcUrl'] }
    );
  }
  const sqlDb = ev.sqlIdentity && ev.sqlIdentity.database;
  if (sqlDb !== db) {
    throw new IsolationError(
      'ATTESTATION_SQL_PROOF',
      `SQL 侧 SELECT DATABASE() 自证缺失或不符：期望 ${db}，实际 ${sqlDb || '(未取得)'}`
    );
  }

  const startedAt = Date.parse(att.startedAt || '');
  if (!Number.isFinite(startedAt)) {
    throw new IsolationError('ATTESTATION_TIMESTAMP', 'attestation 缺少合法 startedAt');
  }
  if (now - startedAt > maxAgeMs) {
    throw new IsolationError('ATTESTATION_STALE', `attestation 已过期（启动于 ${att.startedAt}）`, {
      hints: ['重新启动隔离实例再跑；旧文件不自动继承，避免误用上一次的库']
    });
  }
  if (requirePidAlive && !pidAlive(Number(att.pid))) {
    throw new IsolationError('ATTESTATION_PID_DEAD', `隔离实例进程 ${att.pid} 已不在运行`, {
      hints: ['实例已退出，说明 base 上的响应可能来自其它进程；请重启隔离实例']
    });
  }  return { database: db, port: String(att.appPort), pid: Number(att.pid), startedAt: att.startedAt };
}

/**
 * 验收工具的统一入口：给定 base，证明它背后是隔离库。
 * 失败即抛 IsolationError，调用方用 `failClosed()` 转成非 0 退出。
 *
 * @param {{base: string, purpose?: string}} opts
 */
export function requireIsolatedHttpTarget({ base, purpose = '验收工具' }) {
  const target = parseBaseUrl(base);
  const att = readAttestation();
  const proof = verifyAttestation(att, { base: target.base });
  return { ...target, database: proof.database, attestation: att, purpose };
}

/**
 * HTTP 通道与 SQL 通道必须指向同一个隔离库。
 *
 * 审计发现的典型错配：脚本打 18080（隔离实例，用 china_p2_iso），
 * 但 .env 的 DB_URL 还是 .../china —— HTTP 写入落隔离库、SQL 清理落主库，
 * 表面上"巡检有清理"，实际删的是开发库的行。
 *
 * @param {string} httpDatabase attestation 里的库名
 * @param {string} sqlDatabase  DB_URL 解析出的库名
 * @param {{script?: string}} [opts]
 */
export function assertSameDatabase(httpDatabase, sqlDatabase, { script = '验收工具' } = {}) {
  if (httpDatabase !== sqlDatabase) {
    throw new IsolationError(
      'HTTP_SQL_DB_MISMATCH',
      `${script}：HTTP 目标实例用库 ${httpDatabase}，而 SQL 通道用库 ${sqlDatabase}（两条通道不一致）`,
      {
        hints: [
          'HTTP 写入会落在 A 库、SQL 清理落在 B 库，等于没有真正隔离',
          '让 .env 的 DB_URL 指向同一个隔离库，或用 --sql-db 显式声明（仅限批准清单内）'
        ]
      }
    );
  }
  return true;
}

/* ============================================================
 * 6. CLI 失败收口
 * ============================================================ */

/** 结构化打印 + 以确定退出码终止进程（不吞异常、不降级运行）。 */
export function failClosed(scriptName, err) {
  const isIsolation = err instanceof IsolationError;
  const code = isIsolation ? err.exitCode : EXIT.ISOLATION;
  console.error('');
  console.error(`✗ ${scriptName} 拒绝执行：${err && err.message ? err.message : err}`);
  if (isIsolation && err.reason) console.error(`  原因码：${err.reason}`);
  if (isIsolation && err.hints && err.hints.length) {
    for (const h of err.hints) console.error(`  · ${h}`);
  }
  console.error(`  退出码：${code}（2=配置/用法  3=隔离无法证明  4=数据库身份不符）`);
  process.exit(code);
}

/**
 * 给验收脚本准备一个"先证明、再执行"的包装：
 *   const guard = requireWriteTarget({ script: 'p2-product-manage.mjs', base: BASE });
 *   guard.ok 为 true 才会继续；否则 failClosed 直接退出。
 *
 * @param {{script: string, base: string, purpose?: string, writes?: boolean}} opts
 */
export function requireWriteTarget({ script, base, purpose, writes = true }) {
  try {
    const t = requireIsolatedHttpTarget({ base, purpose });
    return {
      ok: true,
      database: t.database,
      base: t.base,
      writes,
      banner: `目标 ${t.base} → 隔离库 ${t.database}（attestation pid=${t.attestation.pid}）`
    };
  } catch (e) {
    failClosed(script, e);
    return { ok: false };  // 理论不可达
  }
}
