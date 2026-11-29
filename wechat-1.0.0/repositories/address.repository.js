// repositories/address.repository.js — 收货地址数据访问
// 地址属于账号私有数据：远程实现由服务端按登录用户过滤，默认地址由服务端保证唯一。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/address');

const local = {
  list() {
    return mock.resolve(legacy.getList());
  },
  add(address) {
    return mock.write(legacy.add(address));
  },
  update(id, patch) {
    return mock.write(legacy.update(id, patch));
  },
  remove(id) {
    return mock.write(legacy.remove(id));
  },
  setDefault(id) {
    return mock.write(legacy.setDefault(id));
  }
};

const remote = {
  list() {
    return http.get('/addresses').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  add(address) {
    return http.post('/addresses', address);
  },
  update(id, patch) {
    return http.patch('/addresses/' + id, patch);
  },
  remove(id) {
    return http.del('/addresses/' + id);
  },
  setDefault(id) {
    return http.post('/addresses/' + id + '/default');
  }
};

module.exports = { local, remote };
