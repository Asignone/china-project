// data/products.js — 执瓷一期模拟数据
// 分类体系严格对齐《一.docx》市集四大维度：
//   维度一 · 使用场景（一级导航 Tab）      -> scenes
//   维度二 · 装饰工艺（核心筛选/二级标签） -> crafts
//   维度三 · 材质与烧成（进阶筛选器）      -> MATERIALS
//   维度四 · 产区与窑口（地理标签）        -> regions
// 商品统一"一口价/闪购"模式；匠人认证分级：认证/优选/大师
// cover 为演示用远端图（原型阶段，urlCheck=false 下可加载；无网络时卡片显示底色渐变兜底）

const LEVELS = { cert: '认证匠人', premium: '优选匠人', master: '陶瓷大师' };

/* ============================================================
 * 维度一 · 使用场景（一级导航 Tab）
 * 用户痛点：大多数买家是"生活刚需"驱动，先想好"我要买来干嘛"
 * ============================================================ */
const scenes = [
  {
    id: 'all', name: '全部', icon: '✦', short: '全部',
    desc: '执瓷全部手作',
    subs: ['全部'], hot: []
  },
  {
    id: 'tea', name: '茶事雅集', icon: '🍵', short: '茶事',
    desc: '主人杯 · 盖碗 · 茶壶',
    subs: ['主人杯', '盖碗', '茶壶', '公道杯', '茶宠', '干泡台'],
    hot: ['柴烧', '手绘'],
    note: '平台核心品类 · 强调适茶性与包浆变化'
  },
  {
    id: 'dining', name: '酒食之器', icon: '🍶', short: '酒食',
    desc: '分酒器 · 温酒壶 · 餐具',
    subs: ['分酒器', '温酒壶', '餐具套装', '大汤碗', '调味罐'],
    hot: ['无铅釉料', '手工肌理'],
    note: '突出安全釉料(无铅)与送礼场景'
  },
  {
    id: 'study', name: '文房清供', icon: '🖌️', short: '文房',
    desc: '笔洗 · 香插 · 花器',
    subs: ['笔洗', '笔筒', '水盂', '砚台', '香插', '花器'],
    hot: ['刻字', '浮雕'],
    note: '对标文人风雅 · 支持定制刻字'
  },
  {
    id: 'space', name: '空间陈设', icon: '🏠', short: '陈设',
    desc: '大花瓶 · 瓷板画 · 摆件',
    subs: ['大花瓶', '瓷板画', '雕塑摆件', '艺术壁挂', '落地大缸'],
    hot: ['3D展示', '玄关场景'],
    note: '高客单价区 · 主打装饰画/玄关场景'
  },
  {
    id: 'wear', name: '随身佩戴', icon: '📿', short: '佩戴',
    desc: '项链 · 手串 · 耳饰',
    subs: ['陶瓷项链', '手串', '耳饰', '衣扣', '皮带扣'],
    hot: ['轻量化', '精细手工'],
    note: '年轻"景漂"设计款 · jewelry 级精细手工'
  }
];

/* ============================================================
 * 维度二 · 装饰工艺（核心筛选器 / 二级标签）
 * 与"手工认证"直接挂钩，不同工艺对应不同鉴定标准
 * ============================================================ */
const crafts = [
  { id: 'all', name: '全部工艺', subs: [], check: '' },
  {
    id: 'underglaze', name: '釉下彩绘',
    subs: ['青花', '釉里红', '青花釉里红'],
    check: '重点鉴定是否手绘（区分贴花纸），需上传"绘制过程快放视频"'
  },
  {
    id: 'overglaze', name: '釉上彩绘',
    subs: ['新彩', '粉彩', '珐琅彩', '墨彩'],
    check: '鉴定笔触层次，需放大看"堆料"厚度，杜绝喷墨打印'
  },
  {
    id: 'glaze', name: '颜色釉',
    subs: ['祭红', '郎红', '汝窑天青', '茶叶末', '钧窑窑变'],
    check: '入窑一色出窑万彩，认证配釉秘方与窑位（气窑/柴窑）'
  },
  {
    id: 'carve', name: '雕刻与堆塑',
    subs: ['浮雕', '镂空', '半刀泥', '堆雕', '捏花'],
    check: '鉴定刀痕与手工捏塑指纹，机器雕刻过于规整'
  },
  {
    id: 'paint', name: '陶瓷装饰画',
    subs: ['新彩瓷板画', '古彩壁画'],
    check: '直接关联国画功底，认证作者美术背景'
  },
  {
    id: 'body', name: '素胎与化妆土',
    subs: ['绞胎', '剔花', '黑陶', '白陶'],
    check: '强调不施釉的粗糙手感，鉴定胎土原矿质感'
  }
];

