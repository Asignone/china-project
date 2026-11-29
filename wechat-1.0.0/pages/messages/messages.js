// pages/messages/messages.js — 接单消息 / 消息中心（顾客咨询 · 订单消息 · 系统通知）
const messageService = require('../../services/message.service');

Page({
  data: {
    tabs: [
      { k: 'all', n: '全部' },
      { k: 'consult', n: '顾客咨询' },
      { k: 'order', n: '订单消息' },
      { k: 'system', n: '系统通知' }
    ],
    tab: 'all',
    threads: [],
    unread: 0,
    curId: '',
    cur: null,
    input: '',
    scrollTo: ''
  },

  async onLoad(opts) {
    if (opts && opts.thread) {
      await messageService.markRead(opts.thread);
      this.setData({ curId: opts.thread });
      wx.setNavigationBarTitle && wx.setNavigationBarTitle({ title: '会话' });
    }
  },
  async onShow() { await this.load(); },

  async load() {
    const data = await messageService.overview(this.data.tab, this.data.curId);
    this.setData({
      cur: data.cur,
      threads: data.threads,
      unread: data.unread,
      scrollTo: data.scrollTo
    });
  },

  async switchTab(e) {
    this.setData({ tab: e.currentTarget.dataset.k });
    await this.load();
  },

  async openThread(e) {
    const id = e.currentTarget.dataset.id;
    await messageService.markRead(id);
    this.setData({ curId: id });
    await this.load();
  },
  async backList() {
    this.setData({ curId: '', cur: null });
    wx.setNavigationBarTitle && wx.setNavigationBarTitle({ title: '消息' });
    await this.load();
  },

  onInput(e) { this.setData({ input: e.detail.value }); },
  async send() {
    const t = (this.data.input || '').trim();
    if (!t) { wx.showToast({ title: '请输入内容', icon: 'none' }); return; }
    await messageService.send(this.data.curId, t, 'me');
    this.setData({ input: '' });
    await this.load();
  },

  goOrder(e) {
    const no = e.currentTarget.dataset.no;
    if (no) wx.navigateTo({ url: `/pages/orders/orders?focus=${no}` });
  }
});
