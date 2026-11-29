// services/productAdmin.service.js — 商品管理（匠人端）业务编排（P2-B）
//
// 分工：
//   repository（productAdmin.repository.js）：只放路径与请求形状
//   service（本文件）                       ：当前店铺、状态机、校验、上传编排、错误话术
//   page                                    ：渲染与交互，不直接调 repository
//
// 三条硬规则：
//   1. **店铺必须显式**：所有读写都把当前 shop 的 id/sid 带下去；没有"默认第一家"。
//      多店且未选择时返回 needPick，由页面让用户选（复用 P1 utils/currentShop）。
//   2. **状态机只有一处**：ACTIONS 是唯一事实来源，页面按钮、服务端允许集、测试断言都读它。
//   3. **失败必须能被看见**：写操作抛错 + 提示一次，成功提示只在成功分支弹；
//      后端 501（接口未就绪）单独文案，不伪装成"保存成功"。

const env = require('../config/env');
const feedback = require('../core/feedback');
const merchant = require('./merchant.service');
const repo = require('../repositories/productAdmin.repository');

/* ============================================================
 * 状态与动作（唯一事实来源）
 * ============================================================ */

const STATUS_TEXT = {
  draft: '草稿',
  pending: '待审核',
  on_sale: '在售',
  off_shelf: '已下架',
  rejected: '已驳回'
};

/**
 * 每个状态下允许的动作。
 *
 * 有意为之的两处：
 *   · on_sale **不允许直接编辑**：改价/改描述绕过审核是最常见的漏洞，
 *     必须先下架再改，改完重新提审；
 *   · off_shelf 的"上架"走重新提审（submit → pending），不是直接回到 on_sale，
 *     与 draft→on_sale 被服务端拒绝（P0 用例 D-01）保持同一口径。
 */
const ACTIONS = {
  draft: ['edit', 'submit', 'remove'],
  rejected: ['edit', 'submit', 'remove'],
  pending: [],
  on_sale: ['off_shelf', 'preview'],
  off_shelf: ['edit', 'submit', 'remove', 'preview']
};

/** 可编辑的状态（编辑页据此决定只读/可改） */
const EDITABLE = ['draft', 'rejected', 'off_shelf'];

function actionsOf(status) {
  return (ACTIONS[status] || []).slice();
}

function can(status, action) {
  return actionsOf(status).indexOf(action) > -1;
}

function statusText(status) {
  return STATUS_TEXT[status] || status || '';
}

/** 仓储实现：只有真实后端一种 */
function repoOf() {
  return repo.remote;
}

/* ============================================================
 * 错误话术
 * ============================================================ */

/**
 * 把底层错误翻译成用户能看懂、且能据此行动的话。
 *
 * 501 / 50100 = 后端契约占位尚未实装（P2 正在开发），必须说清"不是你的错"，
 * 否则用户会反复点保存以为网络问题。
 */
function describe(err) {
  if (!err) return '操作失败，请重试';
  if (err.code === repo.UNSUPPORTED_LOCAL) {
    return err.message;
  }
  if (Number(err.code) === 50100 || Number(err.statusCode) === 501) {
    return '商品接口尚未就绪（后端 P2 开发中），本次操作未保存';
  }
  if (Number(err.code) === 40301) return '当前账号没有该店铺的管理权限';
  if (Number(err.code) === 40401) return '作品不存在或不属于当前店铺';
  if (Number(err.code) === 40901) return '当前状态不允许该操作，请刷新后重试';
  return err.message || '操作失败，请重试';
}

function fail(err) {
  const msg = describe(err);
  feedback.toast(msg);
  const e = new Error(msg);
  e.code = err && err.code;
  e.cause = err;
  throw e;
}

/* ============================================================
 * 店铺上下文
 * ============================================================ */

/**
 * 当前操作店铺。
 * @returns {Promise<{shop: object|null, needPick: boolean, shops: Array}>}
 */
async function context() {
  return merchant.resolveCurrent();
}

/**
 * 取"必须有店铺"的上下文；没有店铺时抛可读错误（页面捕获后展示引导）。
 */
async function requireContext() {
  const ctx = await context();
  if (ctx.shop) return ctx;
  const err = new Error(ctx.needPick
    ? '你有多个店铺，请先选择要管理的店铺'
    : '当前账号还没有店铺，请先入驻开店');
  err.code = ctx.needPick ? 'NEED_PICK_SHOP' : 'NO_SHOP';
  throw err;
}

/* ============================================================
 * 读
 * ============================================================ */

/**
 * 管理端作品列表。
 * @param {object} query { status?: 'all'|'draft'|'pending'|'on_sale'|'off_shelf'|'rejected', keyword?, page?, pageSize? }
 */
async function list(query) {
  const ctx = await requireContext();
  try {
    const page = await repoOf().list(ctx.shop.sid, query || {});
    return {
      shop: ctx.shop,
      shops: ctx.shops,
      list: (page.list || []).map(decorate),
      total: page.total,
      page: page.page,
      pageSize: page.pageSize,
      readonly: false    // 只有真实后端一种数据源，写操作永远可用（权限由后端判定）
    };
  } catch (e) {
    return fail(e);
  }
}

