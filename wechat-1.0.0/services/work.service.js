// services/work.service.js — 作品详情聚合
//
// 详情页需要：作品本体 + 类目文案 + 店铺 + 评价统计 + 收藏态 + 购物车角标。
// 这些来自 5 个数据源，聚合放在服务层，页面只做一次 setData。

const repos = require('../repositories/index.js');
const catalog = require('./catalog.service');
const shopService = require('./shop.service');
const reviewService = require('./review.service');
const favoriteService = require('./favorite.service');
const cartService = require('./cart.service');
const historyService = require('./history.service');

/**
 * 详情图集：以服务端返回的真实 gallery / cover 为准（后端已把 object_key 解析成可访问 URL）。
 *
 * 历史实现是拿封面 URL 拼 `?sig=1..3` 造 3 张"假图"：同一张图重复 3 次，
 * 对本地媒体还会拼出无效地址。这里改为只做去重与封面兜底，绝不虚构图片。
 */
function galleryOf(work) {
  const list = [];
  const push = (u) => {
    if (u && typeof u === 'string' && list.indexOf(u) < 0) list.push(u);
  };
  (work.gallery || []).forEach(push);
  push(work.cover);
  return list;
}

async function detail(id) {
  const work = await catalog.byId(id);
  if (!work) return null;

  // 店铺归属优先用详情接口自带的 shop（ShopBrief：sid/shopName/cert），
  // 拿不到时再按匠人姓名反查（兼容旧数据）。不再无条件多发一次 /shops 请求。
  const brief = work.shop && work.shop.sid ? work.shop : null;
  const [dict, shop, reviews, isFav, favCount, cartCount] = await Promise.all([
    catalog.dict(),
    brief ? Promise.resolve(brief)
      : (work.artisan ? shopService.byArtisan(work.artisan.name) : Promise.resolve(null)),
    reviewService.summary(work.id),
    favoriteService.hasWork(work.id),
    favoriteService.count(),
    cartService.count()
  ]);

  const shopSid = (shop && shop.sid) || '';
  let shopWorkCount = 0;
  if (shopSid) {
    try {
      shopWorkCount = (await repos.shop.works(shopSid) || []).length;
    } catch (e) {
      shopWorkCount = 0;   // 附属数据：失败只影响"在店 N 件"，不影响详情主体
    }
  }
  const gallery = galleryOf(work);
  const scene = dict.scenes.find((s) => s.id === work.scene);
  const craft = dict.crafts.find((c) => c.id === work.craft);

  return {
    work,
    levelText: dict.levels[work.level] || '',
    sceneText: (scene && scene.name) || '',
    craftName: (craft && craft.name) || '',
    craftCheck: (craft && craft.check) || '',
    regionRow: dict.regions.find((r) => r.id === work.region) || null,
    materialRows: dict.materials.map((g) => ({
      name: g.name,
      value: (work.material || {})[g.key] || '—'
    })),
    gallery,
    shop,
    shopWorkCount,
    reviews: {
      all: reviews.list,
      page: reviews.list.slice(0, 3),
      count: reviews.count,
      stars: reviews.stars,
      rate: reviews.rate,
      dist: reviews.dist
    },
    isFav,
    favCount,
    cartCount,
    workVideo: (work.video && work.video.url) ? work.video : (work.video || null),
    workImgs: work.introImgs || []
  };
}

// 进入详情页记录足迹（隐私开关在 historyService 内部判断）
function track(work) {
  return historyService.add(work);
}

module.exports = { detail, track, galleryOf };
