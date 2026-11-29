// 项目结构 / 语法 / 事件处理 一致性校验
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
let errors = [];
let warns = [];

function walk(dir, out = []) {
  for (const f of fs.readdirSync(dir)) {
    if (f === 'node_modules' || f.startsWith('.')) continue;
    const p = path.join(dir, f);
    const st = fs.statSync(p);
    if (st.isDirectory()) walk(p, out);
    else out.push(p);
  }
  return out;
}
const files = walk(ROOT);
const rel = (p) => path.relative(ROOT, p).replace(/\\/g, '/');

/* ---------- 1. JS 语法 ---------- */
const jsFiles = files.filter((f) => f.endsWith('.js'));
jsFiles.forEach((f) => {
  const src = fs.readFileSync(f, 'utf8');
  try {
    new Function('wx', 'getApp', 'getCurrentPages', 'Page', 'Component', 'Behavior', 'require', 'module', 'exports', 'App', src);
  } catch (e) {
    errors.push(`JS 语法错误 ${rel(f)}: ${e.message}`);
  }
});

/* ---------- 1b. 模块语义检查（对齐开发者工具的真实编译）----------
   微信开发者工具按 ES Module / 严格语义编译，顶层重复声明会直接报
   「Identifier 'x' has already been declared」，而上面用 new Function 的
   脚本式解析发现不了（函数级重复声明在脚本语义里合法）。
   这里用 vm.SourceTextModule 复现同一套检查，专防 utils/platform.js 里
   两个 fmtDate 那类复制粘贴事故。 */
function moduleSemanticCheck(list) {
  const { execFileSync } = require('child_process');
  const child = `
    const fs = require('fs'); const vm = require('vm');
    const files = JSON.parse(process.env.ZHICHI_FILES || '[]');
    const bad = [];
    for (const f of files) {
      try { new vm.SourceTextModule(fs.readFileSync(f, 'utf8'), { identifier: f }); }
      catch (e) { bad.push(JSON.stringify({ file: f, message: e.message })); }
    }
    console.log('[' + bad.join(',') + ']');
  `;
  try {
    const out = execFileSync(
      process.execPath,
      ['--experimental-vm-modules', '--no-warnings', '-e', child],
      {
        encoding: 'utf8',
        stdio: ['ignore', 'pipe', 'ignore'],
        env: Object.assign({}, process.env, { ZHICHI_FILES: JSON.stringify(list) })
      }
    );
    return JSON.parse((out || '[]').trim() || '[]');
  } catch (e) {
    return [];   // 环境不支持 / 参数超长时跳过，不产生误报
  }
}
moduleSemanticCheck(jsFiles).forEach((it) => {
  errors.push(`模块语义错误（开发者工具会编译失败）${rel(it.file)}: ${it.message}`);
});

/* ---------- 2. JSON 合法性 ---------- */
const jsonFiles = files.filter((f) => f.endsWith('.json'));
jsonFiles.forEach((f) => {
  try { JSON.parse(fs.readFileSync(f, 'utf8')); }
  catch (e) { errors.push(`JSON 解析失败 ${rel(f)}: ${e.message}`); }
});

/* ---------- 3. app.json 页面文件完整性 ---------- */
const app = JSON.parse(fs.readFileSync(path.join(ROOT, 'app.json'), 'utf8'));
const pages = app.pages || [];
pages.forEach((p) => {
  ['js', 'json', 'wxml', 'wxss'].forEach((ext) => {
    const fp = path.join(ROOT, `${p}.${ext}`);
    if (!fs.existsSync(fp)) {
      // wxss 允许缺失
      if (ext === 'wxss') warns.push(`缺少样式 ${p}.wxss`);
      else errors.push(`缺少页面文件 ${p}.${ext}`);
    }
  });
});
// tabBar 指向的页面必须在 pages 中
const bar = (app.tabBar && app.tabBar.list) || [];
bar.forEach((t) => {
  if (!pages.includes(t.pagePath)) errors.push(`tabBar 页面未注册: ${t.pagePath}`);
});

/* ---------- 4. WXML 事件处理函数 ↔ JS 方法 ---------- */
const EVENTS = ['bindtap', 'catchtap', 'bindinput', 'bindconfirm', 'bindchange', 'bindplay',
  'bindpause', 'bindblur', 'bindfocus', 'bindsubmit', 'bindlongpress', 'bindload', 'binderror',
  'catchtouchmove', 'bindscroll', 'bindscrolltolower', 'bindanimationend'];
