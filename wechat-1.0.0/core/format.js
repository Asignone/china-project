// core/format.js — 展示层格式化（服务层拼 view model 用）

function pad(n) { return n < 10 ? '0' + n : '' + n; }

// 2026-09-10 12:30
function dateTime(input) {
  const d = input instanceof Date ? input : new Date(input);
  if (isNaN(d.getTime())) return '';
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate())
    + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
}

// 2026-09-10
function date(input) {
  const d = input instanceof Date ? input : new Date(input);
  if (isNaN(d.getTime())) return '';
  return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
}

function money(n) {
  return Math.round(Number(n || 0) * 100) / 100;
}

// 12860 → 1.3万
function count(n) {
  const v = Number(n || 0);
  return v >= 10000 ? (v / 10000).toFixed(1) + '万' : String(v);
}

module.exports = { pad, dateTime, date, money, count };
