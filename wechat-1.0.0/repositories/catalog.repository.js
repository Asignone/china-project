// repositories/catalog.repository.js — 作品 / 类目 数据访问
//
// local  ：读取 data/products.js 种子数据，并叠加商家自定义覆盖层（本地演示态）
// remote ：走正式后端 /products 与 /catalog/categories
// 两种实现返回同一套字段，页面无需感知数据来源。

const storage = require('../core/storage');
const mock = require('../core/mock');
const http = require('../core/http');

const { works, scenes, crafts, regions, MATERIALS, LEVELS } = require('../data/products');

const WORK_CUSTOM_KEY = 'zhichi_work_custom';

/* ============================================================
 * 本地实现
 * ============================================================ */
function workCustoms() {
  return storage.get(WORK_CUSTOM_KEY, {});
}

// 商家在"作品管理"里改过的短视频 / 介绍图 / 文案，以覆盖层形式合并
function withCustom(work) {
  if (!work) return work;
  const custom = workCustoms()[work.id];
  if (!custom) return work;
  const merged = Object.assign({}, work, custom);
  if (custom.video) merged.video = Object.assign({}, work.video || {}, custom.video);
  return merged;
}

function matches(work, q) {
  if (!q) return true;
  if (q.scene && q.scene !== 'all' && work.scene !== q.scene) return false;
  if (q.vessel && q.vessel !== '全部' && (work.sub || []).indexOf(q.vessel) < 0) return false;
  if (q.craft && q.craft !== 'all' && work.craft !== q.craft) return false;
  if (q.craftSub && (work.craftSub || '') !== q.craftSub) return false;
  if (q.region && q.region !== 'all' && work.region !== q.region) return false;
  if (q.shopId) {
    const shopArtisan = q.artisanName || '';
    if (shopArtisan && work.artisan.name !== shopArtisan) return false;
  }
  const kw = (q.keyword || '').trim();
  if (kw) {
    const hit = work.title.indexOf(kw) > -1
      || (work.artisan && work.artisan.name.indexOf(kw) > -1)
      || (work.tags || []).some((t) => t.indexOf(kw) > -1)
      || (work.sub || []).some((t) => t.indexOf(kw) > -1)
      || (work.craftSub || '').indexOf(kw) > -1;
    if (!hit) return false;
  }
  return true;
}

function sortList(list, sort) {
  const arr = list.slice();
  switch (sort) {
    case 'newest': arr.sort((a, b) => b.id - a.id); break;
    case 'priceAsc': arr.sort((a, b) => a.price - b.price); break;
    case 'priceDesc': arr.sort((a, b) => b.price - a.price); break;
    default: break; // recommend：保持种子顺序（远程由后端排序）
  }
  return arr;
}

// 相似推荐打分：同场景 3 分、同工艺 2 分、大师作品 1 分；无参照时按等级
function scoreOf(work, ctx) {
  if (!ctx || (!ctx.scenes.length && !ctx.crafts.length)) {
    return work.level === 'master' ? 3 : work.level === 'premium' ? 2 : 1;
  }
  let s = 0;
  if (ctx.scenes.indexOf(work.scene) >= 0) s += 3;
  if (ctx.crafts.indexOf(work.craft) >= 0) s += 2;
  if (work.level === 'master') s += 1;
  return s;
}

const local = {
  // 类目字典：场景 / 工艺 / 产区 / 材质烧成 / 匠人等级
  categories() {
    return mock.resolve({
      scenes,
      crafts,
      regions,
      materials: MATERIALS,
      levels: LEVELS,
      vessels: scenes.reduce((acc, s) => acc.concat(s.subs || []), [])
    });
  },

  list(query) {
    const all = works.map(withCustom);
    const filtered = all.filter((w) => matches(w, query));
    const sorted = sortList(filtered, query && query.sort);
    return mock.resolve(sorted);
  },

  get(id) {
    const hit = works.find((w) => String(w.id) === String(id));
    return mock.resolve(withCustom(hit || null));
  },

  // 相似推荐：以 baseIds 的场景 / 工艺为参照，排除 excludeIds
  // 远程由服务端排序，本地用同一套打分规则
  similar(params) {
    const p = params || {};
    const baseIds = (p.baseIds || []).map(String);
    const exclude = (p.excludeIds || []).map(String);
    const ctx = { scenes: [], crafts: [] };
    baseIds.forEach((id) => {
      const base = works.find((w) => String(w.id) === id);
      if (!base) return;
      if (ctx.scenes.indexOf(base.scene) < 0) ctx.scenes.push(base.scene);
      if (ctx.crafts.indexOf(base.craft) < 0) ctx.crafts.push(base.craft);
    });
    const scored = works
      .filter((w) => exclude.indexOf(String(w.id)) < 0)
      .map((w) => ({ w: withCustom(w), s: scoreOf(w, ctx) }))
      .sort((a, b) => (b.s - a.s) || (b.w.price - a.w.price));
    const n = p.limit || 6;
    return mock.resolve(scored.slice(0, n).map((o) => o.w));
  },

  related(id, limit) {
    return local.similar({ baseIds: [id], excludeIds: [id], limit: limit || 6 });
  }
};

/* ============================================================
 * 正式后端实现（字段契约见 ARCHITECTURE.md）
 * ============================================================ */
const remote = {
  categories() {
    return http.get('/catalog/categories');
  },
  list(query) {
    const q = query || {};
    return http.get('/products', {
      scene: q.scene === 'all' ? '' : q.scene,
      vessel: q.vessel === '全部' ? '' : q.vessel,
      craft: q.craft === 'all' ? '' : q.craft,
      craft_sub: q.craftSub,
      region: q.region === 'all' ? '' : q.region,
      shop_id: q.shopId,
      keyword: q.keyword,
      sort: q.sort,
      page: q.page || 1,
      page_size: q.pageSize || 50
    }).then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  get(id) {
    return http.get('/products/' + id);
  },
  similar(params) {
    const p = params || {};
    return http.get('/products/similar', {
      base_ids: (p.baseIds || []).join(','),
      exclude_ids: (p.excludeIds || []).join(','),
      limit: p.limit || 6
    }).then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },

  related(id, limit) {
    return http.get('/products/' + id + '/related', { limit: limit || 6 })
      .then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  }
};

module.exports = { local, remote };
