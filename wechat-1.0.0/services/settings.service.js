// services/settings.service.js — 平台设置展示层
//
// 职责：把 repository 给的"页面驼峰值"变成页面可渲染的视图（展示文案、范围、选中索引）。
// 展示元数据仍来自 utils/platform.SETTINGS_GROUPS（页面既有的文案/单位/提示），
// 本层只负责把「值」接进来，不重复定义元数据。
//
// 说明：平台设置属于平台级参数，页面 admin-settings 在 local 下仍走 platform 的本地实现，
// remote 下走 /admin/settings。切换由 repositories/index.js 的 settings 分支决定。

const repos = require('../repositories/index');
const platform = require('../utils/platform');

const service = {
  /** 元数据分组（只读展示用，不含值） */
  groups() {
    return platform.SETTINGS_GROUPS || [];
  },

  /** 读取全部平台设置（页面驼峰） */
  list() {
    return repos.settings.list().then((r) => r.values || {});
  },

  /** 保存一个键（页面驼峰键 + 值） */
  saveKey(key, value) {
    const patch = {};
    patch[key] = value;
    return repos.settings.save(patch).then((r) => r.values || {});
  },

  /** 恢复出厂默认 */
  reset() {
    return repos.settings.reset().then((r) => r.values || {});
  }
};

module.exports = service;
