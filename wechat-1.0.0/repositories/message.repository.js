// repositories/message.repository.js — 会话与消息
// 对应 conversation / conversation_member / message；原型为 zhichi_msg_threads。
// 平台通知使用 type=system 的会话承载。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/messages');

const local = {
  threads() {
    return mock.resolve(legacy.getThreads());
  },
  thread(id) {
    return mock.resolve(legacy.getThread(id));
  },
  send(threadId, message) {
    return mock.write(legacy.send(threadId, message.text, message.from));
  },
  markRead(threadId) {
    return mock.write(legacy.markRead(threadId));
  },
  create(payload) {
    const id = legacy.startConsult(payload.name, payload.text);
    return mock.write(id);
  }
};

const remote = {
  threads() {
    return http.get('/conversations').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  thread(id) {
    return http.get('/conversations/' + id);
  },
  send(threadId, message) {
    return http.post('/conversations/' + threadId + '/messages', message);
  },
  markRead(threadId) {
    return http.post('/conversations/' + threadId + '/read');
  },
  create(payload) {
    return http.post('/conversations', payload).then((res) => (res && res.id) || '');
  }
};

module.exports = { local, remote };
