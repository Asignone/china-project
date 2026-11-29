// services/checkout.service.js — 结算页
//
// 结算 = 取勾选商品 → 取默认地址 → 计算可用券与减免 → 提交订单 → 核销券 → 清购物车。
// 金额口径与订单服务保持一致：商品总额 - 减免 + 运费 = 实付。

const cartService = require('./cart.service');
const couponService = require('./coupon.service');
const addressService = require('./address.service');
const orderService = require('./order.service');
const paymentRepo = require('../repositories/payment.repository').remote;
const env = require('../config/env');

function totalOf(items) {
  return Math.round((items || []).reduce((s, i) => s + Number(i.price || 0) * Number(i.count || 0), 0) * 100) / 100;
}

function countOf(items) {
  return (items || []).reduce((s, i) => s + Number(i.count || 0), 0);
}

/**
 * 计算可用券与减免
 * @returns {Promise<{usableCoupons, selectedCoupon, discount, finalTotal, couponHint}>}
 */
async function couponPlan(items, total, selectedId) {
  const [usableAll, group] = await Promise.all([
    couponService.availableFor(items),
    couponService.mine('group')
  ]);
  const usableCoupons = usableAll.slice(0, 6); // 最多展示 6 张

  let selectedCoupon = null;
  let discount = 0;
  let finalTotal = total;

  if (selectedId) {
    const hit = usableAll.find((u) => u.id === selectedId) || null;
    if (hit) {
      discount = Number(hit._discount || 0);
      selectedCoupon = Object.assign({}, hit, {
        _discount: discount,
        _face: hit._face || couponService.faceOf(hit._tpl),
        _name: (hit._tpl && hit._tpl.name) || '优惠券'
      });
      finalTotal = Math.max(0, Math.round((total - discount) * 100) / 100);
    }
  }

  // 有券但被门槛 / 商家范围挡掉时给出提示
  const unusedAll = (group.unused || []).length;
  const blocked = unusedAll - usableCoupons.length;
  let couponHint = '';
  if (selectedId && !selectedCoupon) {
    couponHint = '所选优惠券不满足本单门槛或商家设置的使用范围，请换一张';
  } else if (blocked > 0) {
    couponHint = '另有 ' + blocked + ' 张券不满足本单门槛或商家设置的使用范围';
  }

  return { usableCoupons, selectedCoupon, discount, finalTotal, couponHint };
}

// 结算页首屏
async function preview() {
  const [cart, address] = await Promise.all([
    cartService.get(),
    addressService.getDefault()
  ]);
  let items = cart.filter((i) => i.checked);
  if (!items.length) items = cart;
  const total = totalOf(items);
  return {
    items,
    total,
    count: countOf(items),
    address,
    addressText: addressService.text(address),
    addressName: (address && address.name) || '',
    discount: 0,
    finalTotal: total
  };
}

/**
 * 提交订单
 * @param {object} p { items, note, coupon }
 * @returns {Promise<{ok:boolean, order?:object, reason?:string}>}
 */
async function submit(p) {
  const items = p.items || [];
  if (!items.length) return { ok: false, reason: '购物车为空' };

  const address = await addressService.getDefault();
  if (!address) return { ok: false, reason: '请选择收货地址' };

  // 下单只传「选择」；券核销由服务端在下单事务内完成（F-04），前端不再调用 consume。
  const order = await orderService.create({
    items,
    addressId: address.id,
    note: p.note || '',
    coupon: p.coupon || null
  });
  if (!order) return { ok: false, reason: '下单失败，请稍后重试' };

  await cartService.keepUnchecked();

  return { ok: true, order };
}

/**
 * 支付：非生产走 mock-pay，生产明确不可用（真实微信支付属专项）。
 * 结果以回读订单真实 status 为准，绝不本地伪造 paid。
 * @returns {Promise<{ok:boolean, status?:string, reason?:string}>}
 */
async function pay(orderNo) {
  if (env.isRelease()) {
    return { ok: false, status: 'unpaid', reason: '支付通道接入中，订单已保存，暂无法支付' };
  }
  try {
    await paymentRepo.mockPay(orderNo);
  } catch (e) {
    return { ok: false, reason: '支付未成功，请稍后重试' };
  }
  // 回读真实状态，只有服务端确认 paid 才算成功
  try {
    const status = await paymentRepo.orderStatus(orderNo);
    if (status === 'paid') return { ok: true, status };
    return { ok: false, status, reason: '支付状态未确认，请稍后重试' };
  } catch (e) {
    return { ok: false, reason: '支付结果确认失败，请稍后重试' };
  }
}

module.exports = { preview, couponPlan, submit, pay, totalOf, countOf };
