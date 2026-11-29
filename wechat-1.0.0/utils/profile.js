const storage = require('../core/storage');
// utils/profile.js — 个人资料（本地持久化）
// 与 app.setUser 的 zhichi_user 联动：昵称/头像首字实时同步到"我的"页
const KEY = 'zhichi_profile';

const DEFAULTS = {
  nickname: '青瓷客',
  gender: '保密',      // 男 / 女 / 保密
  region: [],          // [省, 市, 区]
  birthday: '',        // YYYY-MM-DD
  bio: '',             // 个性签名
  avatarUrl: ''        // 本地临时头像路径
};

function get() {
  return Object.assign({}, DEFAULTS, storage.get(KEY) || {});
}

function save(p) {
  const merged = Object.assign({}, get(), p || {});
  storage.set(KEY, merged);
  // 同步"我的"页基础信息
  try {
    const app = getApp();
    const user = app.getUser() || {};
    app.setUser(Object.assign({}, user, {
      nickname: merged.nickname,
      avatarText: (merged.nickname || '瓷')[0]
    }));
  } catch (e) { /* App 未就绪时忽略 */ }
  return merged;
}

module.exports = { KEY, DEFAULTS, get, save };
