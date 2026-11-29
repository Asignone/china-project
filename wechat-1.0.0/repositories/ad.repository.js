// repositories/ad.repository.js — 广告位 / 推荐位
//
// 对应数据模型：ad_position / ad_campaign / ad_event / ad_stats_daily。
// 前台只用两件事：首页 Hero 取投放素材、推荐位给作品排权重；曝光/点击上报事件。
// 本地实现复用 utils/ads（后台广告管理页与前台共用同一份 storage）。

const mock = require('../core/mock');
const http = require('../core/http');
const legacy = require('../utils/ads');

const local = {
  ensureSeed() {
    legacy.ensureSeed();
    return mock.write(true);
  },
  // 首页 Hero：无投放时由 service 回落到静态卡
  homeHero(staticCards) {
    return mock.resolve(legacy.homeHero(staticCards));
  },
  // 按推荐位权重重排作品
  applyRec(items, position) {
    return mock.resolve(legacy.applyRec(items, position));
  },
  liveAt(position) {
    return mock.resolve(legacy.liveAt(position));
  },
  track(id, type) {
    legacy.track(id, type);
    return mock.write(true);
  }
};

const remote = {
  ensureSeed() { return Promise.resolve(true); },
  homeHero() {
    return http.get('/ads/home/hero').then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  applyRec(items) {
    // 远程：推荐顺序由服务端 /products?sort=recommend 返回，前端不再重排
    return Promise.resolve(items);
  },
  liveAt(position) {
    return http.get('/ads/live', { position }).then((res) => (Array.isArray(res) ? res : (res && res.list) || []));
  },
  track(id, type) {
    return http.post('/ads/events', { campaign_id: id, event_type: type }, { auth: false }).catch(() => true);
  }
};

module.exports = { local, remote };
