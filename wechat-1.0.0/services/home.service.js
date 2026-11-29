// services/home.service.js — 首页数据组装
// Hero 与推荐位由后台投放驱动，无投放时回落静态卡 / 自然顺序。

const repos = require('../repositories/index.js');
const catalog = require('./catalog.service');
const feedback = require('../core/feedback');

const HOME_LIMIT = 8;

/**
 * Hero 卡片取值：真实投放在投广告优先，其余一律回落静态卡。
 *
 * 必须显式判「非空数组」：`heroCards || staticHero` 里 [] 是真值，
 * 后台没在投广告时接口返回 data: []，会原样覆盖静态卡，首页 Hero 直接空白。
 * 三种异常（空数组 / 非数组 / 请求失败）都只在广告位这一层回落，
 * 不影响同一次 load 里的推荐位与匠人故事。
 */
function pickHero(remoteCards, staticHero) {
  const fallback = Array.isArray(staticHero) ? staticHero : [];
  if (Array.isArray(remoteCards) && remoteCards.length) return remoteCards;
  return fallback;
}

async function load(staticHero) {
  try {
    const [dict, works, shops, heroCards] = await Promise.all([
      catalog.dict(),
      catalog.list({}),
      repos.shop.list().catch(() => []),
      // 单个广告位接口失败不应把整页打成空态：就地吞掉，交给 pickHero 回落静态卡
      repos.ad.homeHero(staticHero || []).catch(() => null)
    ]);

    const scored = await repos.ad.applyRec(works, 'home_rec');
    const list = (scored || works).slice(0, HOME_LIMIT);

    const masters = (shops || []).filter((s) => s.level === 'master').slice(0, 5);
    const stories = masters.map((s) => {
      const first = (works || []).find((w) => w.artisan && w.artisan.name === s.artisan) || {};
      return {
        name: s.artisan,
        shopName: s.shopName,
        city: s.city,
        avatar: s.avatarText,
        cover: first.cover || '',
        sid: s.sid
      };
    });

    return { heroCards: pickHero(heroCards, staticHero), stories, list, total: (works || []).length, dict };
  } catch (e) {
    feedback.error(e, '首页加载失败');
    return { heroCards: Array.isArray(staticHero) ? staticHero : [], stories: [], list: [], total: 0, dict: {} };
  }
}

// 曝光打点：拿到当前在投 Hero 后逐个上报（失败不打扰用户）
function exposure(cards) {
  const live = (cards || []).filter((c) => c && c.id);
  if (!live.length) return;
  repos.ad.liveAt('home_hero').then((list) => {
    (list || live).forEach((a) => repos.ad.track(a.id, 'impression'));
  }).catch(() => {});
}

function track(id, type) {
  if (!id) return;
  repos.ad.track(id, type).catch(() => {});
}

module.exports = { load, exposure, track, HOME_LIMIT };
