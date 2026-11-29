// services/favorite.service.js — 收藏（作品 / 店铺）
// 收藏列表展示的是"收藏时的快照"，但价格 / 封面以最新商品数据为准，
// 因此本地态会与作品库做一次合并；远程由服务端直接返回最新快照。
//
// ── 失败语义（B 线统一约定）────────────────────────────────────
//   读：失败返回空列表（错误已 toast）
//   写：失败 toast 一次后 **继续抛出**，页面只在成功分支提示"已收藏/已取消"。
//       早先 toggleWork 失败返回 false，页面会把它当成"已取消收藏"，
//       于是收藏失败反而提示取消成功——这条路径已封死。

const repos = require('../repositories/index.js');
const env = require('../config/env');
const catalog = require('./catalog.service');
const recommend = require('./recommend.service');
const feedback = require('../core/feedback');

function fail(e, message) {
  feedback.error(e, message);
  throw e;
}

async function listWorks() {
  try {
    const [favs, works] = await Promise.all([
      repos.favorite.works(),
      // 收藏接口已带完整展示字段（标题/价格/封面），不再另拉作品列表
      Promise.resolve([])
    ]);
    const index = {};
    works.forEach((w) => { index[w.id] = w; });
    const list = (favs || []).map((f) => {
      const w = index[f.id];
      if (!w) return f;
      return Object.assign({}, f, {
        price: w.price, original: w.original, cover: w.cover, title: w.title
      });
    });
    list.sort((a, b) => (b.favAt || 0) - (a.favAt || 0));
    return list;
  } catch (e) {
    feedback.error(e, '收藏加载失败');
    return [];
  }
}

async function listShops() {
  try {
    const list = await repos.favorite.shops();
    return (list || []).slice().sort((a, b) => (b.favAt || 0) - (a.favAt || 0));
  } catch (e) {
    feedback.error(e, '收藏店铺加载失败');
    return [];
  }
}

// 收藏页一次性取全：列表 + 推荐
async function overview() {
  const [works, shops] = await Promise.all([listWorks(), listShops()]);
  const workIds = works.map((w) => w.id);
  const shopSids = shops.map((s) => s.sid);
  const [recWorks, recShops] = await Promise.all([
    recommend.similar({ baseIds: workIds, excludeIds: workIds, limit: 4 }),
    recommend.shops({ excludeSids: shopSids, limit: 3 })
  ]);
  return { works, shops, recWorks, recShops };
}

async function hasWork(id) {
  try { return await repos.favorite.hasWork(id); } catch (e) { return false; }
}

async function toggleWork(id) {
  let faved;
  try {
    faved = await repos.favorite.hasWork(id);
  } catch (e) {
    return fail(e, '收藏操作失败');
  }
  try {
    if (faved) {
      await repos.favorite.removeWork(id);
      return false;
    }
    await repos.favorite.addWork(id);
    return true;
  } catch (e) {
    return fail(e, '收藏操作失败');
  }
}

async function removeWork(id) {
  try {
    await repos.favorite.removeWork(id);
    return true;
  } catch (e) {
    return fail(e, '取消收藏失败');
  }
}

async function removeWorks(ids) {
  const list = ids || [];
  let failed = 0;
  for (let i = 0; i < list.length; i++) {
    try {
      await repos.favorite.removeWork(list[i]);
    } catch (e) {
      failed += 1;
    }
  }
  if (failed) {
    feedback.error(null, failed + ' 件作品取消收藏失败');
    const err = new Error('batch remove failed');
    err.failed = failed;
    throw err;
  }
  return true;
}

async function count() {
  try { return (await repos.favorite.works()).length; } catch (e) { return 0; }
}

/* ---------------- 店铺收藏 ---------------- */
async function hasShop(sid) {
  try { return await repos.favorite.hasShop(sid); } catch (e) { return false; }
}

async function toggleShop(shop) {
  let faved;
  try {
    faved = await repos.favorite.hasShop(shop.sid);
  } catch (e) {
    return fail(e, '店铺收藏失败');
  }
  try {
    if (faved) {
      await repos.favorite.removeShop(shop.sid);
      return false;
    }
    await repos.favorite.addShop(shop);
    return true;
  } catch (e) {
    return fail(e, '店铺收藏失败');
  }
}

async function removeShop(sid) {
  try {
    await repos.favorite.removeShop(sid);
    return true;
  } catch (e) {
    return fail(e, '取消收藏失败');
  }
}

async function shopCount() {
  try { return (await repos.favorite.shops()).length; } catch (e) { return 0; }
}

module.exports = {
  overview, listWorks, listShops,
  hasWork, toggleWork, removeWork, removeWorks, count,
  hasShop, toggleShop, removeShop, shopCount
};