/** 详情（编辑回填）：管理端可见全部状态与媒体 key */
async function detail(id) {
  const ctx = await requireContext();
  if (!id) {
    const err = new Error('缺少作品编号');
    err.code = 'INVALID_PARAM';
    throw err;
  }
  try {
    const d = await repoOf().detail(ctx.shop.sid, id);
    if (!d) {
      const err = new Error('作品不存在或不属于当前店铺');
      err.code = 40401;
      throw err;
    }
    return Object.assign(decorate(d), { _raw: d });
  } catch (e) {
    return fail(e);
  }
}

/** 补展示字段：状态文案、可执行动作、封面兜底 */
function decorate(w) {
  const status = w.status || 'draft';
  const cover = w.cover || (w.gallery && w.gallery[0]) || '';
  return Object.assign({}, w, {
    status,
    statusText: statusText(status),
    actions: actionsOf(status),
    editable: EDITABLE.indexOf(status) > -1,
    cover,
    priceText: w.price == null ? '' : String(w.price),
    hue: (w.hue && w.hue.length === 2) ? w.hue : ['#B06550', '#7A4A3A']
  });
}

/* ============================================================
 * 写：基础信息 + 媒体
 * ============================================================ */

/**
 * 新建或更新作品（不含状态迁移）。
 *
 * @param {object} input {
 *   id?: number,            有 id = 编辑
 *   payload: object,        基础信息（见 buildPayload）
 *   media?: object          { cover:{key,url}, gallery:[{key}], introImgs:[{key}], video:{key,...} }
 * }
 * @returns {Promise<{id:number, status:string}>}
 */
async function save(input) {
  const ctx = await requireContext();
  const shopId = ctx.shop.id;
  const r = repoOf();
  const payload = buildPayload(input.payload || {});

  try {
    let saved;
    if (input.id) {
      saved = await r.update(input.id, shopId, payload);
    } else {
      saved = await r.create(shopId, payload);
    }
    const id = (saved && saved.id) || input.id;
    if (!id) {
      const err = new Error('保存成功但服务端未返回作品编号，请刷新列表确认');
      err.code = 'NO_ID';
      throw err;
    }

    // 媒体单独一次：与 P1 店铺装修同一模式（基础信息与素材分开保存，互不覆盖）
    if (input.media) {
      await r.saveProfile(id, mediaPatch(input.media));
    }
    // 新建一律落 draft，再单独调 status 提审：中间断掉时用户能在列表里看到"草稿"，
    // 不会出现"提交了但不知道成功没有"的黑箱
    return { id, status: (saved && saved.status) || 'draft' };
  } catch (e) {
    return fail(e);
  }
}

/**
 * 组装提交体：字段名与 C 端 ProductVO 读字段一致（scene/craft/region 是编码，
 * craftSub 是名称），后端据此解析 catalog_category，前端不需要知道内部 id。
 */
function buildPayload(p) {
  const out = {
    title: String(p.title || '').trim(),
    description: String(p.description || '').trim(),
    price: p.price == null || p.price === '' ? null : Number(p.price),
    stockMode: p.stockMode === 'custom' ? 'custom' : 'spot',
    sizeNote: String(p.sizeNote || '').trim()
  };
  if (p.originalPrice != null && p.originalPrice !== '') out.originalPrice = Number(p.originalPrice);
  if (p.scene) out.scene = p.scene;
  if (p.craft) out.craft = p.craft;
  if (p.craftSub) out.craftSub = p.craftSub;
  if (p.region) out.region = p.region;
  if (out.stockMode === 'spot') out.inventory = Number(p.inventory || 0);
  // 材质四要素（胎质/烧成方式/釉面质感/色釉成分）：发布页采集了就必须提交，
  // 否则 product_attribute 永远为空、编辑回填也只能拿到空值。
  // 始终提交对象：空对象表示"用户清空了四要素"，由后端 applyAttributes 删除旧记录。
  out.material = pickMaterial(p.material);
  return out;
}

/** 只保留后端认识的四个维度键，空值过滤掉（后端对空串也跳过） */
function pickMaterial(raw) {
  const src = raw && typeof raw === 'object' ? raw : {};
  const out = {};
  ['body', 'firing', 'surface', 'pigment'].forEach((k) => {
    const v = String(src[k] == null ? '' : src[k]).trim();
    if (v) out[k] = v;
  });
  return out;
}

/** 媒体补丁：只给 key，不给临时路径，也不给 url（url 由服务端按 key 解析） */
function mediaPatch(media) {
  const patch = {};
  if (media.cover !== undefined) patch.cover = media.cover ? media.cover.key : '';
  if (media.gallery !== undefined) {
    patch.gallery = (media.gallery || []).map((x) => (typeof x === 'string' ? x : x.key)).filter(Boolean);
  }
  if (media.introImgs !== undefined) {
    patch.introImgs = (media.introImgs || []).map((x) => (typeof x === 'string' ? x : x.key)).filter(Boolean);
  }
  if (media.video !== undefined) {
    patch.video = media.video && media.video.key
      ? {
        key: media.video.key,
        posterKey: media.video.posterKey || '',
        durationSeconds: Number(media.video.durationSeconds || 0)
      }
      : null;
  }
  return patch;
}

