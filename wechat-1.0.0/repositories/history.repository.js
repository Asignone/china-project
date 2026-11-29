// repositories/history.repository.js — 浏览足迹
// 对应 user_browse_history；受"隐私设置 - 浏览足迹记录"开关控制（服务层判断）。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/history');

const local = {
  list() {
    return mock.resolve(legacy.getList());
  },
  add(work) {
    return mock.write(legacy.add(work));
  },
  remove(id) {
    return mock.write(legacy.remove(id));
  },
  clear() {
    return mock.write(legacy.clear());
  }
};

const remote = {
  list() {
    return http.get('/history').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  add(work) {
    return http.post('/history', { product_id: work && work.id });
  },
  remove(id) {
    return http.del('/history/' + id);
  },
  clear() {
    return http.del('/history');
  }
};

module.exports = { local, remote };
