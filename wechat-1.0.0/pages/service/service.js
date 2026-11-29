// pages/service/service.js — 联系平台客服（FAQ + 在线咨询 + 电话 + 意见反馈）
const messageService = require('../../services/message.service');

const FAQS = [
  {
    g: '作品与真伪',
    items: [
      { q: '如何确认作品是手工制作？', a: '平台对入驻商家实行实名与资质审核，并分级（认证 / 优选 / 大师）。作品页展示匠人等级、产区窑口与材质烧成信息，支持溯源查询。' },
      { q: '收到作品与描述不符怎么办？', a: '可在订单页申请退换货，上传实物照片作为凭证；商家未处理时平台将介入仲裁。' }
    ]
  },
  {
    g: '下单与支付',
    items: [
      { q: '一口价闪购是什么意思？', a: '作品由商家自主定价并标注一口价，无需竞拍，下单即锁定价格，平台托管交易资金。' },
      { q: '可以定制尺寸或器型吗？', a: '可点击作品页"进店"给商家留言咨询定制，工期与加价由商家确认。' }
    ]
  },
  {
    g: '物流与收货',
    items: [
      { q: '多久发货？怎么查物流？', a: '商家一般在 48 小时内发货（定制作品以约定工期为准）。可在订单页点击"查看物流"查看实时轨迹。' },
      { q: '陶瓷易碎，运输破损怎么办？', a: '签收前请当面验货。如破损请拍照留证并在 24 小时内申请售后，平台核实后全额退款或补发。' }
    ]
  },
  {
    g: '退换与售后',
    items: [
      { q: '支持七天无理由退货吗？', a: '支持。签收次日起 7 天内可申请，定制作品除外。商品需保持完好并附带原包装。' },
      { q: '售后多久能处理完？', a: '商家需在 48 小时内响应；达成一致后 1-3 个工作日完成退款，换货以补发物流时间为准。' }
    ]
  }
];

Page({
  data: {
    faqs: FAQS,
    openKey: '',
    feedback: '',
    submitting: false
  },

  toggleFaq(e) {
    const key = e.currentTarget.dataset.k;
    this.setData({ openKey: this.data.openKey === key ? '' : key });
  },

  // 在线咨询：创建一个客服会话并进入消息中心
  async onChat() {
    const id = await messageService.startConsult('执瓷客服', '你好，我想咨询一个问题');
    wx.navigateTo({ url: `/pages/messages/messages?thread=${id}` });
  },

  callService() {
    wx.makePhoneCall({ phoneNumber: '4008888888', fail: () => wx.showToast({ title: '客服热线 400-888-8888', icon: 'none' }) });
  },

  copyWechat() {
    wx.setClipboardData({ data: 'zhici_service', success: () => wx.showToast({ title: '客服微信号已复制', icon: 'none' }) });
  },

  onFeedback(e) { this.setData({ feedback: e.detail.value }); },
  // 意见反馈：写进真实客服会话（POST /conversations），不再是 setTimeout 假成功
  async submitFeedback() {
    const text = (this.data.feedback || '').trim();
    if (!text) { wx.showToast({ title: '请填写反馈内容', icon: 'none' }); return; }
    if (this.data.submitting) return;
    this.setData({ submitting: true });
    try {
      const id = await messageService.startConsult('意见反馈', text);
      if (!id) throw new Error('no conversation');
      this.setData({ feedback: '' });
      wx.showToast({ title: '已提交，可在消息中心查看', icon: 'success' });
      setTimeout(() => {
        wx.navigateTo({ url: `/pages/messages/messages?thread=${id}` });
      }, 800);
    } catch (e) {
      // 失败保持输入内容，提示由 messageService / feedback 统一给出
      wx.showToast({ title: '提交失败，请稍后重试', icon: 'none' });
    } finally {
      this.setData({ submitting: false });
    }
  }
});
