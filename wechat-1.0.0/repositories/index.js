// repositories/index.js — 仓储装配（**只装配真实后端实现**）
//
// 上层（service / page）只 require 这个文件，永远拿不到本地假数据实现。
// 历史版本按 local / remote 双数据源动态 pick，导致"页面正常但数据是假的"；
// 现在 pick 恒取 pair.remote，本地实现（pair.local）只留在各 repository 文件里作历史资产，
// 不被任何页面调用；若误调用，core/mock.js 会直接抛 MOCK_DISABLED。
//
// 用 getter 惰性取值：保持原有访问写法 repos.order.list() 不变。

function pick(pair) {
  return pair.remote;
}

const catalog = require('./catalog.repository');
const shop = require('./shop.repository');
const cart = require('./cart.repository');
const order = require('./order.repository');
const address = require('./address.repository');
const coupon = require('./coupon.repository');
const favorite = require('./favorite.repository');
const history = require('./history.repository');
const message = require('./message.repository');
const review = require('./review.repository');
const aftersale = require('./aftersale.repository');
const account = require('./account.repository');
const ad = require('./ad.repository');
const merchant = require('./merchant.repository');
const logistics = require('./logistics.repository');
const content = require('./content.repository');
const settings = require('./settings.repository');

const repos = {};

// 领域仓储：恒为真实后端实现
[
  ['catalog', catalog], ['shop', shop], ['cart', cart], ['order', order],
  ['address', address], ['coupon', coupon], ['favorite', favorite],
  ['history', history], ['message', message], ['review', review],
  ['aftersale', aftersale], ['account', account], ['ad', ad],
  ['merchant', merchant], ['logistics', logistics]
].forEach(([name, pair]) => {
  Object.defineProperty(repos, name, {
    enumerable: true,
    get() { return pick(pair); }
  });
});

// 运营内容是"子域成对"的（公告 / 活动 / 可选店铺共用同一份数据源判定），
// 因此单独装配：内容内部再按 announcement / activity / shopOptions 取用。
Object.defineProperty(repos, 'content', {
  enumerable: true,
  get() {
    return {
      announcement: pick(content.announcement),
      activity: pick(content.activity),
      shopOptions: pick(content.shopOptions)
    };
  }
});

// 平台设置：local 包 utils/platform，remote 打 /admin/settings
Object.defineProperty(repos, 'settings', {
  enumerable: true,
  get() { return pick(settings); }
});

// 字典常量不随数据源变化，直接透出
Object.assign(repos, {
  ORDER_STATUS: order.STATUS,
  COUPON_TYPE: coupon.TYPE,
  AFTERSALE_TYPE: aftersale.TYPE,
  AFTERSALE_REASONS: aftersale.REASONS,
  AFTERSALE_METHODS: aftersale.METHODS,
  AFTERSALE_STATUS: aftersale.STATUS,
  GUEST: account.GUEST
});

module.exports = repos;
