// pages/debug/debug.js — 环境自检（只读）
//
// 这个页面原来叫"开发调试面板"，可以切数据源（本地模拟 / 后端）与接口地址（本机 / 局域网 / 自定义）。
// 两处切换都已移除：地址只有 config/env.js 一个常量，数据只有真实后端一套。
// 现在它只做三件事：
//   1. 显示当前生效的接口地址、运行版本、超时（排查"打到哪去了"）；
//   2. 打一次真实接口确认连通（/catalog/categories）；
//   3. 复制地址，便于在浏览器/Apifox 里对照。
//
// 为什么保留这个页面：真机预览时最常见的故障就是"手机连的不是这台电脑"，
// 现场把地址与连通结果摆出来，比翻代码快得多。它是只读诊断，不是开关。
const env = require('../../config/env');
const http = require('../../core/http');

Page({
  data: {
    info: { envVersion: 'develop', dataSource: 'remote', apiBase: '', timeoutMs: 0 },
    probing: false,
    probeResult: null
  },

  onShow() {
    this.setData({ info: env.describe() });
  },

  /* ---------------- 连通性检测 ---------------- */
  async runProbe() {
    if (this.data.probing) return;
    this.setData({ probing: true, probeResult: null });
    const result = await http.probe({ timeout: 5000 });
    this.setData({
      probing: false,
      probeResult: {
        ok: result.ok,
        ms: result.ms,
        text: result.ok
          ? '连通正常 · ' + result.ms + 'ms'
          : '连接失败 · ' + result.message,
        detail: result.url
      }
    });
    if (!result.ok) {
      wx.showToast({ title: result.message, icon: 'none' });
    }
  },

  copyBase() {
    wx.setClipboardData({ data: this.data.info.apiBase || '' });
  },

  goHome() {
    wx.reLaunch({ url: '/pages/index/index' });
  }
});
