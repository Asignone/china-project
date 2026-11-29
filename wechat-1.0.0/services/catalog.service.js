// services/catalog.service.js — 类目字典与作品查询（读）
//
// 职责：
//   · 类目字典（场景 / 工艺 / 产区 / 材质烧成 / 等级）会话级缓存，减少重复请求
//   · 作品列表 / 详情 / 相似推荐查询
//   · 统一异常兜底：读接口失败时返回空集并提示，页面不因网络问题白屏

const repos = require('../repositories/index.js');
const feedback = require('../core/feedback');

let dictCache = null;

async function dict(force) {
  if (dictCache && !force) return dictCache;
  try {
    const data = await repos.catalog.categories();
    dictCache = {
      scenes: data.scenes || [],
      crafts: data.crafts || [],
      regions: data.regions || [],
      materials: data.materials || [],
      levels: data.levels || {},
      vessels: data.vessels || []
    };
  } catch (e) {
    feedback.error(e, '类目加载失败');
    dictCache = { scenes: [], crafts: [], regions: [], materials: [], levels: {}, vessels: [] };
  }
  return dictCache;
}

async function list(query) {
  try {
    return await repos.catalog.list(query || {});
  } catch (e) {
    feedback.error(e, '作品加载失败');
    return [];
  }
}

/**
 * 是否「作品确实不存在 / 已下架」——唯一允许把失败转成 null 的情形。
 *
 * 与后端 ErrorCode 对齐：40401（NOT_FOUND）/ 40410（GONE，HTTP 410）。
 * 401 / 403 / 超时 / 网络失败不属于此列，必须保留原始错误语义。
 */
function isProductUnavailable(e) {
  if (!e) return false;
  const code = Number(e.code);
  if (code === 40401 || code === 40410) return true;
  const status = Number(e.statusCode);
  return status === 404 || status === 410;
}

async function byId(id) {
  try {
    return await repos.catalog.get(id);
  } catch (e) {
    if (isProductUnavailable(e)) {
      // 页面统一提示「作品不存在或已下架」，这里不重复弹一次 toast
      return null;
    }
    console.warn('[catalog.byId] 作品加载失败', (e && e.statusCode) || '', (e && e.message) || '');
    throw e;   // 401/403/超时/网络：原样上抛，由页面按真实原因提示
  }
}

async function similar(params) {
  try {
    return await repos.catalog.similar(params || {});
  } catch (e) {
    feedback.error(e, '推荐加载失败');
    return [];
  }
}

function clearCache() { dictCache = null; }

module.exports = { dict, list, byId, similar, clearCache };
