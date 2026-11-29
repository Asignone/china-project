// pages/address/address.js — 收货地址管理（增 / 删 / 改 / 设默认）
// 地址的默认唯一性由 address.service / 仓储保证，页面只做表单校验。
const addressService = require('../../services/address.service');

Page({
  data: {
    list: [],
    editing: false,
    editId: '',
    form: {
      name: '',
      phone: '',
      region: [],        // [省, 市, 区]
      regionText: '',
      detail: '',
      isDefault: false
    }
  },

  async onShow() { await this.load(); },

  async load() {
    const list = await addressService.list();
    this.setData({
      list: list.map((a) => Object.assign({}, a, { line: addressService.line(a) }))
    });
  },

  addNew() {
    this.setData({
      editing: true, editId: '',
      form: { name: '', phone: '', region: [], regionText: '', detail: '', isDefault: !this.data.list.length }
    });
  },
  edit(e) {
    const id = e.currentTarget.dataset.id;
    const a = this.data.list.find((x) => x.id === id);
    if (!a) return;
    this.setData({
      editing: true, editId: id,
      form: {
        name: a.name, phone: a.phone, region: [a.province, a.city, a.district],
        regionText: `${a.province || ''} ${a.city || ''} ${a.district || ''}`.trim(),
        detail: a.detail, isDefault: !!a.isDefault
      }
    });
    wx.pageScrollTo({ scrollTop: 0, duration: 200 });
  },
  cancel() { this.setData({ editing: false, editId: '' }); },

  onRegion(e) {
    const r = e.detail.value;
    this.setData({ 'form.region': r, 'form.regionText': r.join(' ') });
  },
  onName(e) { this.setData({ 'form.name': e.detail.value }); },
  onPhone(e) { this.setData({ 'form.phone': e.detail.value }); },
  onDetail(e) { this.setData({ 'form.detail': e.detail.value }); },
  toggleDefault() { this.setData({ 'form.isDefault': !this.data.form.isDefault }); },

  async save() {
    const f = this.data.form;
    if (!f.name.trim()) { wx.showToast({ title: '请填写收货人', icon: 'none' }); return; }
    if (!/^1\d{10}$/.test(f.phone.trim())) { wx.showToast({ title: '请填写正确的手机号', icon: 'none' }); return; }
    if (!f.region.length) { wx.showToast({ title: '请选择所在地区', icon: 'none' }); return; }
    if (!f.detail.trim()) { wx.showToast({ title: '请填写详细地址', icon: 'none' }); return; }

    const payload = {
      name: f.name.trim(), phone: f.phone.trim(),
      province: f.region[0], city: f.region[1], district: f.region[2],
      detail: f.detail.trim(), isDefault: f.isDefault
    };
    try {
      if (this.data.editId) {
        await addressService.update(this.data.editId, payload);
      } else {
        await addressService.add(payload);
      }
    } catch (e) {
      return;   // 失败已提示，保留表单内容让用户改，不弹"已保存"
    }
    this.setData({ editing: false, editId: '' });
    await this.load();
    wx.showToast({ title: '已保存', icon: 'success' });
  },

  async setDefault(e) {
    try {
      await addressService.setDefault(e.currentTarget.dataset.id);
    } catch (err) {
      return;
    }
    await this.load();
    wx.showToast({ title: '已设为默认地址', icon: 'none' });
  },
  remove(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '删除地址', content: '确定删除这条收货地址吗？', confirmColor: '#B06550',
      success: async (r) => {
        if (!r.confirm) return;
        try {
          await addressService.remove(id);
        } catch (err) {
          return;
        }
        await this.load();
        wx.showToast({ title: '已删除', icon: 'none' });
      }
    });
  }
});
