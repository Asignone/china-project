// .wxml-check.js — WXML 模板静态检查（模拟微信编译器的表达式/标签规则）
// 重点拦截：绑定表达式中不支持函数调用、不支持对括号结果取成员（如 (a/10).toFixed(1)）
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
const errors = [];
const warns = [];
const rel = (p) => path.relative(ROOT, p).replace(/\\/g, '/');

function walk(dir, out = []) {
  for (const f of fs.readdirSync(dir)) {
    if (f === 'node_modules' || f.startsWith('.')) continue;
    const p = path.join(dir, f);
    if (fs.statSync(p).isDirectory()) walk(p, out);
    else out.push(p);
  }
  return out;
}

// WXML 绑定里被证实可用的成员方法（微信解析器支持，项目内已在用）
const ALLOWED_CALLS = ['indexOf'];

function lineOf(src, idx) {
  return src.slice(0, idx).split('\n').length;
}

// 提取 {{ ... }} 表达式（忽略字符串字面量内的括号）
function extractExprs(src) {
  const out = [];
  for (let i = 0; i < src.length - 1; i++) {
    if (src[i] !== '{' || src[i + 1] !== '{') continue;
    let j = i + 2;
    let depth = 1;
    let quote = null;
    for (; j < src.length; j++) {
      const c = src[j];
      if (quote) {
        if (c === '\\') j++;
        else if (c === quote) quote = null;
        continue;
      }
      if (c === "'" || c === '"') { quote = c; continue; }
      if (c === '{') { depth++; continue; }
      if (c === '}') { depth--; if (depth === 0) break; }
    }
    out.push({ expr: src.slice(i + 2, j).trim(), line: lineOf(src, i) });
    i = j;
  }
  return out;
}

const GLOBAL_FORBIDDEN = [
  { re: /=>/, msg: '不支持箭头函数' },
  { re: /`/, msg: '不支持模板字符串' },
  { re: /\bnew\s+[A-Za-z_$]/, msg: '不支持 new 表达式' },
  { re: /\)\s*\.\s*[A-Za-z_$]/, msg: '不支持对括号表达式取成员/调方法，例如 (a/10).toFixed(1)' }
];

const VOID_TAGS = ['image', 'input', 'switch', 'icon', 'progress', 'slider', 'import', 'include', 'checkbox', 'radio', 'wxs'];

function checkTags(src, file) {
  const clean = src.replace(/<!--[\s\S]*?-->/g, '');
  const stack = [];
  const re = /<(\/?)([a-zA-Z][\w-]*)((?:[^>"']|"[^"]*"|'[^']*')*?)(\/?)>/g;
  let m;
  while ((m = re.exec(clean))) {
    const closing = m[1] === '/';
    const tag = m[2];
    const selfClose = m[4] === '/';
    if (closing) {
      const top = stack.pop();
      if (top !== tag) errors.push(`${rel(file)}:${lineOf(clean, m.index)} 标签闭合不匹配 </${tag}>（栈顶 <${top}>）`);
      continue;
    }
    if (selfClose || VOID_TAGS.includes(tag)) continue;
    stack.push(tag);
  }
  if (stack.length) errors.push(`${rel(file)} 存在未闭合标签: ${stack.map((t) => '<' + t + '>').join(' ')}`);
}

const wxmls = walk(ROOT).filter((f) => f.endsWith('.wxml'));
let exprCount = 0;

wxmls.forEach((file) => {
  const src = fs.readFileSync(file, 'utf8');
  checkTags(src, file);

  extractExprs(src).forEach(({ expr, line }) => {
    if (!expr) return;
    exprCount++;
    const where = `${rel(file)}:${line}`;

    GLOBAL_FORBIDDEN.forEach((r) => {
      if (r.re.test(expr)) errors.push(`${where} ${r.msg} → {{${expr}}}`);
    });

    // 函数调用检测（区分裸调用与成员方法调用）
    const callRe = /([A-Za-z_$][\w$]*)\s*\(/g;
    let c;
    while ((c = callRe.exec(expr))) {
      const name = c[1];
      const before = expr.slice(0, c.index).replace(/\s+$/, '');
      const isMethod = before.endsWith('.');
      if (isMethod) {
        if (!ALLOWED_CALLS.includes(name)) {
          errors.push(`${where} 绑定中不支持方法调用 .${name}() → {{${expr}}}（请改为在 JS 中预计算字段）`);
        }
      } else {
        errors.push(`${where} 绑定中不支持函数调用 ${name}() → {{${expr}}}（请改为在 JS 中预计算字段）`);
      }
    }

    // JS 语法层面校验
    try {
      // eslint-disable-next-line no-new-func
      new Function(`return (${expr});`);
    } catch (e) {
      errors.push(`${where} 表达式语法错误: ${e.message} → {{${expr}}}`);
    }
  });
});

// wx:for 建议带 wx:key
wxmls.forEach((file) => {
  const src = fs.readFileSync(file, 'utf8');
  const clean = src.replace(/<!--[\s\S]*?-->/g, '');
  const tags = clean.match(/<[a-zA-Z][\w-]*(?:[^>"']|"[^"]*"|'[^']*')*>/g) || [];
  tags.forEach((t) => {
    if (/\swx:for=/.test(t) && !/wx:key=/.test(t)) {
      warns.push(`${rel(file)} wx:for 缺少 wx:key`);
    }
  });
});

console.log(`WXML 检查: ${wxmls.length} 个文件, ${exprCount} 个绑定表达式\n`);
if (warns.length) {
  console.log('提示:');
  [...new Set(warns)].forEach((w) => console.log('  · ' + w));
  console.log('');
}
if (errors.length) {
  console.log(`错误 ${errors.length} 项:`);
  [...new Set(errors)].forEach((e) => console.log('  ✗ ' + e));
  process.exit(1);
} else {
  console.log(`✓ 全部通过（${wxmls.length} 个 WXML, ${exprCount} 个表达式, 0 非法调用, 0 标签不匹配）`);
}
