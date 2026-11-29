// services/recommend.service.js — 推荐位
// 作品相似度：同场景 3 分 / 同工艺 2 分 / 大师作品 1 分；无参照时按匠人等级。
// 店铺推荐：粉丝数倒序。正式环境可整体替换为服务端推荐接口。

const repos = require('../repositories/index.js');
const catalog = require('./catalog.service');
const feedback = require('../core/feedback');

async function similar(params) {
  const p = params || {};
  try {
    return await catalog.similar({
      baseIds: p.baseIds || [],
      excludeIds: p.excludeIds || [],
      limit: p.limit || 6
    });
  } catch (e) {
    feedback.error(e, '推荐加载失败');
    return [];
  }
}

async function shops(params) {
  const p = params || {};
  try {
    const list = await repos.shop.list();
    const exclude = p.excludeSids || [];
    return (list || [])
      .filter((s) => exclude.indexOf(s.sid) < 0)
      .slice()
      .sort((a, b) => (b.fans || 0) - (a.fans || 0))
      .slice(0, p.limit || 3);
  } catch (e) {
    feedback.error(e, '店铺推荐加载失败');
    return [];
  }
}

module.exports = { similar, shops };