/* ============================================================
 * 维度三 · 材质与烧成（进阶筛选器，默认隐藏于高级选项）
 * ============================================================ */
const MATERIALS = [
  {
    key: 'body', name: '胎质', options: ['硬质瓷', '中温炻器', '低温陶器'],
    tip: '瓷>细腻透光，陶>粗犷透气'
  },
  {
    key: 'firing', name: '烧成方式', options: ['柴窑', '气窑', '电窑'],
    tip: '柴窑有落灰釉与火痕，溢价极高'
  },
  {
    key: 'surface', name: '釉面质感', options: ['哑光', '亮光', '无光釉', '结晶釉', '金属釉'],
    tip: '哑光配新中式，亮光配现代'
  },
  {
    key: 'pigment', name: '色釉成分', options: ['原矿', '色剂'],
    tip: '原矿提供产地溯源'
  }
];

/* ============================================================
 * 维度四 · 产区与窑口（地理标签）
 * ============================================================ */
const regions = [
  { id: 'all', name: '全部产区', feature: '' },
  { id: 'jingdezhen', name: '景德镇窑', feature: '白如玉、明如镜、薄如纸、声如磬', sub: '青花 · 粉彩 · 颜色釉' },
  { id: 'longquan', name: '龙泉窑', feature: '青瓷（梅子青 · 粉青）/ 哥窑开片', sub: '青瓷 · 金丝铁线' },
  { id: 'dehua', name: '德化窑', feature: '猪油白 · 象牙白', sub: '白瓷 · 佛像 · 瓷花' },
  { id: 'yixing', name: '宜兴窑', feature: '紫砂（陶）', sub: '紫砂 · 特殊圈层' },
  { id: 'junru', name: '钧窑/汝窑', feature: '窑变 · 天青釉', sub: '北方窑口' },
  { id: 'jianyang', name: '建阳窑', feature: '铁系结晶釉 · 兔毫/曜变', sub: '建盏 · 斗茶器' }
];

const regionName = (id) => (regions.find((r) => r.id === id) || {}).name || '';
const sceneName = (id) => (scenes.find((s) => s.id === id) || {}).name || '';

// 便捷构造：材质与烧成四要素
const M = (body, firing, surface, pigment) => ({ body, firing, surface, pigment });

/* ============================================================
 * 作品库
 * scene=场景  craft=装饰工艺  craftSub=工艺细分
 * region=产区  sub=二级品类标签  material=材质与烧成
 * ============================================================ */
