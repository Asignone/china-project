// data/shops.js — 商家（匠人店铺）数据层
// 平台为"顾客 / 商家（匠人）/ 平台"三方；公司或个人均可入驻开店，
// 每个商家拥有独立店铺页（头像 + 简介 + 短视频 + 作品搜索 + 留言 + 分享 + 收藏）
// 店铺由作品库中的匠人聚合而来，并补充店铺专属信息（店名 / 简介 / 短视频 / 粉丝数）

const { works, LEVELS } = require('./products');

/* ============================================================
 * 店铺补充信息（按匠人姓名索引）
 * video.url 留空 => 店铺简介区显示"短视频海报占位"，填入 CDN 地址即自动播放
 * ============================================================ */
const SHOP_EXTRA = {
  章景泰: {
    shopName: '景泰天青窑',
    intro: '三代柴窑世家，专攻天青釉与汝窑系。窑口坐落景德镇三宝村，坚持一窑一色、不做复烧，每只杯盏开片皆自然天成。',
    video: { url: '', title: '柴窑开窑实录 · 三日一窑', duration: '01:24' },
    fans: 12860, since: 2019
  },
  程素云: {
    shopName: '素云粉彩工作室',
    intro: '省级陶瓷艺术大师，从业三十一年，工笔粉彩一脉。荷塘、仕女、花鸟皆有代表作，坚持纯手绘不用贴花。',
    video: { url: '', title: '一笔一色 · 粉彩手绘过程', duration: '02:06' },
    fans: 20530, since: 2017
  },
  江远山: {
    shopName: '远山青花堂',
    intro: '专做传统青花，苏麻离青发色。缠枝莲、海水江崖纹为看家题材，独立拉坯绘制，尺寸克重皆可定制。',
    video: { url: '', title: '青花分水技法演示', duration: '00:58' },
    fans: 8760, since: 2020
  },
  何守正: {
    shopName: '守正颜色釉馆',
    intro: '四十年窑火生涯，主攻铜红釉系——郎窑红、祭红、豇豆红。窑变孤品居多，一器一价，支持视频验货。',
    video: { url: '', title: '郎窑红入窑全记录', duration: '03:12' },
    fans: 34200, since: 2015
  },
  苏晚晴: {
    shopName: '晚晴小筑',
    intro: '景漂青年匠人，影青与釉里红爱好者。器型轻巧现代，适配年轻人的日常茶席，价格亲民。',
    video: { url: '', title: '手作茶则的一天', duration: '01:02' },
    fans: 5240, since: 2022
  },
  郑其航: {
    shopName: '其航建盏坊',
    intro: '福建建阳水吉本地窑口，铁系结晶釉专研。兔毫、油滴、鹧鸪斑皆有稳定品格，斗茶器标准器。',
    video: { url: '', title: '龙窑柴烧 · 兔毫成因', duration: '02:35' },
    fans: 15680, since: 2018
  },
  林若云: {
    shopName: '若云器物',
    intro: '偏爱月白与海棠，做温润舒展的花器与茶器。主张"器物要留一点呼吸感"，器型不做满。',
    video: { url: '', title: '海棠花口成型', duration: '01:18' },
    fans: 9640, since: 2019
  },
  温小满: {
    shopName: '小满粗陶',
    intro: '粗陶与化妆土路线，保留手捏起伏与颗粒手感。早餐杯碟成套，是很多家庭的日常口粮器。',
    video: { url: '', title: '手捏早餐杯', duration: '00:46' },
    fans: 6890, since: 2021
  },
  沈砚秋: {
    shopName: '砚秋珍藏瓷',
    intro: '三十五年功力，豇豆红、石榴尊等传统吉祥器型见长。作品多入藏家序列，支持溯源与证书。',
    video: { url: '', title: '豇豆红窑变赏析', duration: '01:52' },
    fans: 41200, since: 2014
  },
  顾承钧: {
    shopName: '承钧曜变工作室',
    intro: '专研曜变与油滴，窑变成瓷率极低。每盏附窑位记录与显微照片，可视频看茶变。',
    video: { url: '', title: '曜变盏的虹彩', duration: '01:33' },
    fans: 18740, since: 2017
  },
  赵明堂: {
    shopName: '明堂汝窑',
    intro: '汝州本地窑口，以玛瑙入釉，天青釉温润内敛。香灰胎、蝉翼纹为标准特征，主攻食器与陈设。',
    video: { url: '', title: '玛瑙入釉 · 汝窑配釉', duration: '02:20' },
    fans: 26310, since: 2016
  },
  孟迟: {
    shopName: '孟迟雕塑工作室',
    intro: '主攻青白瓷堆雕与吉祥造像，童子、瑞兽系列憨态可掬。适合案头陈设与节庆礼赠。',
    video: { url: '', title: '堆塑童子成型', duration: '00:52' },
    fans: 7320, since: 2020
  },
  叶知秋: {
    shopName: '知秋青瓷',
    intro: '龙泉青瓷新一代匠人，粉青、梅子青与哥窑开片兼修。刻花水波与金丝铁线为招牌。',
    video: { url: '', title: '龙泉青瓷刻花', duration: '01:27' },
    fans: 11290, since: 2018
  },
  陆云舟: {
    shopName: '云舟瓷画馆',
    intro: '国画功底出身，以瓷为纸做新彩青绿山水瓷板画。可定制尺寸与题材，含装裱与挂装指导。',
    video: { url: '', title: '瓷板画皴法演示', duration: '02:48' },
    fans: 22780, since: 2016
  },
  许清和: {
    shopName: '清和瓷花',
    intro: '德化白瓷捏花专研，做 jewelry 级轻量瓷饰。瓷花、项链、耳饰成系列，日常佩戴无负担。',
    video: { url: '', title: '一朵瓷花的诞生', duration: '01:09' },
    fans: 14860, since: 2019
  },
  范仲陶: {
    shopName: '仲陶紫砂',
    intro: '宜兴原矿紫泥全手工，素面无饰见功底。石瓢、仿古、西施等经典器型，泡养日久自成包浆。',
    video: { url: '', title: '全手工打泥条', duration: '02:02' },
    fans: 29840, since: 2015
  }
};

