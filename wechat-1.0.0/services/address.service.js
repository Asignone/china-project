// services/address.service.js — 收货地址
// 首个地址自动设为默认；删除默认地址后自动补一个默认（这两条由服务端在事务里保证，
// 本地实现是同一套规则的镜像）。
//
// ── 失败语义（B 线统一约定）────────────────────────────────────
//   读：失败返回空列表（错误已 toast）
//   写：失败 toast 一次后 **继续抛出**，页面只在成功分支提示"已保存/已删除"。
//       早先返回值是 null，页面拿不到异常，于是"保存失败"也会弹"已保存"。

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

function line(a) {
  if (!a) return '';
  return (a.province || '') + (a.city || '') + (a.district || '') + (a.detail || '');
}

// 结算页展示文案：地址 + 收件人
function text(a) {
  if (!a) return '';
  return line(a) + '（' + (a.name || '') + ' ' + (a.phone || '') + '）';
}

function fail(e, message) {
  feedback.error(e, message);
  throw e;
}

async function list() {
  try { return await repos.address.list(); } catch (e) {
    feedback.error(e, '地址加载失败');
    return [];
  }
}

async function getDefault() {
  const all = await list();
  return all.find((a) => a.isDefault) || all[0] || null;
}

async function add(address) {
  try { return await repos.address.add(address); } catch (e) {
    return fail(e, '地址保存失败');
  }
}

async function update(id, patch) {
  try { return await repos.address.update(id, patch); } catch (e) {
    return fail(e, '地址保存失败');
  }
}

async function remove(id) {
  try { return await repos.address.remove(id); } catch (e) {
    return fail(e, '地址删除失败');
  }
}

async function setDefault(id) {
  try { return await repos.address.setDefault(id); } catch (e) {
    return fail(e, '设置默认地址失败');
  }
}

async function count() {
  try { return (await list()).length; } catch (e) { return 0; }
}

module.exports = { list, getDefault, add, update, remove, setDefault, count, line, text };