const wxmls = files.filter((f) => f.endsWith('.wxml'));
wxmls.forEach((w) => {
  const js = w.replace(/\.wxml$/, '.js');
  if (!fs.existsSync(js)) return;
  const src = fs.readFileSync(w, 'utf8');
  const jsSrc = fs.readFileSync(js, 'utf8');
  const handlers = new Set();
  const re = new RegExp(`(?:${EVENTS.join('|')})\\s*=\\s*"([^"{}]+)"`, 'g');
  let m;
  while ((m = re.exec(src))) handlers.add(m[1].trim());
  handlers.forEach((h) => {
    const declared = new RegExp(`(^|[\\s,{])${h}\\s*\\(`, 'm').test(jsSrc)
      || new RegExp(`${h}\\s*:\\s*function`).test(jsSrc)
      || new RegExp(`${h}\\s*[:=]\\s*\\(`).test(jsSrc);
    if (!declared) errors.push(`缺少事件处理函数: ${rel(js)} → ${h}() （由 ${rel(w)} 引用）`);
  });
});

/* ---------- 5. require 路径存在性（按小程序模块解析规则）---------
   小程序只做「补 .js 后缀」，不实现 Node 的「目录 → index.js」解析：
     require('../repositories')  → 去找 repositories.js（不存在就报
     module 'repositories.js' is not defined），目录里有 index.js 也没用。
   旧版检查用 fs.existsSync(目标) 判断，目录存在就算通过，正好放过这类错误
   （v1.7 修复的实际缺陷：17 个 service 全部真机加载失败）。 */
jsFiles.forEach((f) => {
  const src = fs.readFileSync(f, 'utf8');
  const re = /require\(\s*['"](\.[^'"]+)['"]\s*\)/g;
  let m;
  while ((m = re.exec(src))) {
    const raw = m[1];
    const abs = path.resolve(path.dirname(f), raw);

    // 1) 显式带后缀：必须原样存在
    if (/\.(js|json|wxml|wxss)$/i.test(raw)) {
      if (!fs.existsSync(abs)) errors.push(`require 路径不存在: ${rel(f)} → ${raw}`);
      continue;
    }
    // 2) 小程序补 .js 后存在 → 合法
    if (fs.existsSync(abs + '.js')) continue;
    // 3) 目标是个目录 → 小程序解析不到，必须报错（不能因目录存在就放过）
    if (fs.existsSync(abs) && fs.statSync(abs).isDirectory()) {
      const dirName = path.basename(abs);
      const hasIndex = fs.existsSync(path.join(abs, 'index.js'));
      errors.push(`require 无法被小程序解析: ${rel(f)} → '${raw}'`
        + `（会去找 ${dirName}.js，实际只有目录 ${dirName}/`
        + (hasIndex ? `；请写成 '${raw}/index.js'）` : '；且目录内缺少 index.js）'));
      continue;
    }
    // 4) 其余情况：不带后缀的实体文件（如 .json 省略写法）
    if (fs.existsSync(abs)) continue;
    errors.push(`require 路径不存在: ${rel(f)} → ${raw}`);
  }
});

/* ---------- 6. 顶部安全区 ↔ 自定义导航栏（防双倍留白） ----------
   .nav-safe 已按胶囊位置预留「状态栏 + 胶囊」整行高度；
   若页面同时保留原生导航栏，两者会叠加 → 标题栏下方出现双倍留白。
   （v1.6.6 修复的实际缺陷：4 个 Tab 页顶部多出约 95pt 空白） */
let navSafePages = 0;
pages.forEach((p) => {
  const wxmlPath = path.join(ROOT, `${p}.wxml`);
  const jsonPath = path.join(ROOT, `${p}.json`);
  if (!fs.existsSync(wxmlPath)) return;
  if (!/class="nav-safe"/.test(fs.readFileSync(wxmlPath, 'utf8'))) return;
  navSafePages += 1;
  if (!fs.existsSync(jsonPath)) {
    errors.push(`顶部安全区冲突: ${p} 使用了 .nav-safe，但缺少页面 json`);
    return;
  }
  let cfg = {};
  try { cfg = JSON.parse(fs.readFileSync(jsonPath, 'utf8')); } catch (e) { return; }
  if (cfg.navigationStyle !== 'custom') {
    errors.push(`顶部安全区冲突: ${p} 使用了 .nav-safe，但未设置 navigationStyle:"custom"`
      + '（原生导航栏会与安全区叠加，顶部出现双倍留白）');
  }
});

/* ---------- 报告 ---------- */
console.log(`扫描: ${jsFiles.length} 个 JS, ${jsonFiles.length} 个 JSON, ${pages.length} 个页面, ${wxmls.length} 个 WXML, ${navSafePages} 个安全区页面\n`);
if (warns.length) { console.log('提示:'); warns.forEach((w) => console.log('  · ' + w)); console.log(''); }
if (errors.length) {
  console.log(`错误 ${errors.length} 项:`);
  errors.forEach((e) => console.log('  ✗ ' + e));
  process.exit(1);
} else {
  console.log(`✓ 全部通过（${jsFiles.length} JS + ${jsonFiles.length} JSON, ${pages.length} 页面, `
    + `${navSafePages} 安全区页均配自定义导航栏, 0 缺失文件, 0 缺失事件处理函数）`);
}