// 匠人标签（主营描述）来自其作品工艺，取前两项
function mainTagsOf(name) {
  const ws = works.filter((w) => w.artisan.name === name);
  const set = [];
  ws.forEach((w) => (w.tags || []).forEach((t) => { if (!set.includes(t)) set.push(t); }));
  return set.slice(0, 4);
}

/* ============================================================
 * 构建店铺列表
 * ============================================================ */
function build() {
  const list = [];
  const index = {};
  works.forEach((w) => {
    const n = w.artisan.name;
    if (index[n]) return;
    const extra = SHOP_EXTRA[n] || {};
    const shop = {
      sid: 's' + (list.length + 1),
      artisan: n,
      shopName: extra.shopName || `${n} · 手作工坊`,
      avatarText: n[0],
      level: w.level,
      levelText: LEVELS[w.level],
      years: w.artisan.years,
      city: w.artisan.city,
      rate: w.artisan.rate,
      region: w.region,
      hue: w.hue,
      intro: extra.intro || `${n}，${w.artisan.city}，从业 ${w.artisan.years} 年，好评率 ${w.artisan.rate}%。专注陶瓷手作，坚持原创设计与手工成型。`,
      tags: mainTagsOf(n),
      video: {
        url: (extra.video && extra.video.url) || '',
        title: (extra.video && extra.video.title) || '店铺短视频',
        duration: (extra.video && extra.video.duration) || '00:40',
        poster: w.cover
      },
      fans: extra.fans || 3200,
      since: extra.since || 2020,
      cert: w.level === 'master' ? '平台认证 · 大师工作室' : w.level === 'premium' ? '平台优选 · 已实名认证' : '平台认证 · 已实名认证'
    };
    index[n] = shop;
    list.push(shop);
  });
  return { list, index };
}

const { list: shops, index: shopIndex } = build();

// 取某店铺的作品
function worksOfShop(sid) {
  const shop = shopIndex[Object.keys(shopIndex).find((k) => shopIndex[k].sid === sid)];
  if (!shop) return [];
  return works.filter((w) => w.artisan.name === shop.artisan);
}

// 按店铺 sid 取店铺
function getShop(sid) {
  return shops.find((s) => s.sid === sid) || null;
}

// 按匠人姓名取店铺
function getShopByArtisan(name) {
  return shopIndex[name] || null;
}

module.exports = { shops, worksOfShop, getShop, getShopByArtisan, shopIndex };