/* ============================================================
 * 写：状态迁移
 * ============================================================ */

/** 提交审核（draft/rejected/off_shelf → pending） */
async function submit(id) {
  return changeStatus(id, 'pending');
}

/** 下架（on_sale → off_shelf） */
async function offShelf(id) {
  return changeStatus(id, 'off_shelf');
}

async function changeStatus(id, to) {
  const ctx = await requireContext();
  try {
    const res = await repoOf().changeStatus(id, ctx.shop.id, to);
    return res || { id, status: to };
  } catch (e) {
    return fail(e);
  }
}

/** 删除（仅草稿/驳回件；在售与待审不允许，服务端应再校验一次） */
async function remove(id, status) {
  if (status && actionsOf(status).indexOf('remove') < 0) {
    const err = new Error('只有草稿或已驳回的作品可以删除');
    err.code = 40901;
    return fail(err);
  }
  const ctx = await requireContext();
  try {
    await repoOf().remove(id, ctx.shop.id);
    return true;
  } catch (e) {
    return fail(e);
  }
}

/* ============================================================
 * 媒体上传
 * ============================================================ */

/**
 * 上传一个文件，返回 {objectKey, url}。
 * 失败抛错（页面必须中止后续保存），临时路径不会进入任何提交体。
 */
async function upload(filePath) {
  const ctx = await requireContext();
  try {
    const res = await repoOf().uploadMedia(filePath, ctx.shop.id);
    if (!res || !res.objectKey) {
      const err = new Error('上传返回缺少 objectKey，请重试');
      err.code = 'UPLOAD_NO_KEY';
      throw err;
    }
    return { key: res.objectKey, url: res.url || '', contentType: res.contentType || '', sizeBytes: res.sizeBytes || 0 };
  } catch (e) {
    return fail(e);
  }
}

/**
 * W6-1 用户侧接线：删除本次会话误传、且尚未绑定作品的媒体对象。
 *
 * 这是「清理」，不是业务写：失败只留下一条未绑定的 media_object 记录，
 * 不能因为清理失败就阻止用户把图片从表单里移走，所以不抛错、不弹全局错误。
 * 调用方负责只传「本次会话上传且未被别的作品引用」的 key。
 */
async function removeUploadedMedia(objectKey) {
  const key = String(objectKey || '').trim();
  if (!key) return { ok: false, reason: '媒体 key 为空' };
  try {
    await repoOf().deleteMedia(key);
    return { ok: true, objectKey: key };
  } catch (e) {
    return { ok: false, objectKey: key, reason: (e && e.message) || '素材清理失败' };
  }
}

/* ============================================================
 * 校验（提交审核前；服务端仍会再校验一次）
 * ============================================================ */

/**
 * @returns {string[]} 错误文案列表，空数组表示通过
 */
function validateForSubmit(form) {
  const f = form || {};
  const errors = [];
  if (!String(f.title || '').trim()) errors.push('请填写作品标题');
  if (!f.cover && !(f.gallery && f.gallery.length)) errors.push('请至少上传一张作品主图');
  if (!(Number(f.price) > 0)) errors.push('请填写有效的一口价');
  if (!f.scene) errors.push('请选择使用场景');
  if (!f.craft) errors.push('请选择装饰工艺');
  if (!f.region) errors.push('请选择产区窑口');
  if (f.stockMode === 'spot' && !(Number(f.inventory) > 0)) errors.push('现货作品请填写库存件数');
  return errors;
}

/**
 * 存草稿的最低要求：对齐后端 product 表的 NOT NULL 约束（scene_id/craft_id/price）。
 *
 * <p>与 {@link #validateForSubmit} 的差异（有意为之，不是疏漏）：
 * <ul>
 *   <li>草稿<b>不</b>要求图片、产区、现货库存——这些可以后补，提交审核前再补；</li>
 *   <li>草稿仍要求标题/场景/工艺/价格：这四列在数据库层不可为空（或为交易关键字段），
 *       缺失会让首存直接 400，与其等后端拒绝，不如保存前就地拦住。</li>
 * </ul>
 * 返回首条错误文案（页面只弹一条），全部通过返回空数组。
 */
function validateForDraft(form) {
  const f = form || {};
  const errors = [];
  if (!String(f.title || '').trim()) errors.push('请填写作品标题');
  if (!f.scene) errors.push('请选择使用场景');
  if (!f.craft) errors.push('请选择装饰工艺');
  if (!(Number(f.price) > 0)) errors.push('请填写有效的一口价');
  return errors;
}

module.exports = {
  STATUS_TEXT, ACTIONS, EDITABLE,
  statusText, actionsOf, can, describe,
  context, list, detail,
  save, submit, offShelf, remove, changeStatus,
  upload, removeUploadedMedia,
  validateForSubmit, validateForDraft,
  buildPayload, mediaPatch
};