const works = [
  {
    id: 1001, title: '天青釉柴烧主人杯',
    scene: 'tea', craft: 'glaze', craftSub: '汝窑天青', region: 'jingdezhen',
    sub: ['主人杯', '盖碗'],
    price: 368, original: 428,
    level: 'master',
    artisan: { name: '章景泰', years: 24, city: '江西·景德镇', rate: 99.2 },
    hue: ['#7C9BB0', '#A8C3D4'],
    cover: 'https://images.unsplash.com/photo-1610701596007-11502861dcfa?w=800&q=60',
    tags: ['柴烧', '天青釉', '现货'],
    desc: '柴烧三日方得一窑，天青釉色如雨后初晴。章景泰大师以古法柴窑烧制，杯身开片自然天成，每只皆为孤品。',
    spec: { 材质: '高白泥', 工艺: '柴烧·还原焰', 尺寸: '口径8cm 高5.5cm', 烧成: '1300℃还原烧', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '柴窑', '哑光', '原矿')
  },
  {
    id: 1002, title: '粉彩荷塘手绘盖碗',
    scene: 'tea', craft: 'overglaze', craftSub: '粉彩', region: 'jingdezhen',
    sub: ['盖碗'],
    price: 520, original: 620,
    level: 'master',
    artisan: { name: '程素云', years: 31, city: '江西·景德镇', rate: 99.8 },
    hue: ['#E7A9A9', '#F3C9C1'],
    cover: 'https://images.unsplash.com/photo-1578749556568-bc2c40e68b61?w=800&q=60',
    tags: ['粉彩', '手绘', '大师监制'],
    desc: '工笔粉彩手绘荷塘，一笔一色皆出自程素云老师之手。薄胎透光，盖碗冲泡三才和合。',
    spec: { 材质: '高白泥薄胎', 工艺: '粉彩手绘', 尺寸: '盖碗150ml', 烧成: '1320℃', 年份: 2025, 现货: '否' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1003, title: '青花缠枝莲纹三才杯',
    scene: 'tea', craft: 'underglaze', craftSub: '青花', region: 'jingdezhen',
    sub: ['盖碗'],
    price: 268, original: 318,
    level: 'premium',
    artisan: { name: '江远山', years: 12, city: '江西·景德镇', rate: 98.5 },
    hue: ['#3E5A7A', '#6E8BB0'],
    cover: 'https://images.unsplash.com/photo-1610992015732-2449b76344bc?w=800&q=60',
    tags: ['青花', '缠枝莲', '现货'],
    desc: '正统苏麻离青发色，缠枝莲构图疏朗。江远山匠人独立拉坯绘制，传统青花雅致耐品。',
    spec: { 材质: '仿古泥', 工艺: '青花手绘', 尺寸: '盖碗130ml', 烧成: '1300℃', 年份: 2024, 现货: '是' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1004, title: '郎窑红釉玉壶春瓶',
    scene: 'space', craft: 'glaze', craftSub: '郎红', region: 'jingdezhen',
    sub: ['大花瓶'],
    price: 1280, original: 1580,
    level: 'master',
    artisan: { name: '何守正', years: 40, city: '江西·景德镇', rate: 100 },
    hue: ['#8C1F1F', '#C0392B'],
    cover: 'https://images.unsplash.com/photo-1523800503107-5bc3ba2a6f81?w=800&q=60',
    tags: ['郎窑红', '孤品', '陈设'],
    desc: '郎窑红号称"脱口垂足郎不流"，釉色凝重如血。何守正师傅珍藏窑变孤品，玉壶春瓶温润端庄。',
    spec: { 材质: '紫金土', 工艺: '郎窑红·铜红釉', 尺寸: '高28cm', 烧成: '1290℃还原焰', 年份: 2023, 现货: '是' },
    material: M('硬质瓷', '柴窑', '亮光', '原矿')
  },
  {
    id: 1005, title: '影青梅子青釉茶则',
    scene: 'tea', craft: 'glaze', craftSub: '梅子青', region: 'longquan',
    sub: ['干泡台'],
    price: 128, original: 158,
    level: 'cert',
    artisan: { name: '苏晚晴', years: 6, city: '浙江·龙泉', rate: 97.2 },
    hue: ['#9BB29A', '#C4D2BC'],
    cover: 'https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60',
    tags: ['影青', '梅子青', '现货'],
    desc: '梅子青釉色似青梅初熟，器型简洁素雅。日常茶席的一抹清亮，手作温度触手可及。',
    spec: { 材质: '中白泥', 工艺: '青釉', 尺寸: '长16cm', 烧成: '1290℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '哑光', '原矿')
  },
  {
    id: 1006, title: '兔毫建盏束口盏',
    scene: 'tea', craft: 'glaze', craftSub: '窑变', region: 'jianyang',
    sub: ['主人杯', '茶宠'],
    price: 460, original: 560,
    level: 'master',
    artisan: { name: '郑其航', years: 27, city: '福建·建阳', rate: 99.5 },
    hue: ['#4A3628', '#7A5A3A'],
    cover: 'https://images.unsplash.com/photo-1600585154340-be6161a56a0c?w=800&q=60',
    tags: ['建盏', '兔毫', '窑变'],
    desc: '铁系结晶釉窑变兔毫，丝纹如兔毫纤长。胎体厚重，盏沿微敛，是斗茶的标准器。',
    spec: { 材质: '建阳水吉泥', 工艺: '柴窑·兔毫', 尺寸: '口径9cm', 烧成: '1300℃', 年份: 2024, 现货: '是' },
    material: M('中温炻器', '柴窑', '结晶釉', '原矿')
  },
  {
    id: 1007, title: '月白釉海棠花器',
    scene: 'study', craft: 'glaze', craftSub: '月白釉', region: 'jingdezhen',
    sub: ['花器'],
    price: 388, original: 458,
    level: 'premium',
    artisan: { name: '林若云', years: 10, city: '江西·景德镇', rate: 98.0 },
    hue: ['#AEBFD0', '#D7E1E8'],
    cover: 'https://images.unsplash.com/photo-1567620905732-2d1ec7ab7445?w=800&q=60',
    tags: ['月白釉', '海棠口', '现货'],
    desc: '海棠式花口，月白釉温柔似月光。斜插一枝花便是一室清雅，造型舒展不落俗套。',
    spec: { 材质: '高白泥', 工艺: '月白釉·手工成型', 尺寸: '高12cm 口径10cm', 烧成: '1300℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '哑光', '原矿')
  },
  {
    id: 1008, title: '粗陶手作早餐杯碟组',
    scene: 'dining', craft: 'body', craftSub: '化妆土', region: 'jingdezhen',
    sub: ['餐具套装'],
    price: 188, original: 228,
    level: 'cert',
    artisan: { name: '温小满', years: 5, city: '江西·景德镇', rate: 96.8 },
    hue: ['#B98A6E', '#D8B49A'],
    cover: 'https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60',
    tags: ['粗陶', '早餐杯', '现货'],
    desc: '粗陶质地温润厚实，保留手捏的轻微起伏。杯碟成套，开启有仪式感的一天。',
    spec: { 材质: '粗陶', 工艺: '手捏·化妆土', 尺寸: '杯250ml 碟17cm', 烧成: '1180℃', 年份: 2025, 现货: '是' },
    material: M('低温陶器', '电窑', '无光釉', '原矿')
  },
  {
    id: 1009, title: '豇豆红釉石榴尊',
    scene: 'space', craft: 'glaze', craftSub: '祭红', region: 'jingdezhen',
    sub: ['雕塑摆件'],
    price: 2180, original: 2680,
    level: 'master',
    artisan: { name: '沈砚秋', years: 35, city: '江西·景德镇', rate: 99.9 },
    hue: ['#A04A3A', '#C87B6A'],
    cover: 'https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?w=800&q=60',
    tags: ['豇豆红', '石榴尊', '收藏'],
    desc: '豇豆红釉娇艳而含蓄，窑口难仿。石榴尊寓意多子多福，为重要节庆与馈赠雅器。',
    spec: { 材质: '细白瓷', 工艺: '铜红釉·豇豆红', 尺寸: '高18cm', 烧成: '1280℃', 年份: 2023, 现货: '否' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1010, title: '天目曜变茶盏',
    scene: 'tea', craft: 'glaze', craftSub: '窑变', region: 'jianyang',
    sub: ['主人杯'],
    price: 1560, original: 1860,
    level: 'premium',
    artisan: { name: '顾承钧', years: 16, city: '福建·建阳', rate: 98.8 },
    hue: ['#2E2A3A', '#5A4A6E'],
    cover: 'https://images.unsplash.com/photo-1600585152220-90363fe7e115?w=800&q=60',
    tags: ['曜变', '孤品', '茶人'],
    desc: '釉面光斑如夜空中之曜目，转动见彩。曜变成瓷率极低，此盏为顾承钧近年稀见作品。',
    spec: { 材质: '建窑泥', 工艺: '曜变·还原烧', 尺寸: '口径8.5cm', 烧成: '1300℃', 年份: 2024, 现货: '是' },
    material: M('中温炻器', '柴窑', '结晶釉', '原矿')
  },
  {
    id: 1011, title: '汝窑天青釉莲花碗',
    scene: 'dining', craft: 'glaze', craftSub: '汝窑天青', region: 'junru',
    sub: ['大汤碗'],
    price: 698, original: 828,
    level: 'master',
    artisan: { name: '赵明堂', years: 33, city: '河南·汝州', rate: 99.6 },
    hue: ['#9FB5C9', '#C6D2DC'],
    cover: 'https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60',
    tags: ['汝窑', '天青', '香灰胎'],
    desc: '以玛瑙入釉，天青釉色温润内敛，蝉翼纹自然天成。莲花碗形出淤泥而不染之姿。',
    spec: { 材质: '香灰胎', 工艺: '汝窑·玛瑙釉', 尺寸: '口径16cm', 烧成: '1260℃', 年份: 2024, 现货: '否' },
    material: M('硬质瓷', '气窑', '无光釉', '原矿')
  },
  {
    id: 1012, title: '青白瓷婴戏童子摆件',
    scene: 'space', craft: 'carve', craftSub: '堆雕', region: 'jingdezhen',
    sub: ['雕塑摆件'],
    price: 320, original: 388,
    level: 'cert',
    artisan: { name: '孟迟', years: 8, city: '江西·景德镇', rate: 97.5 },
    hue: ['#BFCFC4', '#DDE6DE'],
    cover: 'https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60',
    tags: ['青白瓷', '婴戏', '现货'],
    desc: '童子抱鱼造型憨态可掬，青白瓷透亮润泽。吉祥寓意年年有余，为案头妙趣之作。',
    spec: { 材质: '影青瓷', 工艺: '模印·堆塑', 尺寸: '高10cm', 烧成: '1300℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1013, title: '青花缠枝分酒器温酒壶套装',
    scene: 'dining', craft: 'underglaze', craftSub: '青花', region: 'jingdezhen',
    sub: ['分酒器', '温酒壶'],
    price: 468, original: 568,
    level: 'premium',
    artisan: { name: '江远山', years: 12, city: '江西·景德镇', rate: 98.5 },
    hue: ['#41618A', '#7C9CC0'],
    cover: 'https://images.unsplash.com/photo-1610992015732-2449b76344bc?w=800&q=60',
    tags: ['青花', '分酒器', '无铅釉料'],
    desc: '一套一壶二分酒，宴客温酒皆宜。釉料无铅安全，手工青花缠枝，酒席上的体面之器。',
    spec: { 材质: '高白泥', 工艺: '青花手绘', 尺寸: '壶220ml 杯35ml', 烧成: '1300℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1014, title: '龙泉粉青釉笔洗',
    scene: 'study', craft: 'glaze', craftSub: '粉青', region: 'longquan',
    sub: ['笔洗', '水盂'],
    price: 356, original: 428,
    level: 'premium',
    artisan: { name: '叶知秋', years: 14, city: '浙江·龙泉', rate: 98.6 },
    hue: ['#9DBFAE', '#C9DED0'],
    cover: 'https://images.unsplash.com/photo-1611545368553-1a6a10a7a5c6?w=800&q=60',
    tags: ['龙泉青瓷', '粉青', '文房'],
    desc: '粉青釉厚润如凝脂，器壁刻水波暗纹。洗笔之余亦是一方案头清供。',
    spec: { 材质: '龙泉瓷土', 工艺: '粉青釉·刻花', 尺寸: '口径13cm', 烧成: '1300℃', 年份: 2024, 现货: '是' },
    material: M('硬质瓷', '气窑', '哑光', '原矿')
  },
  {
    id: 1015, title: '新彩山水瓷板画「远岫」',
    scene: 'space', craft: 'paint', craftSub: '新彩瓷板画', region: 'jingdezhen',
    sub: ['瓷板画', '艺术壁挂'],
    price: 3680, original: 4280,
    level: 'master',
    artisan: { name: '陆云舟', years: 29, city: '江西·景德镇', rate: 99.7 },
    hue: ['#5E6B7A', '#93A3B2'],
    cover: 'https://images.unsplash.com/photo-1577223625816-7546f13df25d?w=800&q=60',
    tags: ['瓷板画', '新彩', '大师手绘'],
    desc: '以瓷为纸，新彩绘青绿远岫。陆云舟兼具国画功底，一笔一皴皆是山水气韵。',
    spec: { 材质: '瓷板', 工艺: '新彩手绘', 尺寸: '60×40cm', 烧成: '780℃烤花', 年份: 2024, 现货: '是' },
    material: M('硬质瓷', '电窑', '亮光', '原矿')
  },
  {
    id: 1016, title: '德化白瓷瓷花耳饰',
    scene: 'wear', craft: 'carve', craftSub: '捏花', region: 'dehua',
    sub: ['耳饰', '陶瓷项链'],
    price: 168, original: 208,
    level: 'cert',
    artisan: { name: '许清和', years: 7, city: '福建·德化', rate: 97.8 },
    hue: ['#EDE6DA', '#FBF6EE'],
    cover: 'https://images.unsplash.com/photo-1580301762395-203c3c24cc33?w=800&q=60',
    tags: ['德化白瓷', '瓷花', '轻量化'],
    desc: '象牙白瓷手捏成一朵瓷花，轻若无物。jewelry 级精细手工，日常佩戴亦不觉负担。',
    spec: { 材质: '德化高岭土', 工艺: '手捏瓷花·925银针', 尺寸: '长2.6cm', 烧成: '1280℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '电窑', '亮光', '原矿')
  },
  {
    id: 1017, title: '哥窑金丝铁线大瓶',
    scene: 'space', craft: 'glaze', craftSub: '开片', region: 'longquan',
    sub: ['大花瓶', '落地大缸'],
    price: 2880, original: 3380,
    level: 'master',
    artisan: { name: '叶知秋', years: 14, city: '浙江·龙泉', rate: 98.6 },
    hue: ['#8E8B7A', '#BAB5A0'],
    cover: 'https://images.unsplash.com/photo-1523800503107-5bc3ba2a6f81?w=800&q=60',
    tags: ['哥窑', '金丝铁线', '玄关陈设'],
    desc: '开片金丝铁线交织如网，粗粝与温润同体。高挑器型适配玄关与客厅落地陈设。',
    spec: { 材质: '龙泉瓷土', 工艺: '哥窑·自然开片', 尺寸: '高46cm', 烧成: '1300℃', 年份: 2023, 现货: '是' },
    material: M('硬质瓷', '气窑', '无光釉', '原矿')
  },
  {
    id: 1018, title: '祭红釉莲瓣香插',
    scene: 'study', craft: 'glaze', craftSub: '祭红', region: 'jingdezhen',
    sub: ['香插'],
    price: 198, original: 248,
    level: 'cert',
    artisan: { name: '温小满', years: 5, city: '江西·景德镇', rate: 96.8 },
    hue: ['#9C2B2B', '#C85A4A'],
    cover: 'https://images.unsplash.com/photo-1610701596007-11502861dcfa?w=800&q=60',
    tags: ['祭红', '香插', '现货'],
    desc: '祭红釉色沉静，莲瓣托座承一炷线香。燃香时釉面映光，是书房里的一点静气。',
    spec: { 材质: '高白泥', 工艺: '祭红釉·铜红', 尺寸: '口径5cm', 烧成: '1290℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  },
  {
    id: 1019, title: '宜兴紫砂素面石瓢壶',
    scene: 'tea', craft: 'body', craftSub: '素胎', region: 'yixing',
    sub: ['茶壶'],
    price: 1580, original: 1880,
    level: 'master',
    artisan: { name: '范仲陶', years: 38, city: '江苏·宜兴', rate: 99.8 },
    hue: ['#6B4A38', '#9C7256'],
    cover: 'https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?w=800&q=60',
    tags: ['紫砂', '石瓢', '原矿泥'],
    desc: '原矿紫泥全手工，素面无饰更见功底。石瓢壶出水爽利，泡养日久自有温润包浆。',
    spec: { 材质: '原矿紫泥', 工艺: '全手工·素胎', 尺寸: '容量200ml', 烧成: '1180℃', 年份: 2024, 现货: '是' },
    material: M('低温陶器', '电窑', '无光釉', '原矿')
  },
  {
    id: 1020, title: '青花釉里红陶瓷手串',
    scene: 'wear', craft: 'underglaze', craftSub: '青花釉里红', region: 'jingdezhen',
    sub: ['手串', '陶瓷项链'],
    price: 268, original: 328,
    level: 'premium',
    artisan: { name: '苏晚晴', years: 6, city: '江西·景德镇', rate: 97.2 },
    hue: ['#3E5A7A', '#A8503F'],
    cover: 'https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?w=800&q=60',
    tags: ['釉里红', '手串', '轻量化'],
    desc: '青花与釉里红同器而烧，红蓝相映成趣。瓷珠轻巧贴合腕间，是"景漂"设计款的小心机。',
    spec: { 材质: '高白泥', 工艺: '青花釉里红·手工穿珠', 尺寸: '珠径8mm', 烧成: '1300℃', 年份: 2025, 现货: '是' },
    material: M('硬质瓷', '气窑', '亮光', '原矿')
  }
];

const banners = [
  { id: 1, title: '大师手作 · 景德镇', sub: '柴烧季 · 孤品首发', hue: ['#B06550', '#8C4A38'] },
  { id: 2, title: '优选匠人认证', sub: '每一件都经过程见证', hue: ['#4E7499', '#36587A'] },
  { id: 3, title: '一口价闪购', sub: '七天无理由退换', hue: ['#7A8C5E', '#5A6E44'] }
];

/* ============================================================
 * 首页视频广告位
 * url 留空 => 显示海报占位（不报错）；填入视频地址后自动启用播放
 * 上线务必用 CDN 的 https 地址（小程序主包 2MB 限制，视频勿打进主包）
 * 例：url: 'https://your-cdn.com/zhici/ad.mp4'
 * ============================================================ */
const videoAds = [
  {
    id: 'ad-001',
    tag: '广告',
    title: '土与火的轮回',
    sub: '执瓷 · 品牌概念片',
    url: '',
    poster: 'https://images.unsplash.com/photo-1565193566173-7a0ee3dbe261?w=800&q=60',
    hue: ['#B06550', '#6E3B2A'],
    link: '' // 留空则不跳转；可填内页路径
  }
];

/* ============================================================
 * 首页英雄卡（Etsy 风格左右分屏：左侧文字 + 右侧大图）
 * ============================================================ */
const heroCards = [
  {
    id: 'ad', type: 'video',
    title: '土与火的轮回',
    sub: '执瓷 · 品牌概念片',
    cta: '观看短片',
    img: videoAds[0].poster,
    bg: '#6E3B2A'
  },
  {
    id: 'h1', type: 'banner',
    title: '大师手作 · 景德镇',
    sub: '柴烧季 · 孤品首发',
    cta: '立即选购',
    img: works[0].cover,
    bg: '#B06550'
  },
  {
    id: 'h2', type: 'banner',
    title: '优选匠人认证',
    sub: '每一件都经过程见证',
    cta: '了解认证',
    img: works[1].cover,
    bg: '#4E7499'
  }
];

// 兼容旧引用（首页原"茶器/花器/…"已升级为场景一级导航）
const categories = scenes.map((s) => ({ id: s.id, name: s.name, icon: s.icon }));

module.exports = {
  categories, scenes, crafts, MATERIALS, regions,
  works, banners, videoAds, heroCards, LEVELS,
  sceneName, regionName
};
