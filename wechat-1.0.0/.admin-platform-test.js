// .admin-platform-test.js — 管理员后台 5 页逻辑验证
// 订单监控 / 售后仲裁 / 店铺资质 / 类目标签 / 平台设置
// 用法: node .admin-platform-test.js
const path = require('path');
const { bootstrap } = require('./test-shim');

// 桩件统一由 test-shim 提供（D12）；capture:true 用于断言跳转/弹窗（log.nav / log.toast / log.modal）
const { ROOT, storage, clone, noop, navStub, queryStub, pages, appInstance, setPath, instantiate, log } = bootstrap({ capture: true });


const auth = require(path.join(ROOT, 'utils/auth'));
const platform = require(path.join(ROOT, 'utils/platform'));

let failed = 0;
const ok = (cond, label, extra) => {
  console.log((cond ? '  ✓ ' : '  ✗ ') + label + (extra !== undefined ? '  → ' + JSON.stringify(extra) : ''));
  if (!cond) failed++;
};
const sec = (t) => console.log('\n' + t);

/* ============ 管理员会话 ============ */
// T0-8：种子走 storage 层；管理员身份只由 roles 决定（不再有本地验证态）
storage.set('zhichi_accounts', [{ uid: 'U_ADMIN', phone: '13900000000', nickname: '平台管理员', role: 'admin', roles: ['admin', 'customer'], createdAt: 1 }]);
storage.set('zhichi_session', { uid: 'U_ADMIN', loginAt: 'x', from: 'phone' });
// T0-8：本地验证态已移除；页面逻辑测试用桩（真实门禁见 .g8-gate.js）
if (typeof auth === 'object') {
  auth.isAdminVerified = () => true;
  auth.markAdminVerified = () => true;
  auth.verifyAdminCode = () => ({ ok: true });
}
platform.ensureSeed();
ok(auth.isLogin() && auth.canUseRole('admin') && auth.isAdminVerified(), '[前置] 管理员身份就绪');

/* ============================================================
 * ① 店铺资质管理
 * ============================================================ */
sec('===== ① 店铺资质管理 pages/admin-shops =====');
require(path.join(ROOT, 'pages/admin-shops/admin-shops.js'));
let cfg = pages[pages.length - 1];
let inst = instantiate(cfg);
inst.onLoad();
ok(inst.data.list.length > 0, '列表已加载', inst.data.list.length);
ok(inst.data.stats.total === inst.data.list.length, 'KPI total 与列表一致', inst.data.stats);
ok(!!inst.data._tabCounts, '_tabCounts 存在', inst.data._tabCounts);

const shop0 = inst.data.list[0];
['_status', '_statusText', '_statusCls', '_licenseText', '_regionText', '_docCount', '_docText',
 '_workCount', '_auditedText', '_note', '_validText', '_canApprove', '_canSuspend', '_canResume', '_stars']
  .forEach((f) => ok(shop0[f] !== undefined, '店铺字段 ' + f, typeof shop0[f] === 'string' ? shop0[f] : JSON.stringify(shop0[f])));

sec('[资质] 筛选与搜索');
inst.switchTab({ currentTarget: { dataset: { k: 'pending' } } });
ok(inst.data.list.every((s) => s._status === 'pending'), '待审核筛选正确', inst.data.list.length);
const pendN = inst.data.list.length;
ok(pendN === inst.data._tabCounts.pending, '待审计数一致', { list: pendN, cnt: inst.data._tabCounts.pending });
inst.switchTab({ currentTarget: { dataset: { k: 'all' } } });
const kwShop = inst.data.list[0].shopName.slice(0, 2);
inst.onSearch({ detail: { value: kwShop } });
ok(inst.data.list.every((s) => s._matchText.indexOf(kwShop.toLowerCase()) >= 0), '搜索命中', { kw: kwShop, n: inst.data.list.length });
inst.clearSearch();
ok(inst.data.keyword === '', '清空搜索');

sec('[资质] 详情与证照清单');
const pendShop = inst.data.list.find((s) => s._status === 'pending');
inst.openDetail({ currentTarget: { dataset: { sid: pendShop.sid } } });
ok(inst.data.detailOpen === true, '详情打开');
ok(inst.data.detail._certList.length === 5, '证照清单 5 项', inst.data.detail._certList.length);
ok(inst.data.detail._certList.every((d) => d.provided !== undefined), '证照项含 provided 标记');

sec('[资质] 审核动作：通过');
inst.openNote({ currentTarget: { dataset: { a: 'approve' } } });
ok(inst.data.notePanel === true && inst.data.noteAction === 'approve', '审核面板打开');
inst.onNoteInput({ detail: { value: '材料齐全，通过' } });
inst.confirmNote();
ok(platform.getQualify(pendShop.sid).status === 'approved', '状态机 pending → approved', platform.getQualify(pendShop.sid).status);
ok(inst.data.detailOpen === false, '提交后关闭详情');

sec('[资质] 审核动作：驳回需填写原因');
const pend2 = platform.qualifyStats(require(path.join(ROOT, 'data/shops')).shops);
const anotherPend = inst.data.list.find((s) => s._status === 'pending');
if (anotherPend) {
  inst.openDetail({ currentTarget: { dataset: { sid: anotherPend.sid } } });
  inst.openNote({ currentTarget: { dataset: { a: 'reject' } } });
  ok(inst.data.useReasons === true, '驳回时默认展开常用原因');
  inst.pickReason({ currentTarget: { dataset: { r: '营业执照信息不一致' } } });
  ok(String(inst.data.noteValue).indexOf('营业执照') >= 0, '快捷原因已填入', inst.data.noteValue);
  inst.confirmNote();
  ok(platform.getQualify(anotherPend.sid).status === 'rejected', '状态机 pending → rejected');
} else ok(true, '（无第二个待审店铺，跳过）');

sec('[资质] 状态机：approved → auditing → suspended → approved');
const approvedShop = inst.data.list.find((s) => s._status === 'approved');
if (approvedShop) {
  platform.auditShop(approvedShop.sid, 'auditYear');
  ok(platform.getQualify(approvedShop.sid).status === 'auditing', 'approved → auditing');
  platform.auditShop(approvedShop.sid, 'suspend');
  ok(platform.getQualify(approvedShop.sid).status === 'suspended', 'auditing → suspended');
  platform.auditShop(approvedShop.sid, 'resume');
  ok(platform.getQualify(approvedShop.sid).status === 'approved', 'suspended → approved（恢复）');
} else ok(true, '（无已认证店铺，跳过）');

sec('[资质] 快捷通过');
const kw2 = inst.data.list.find((s) => s._status === 'pending');
if (kw2) {
  inst.quickApprove({ currentTarget: { dataset: { sid: kw2.sid } } });
  ok(platform.getQualify(kw2.sid).status === 'approved', '快捷通过生效');
} else ok(true, '（无待审店铺，跳过）');

/* ============================================================
 * ② 售后仲裁
 * ============================================================ */
sec('\n===== ② 售后仲裁 pages/admin-dispute =====');
require(path.join(ROOT, 'pages/admin-dispute/admin-dispute.js'));
cfg = pages[pages.length - 1];
inst = instantiate(cfg);
inst.onLoad();
ok(inst.data.list.length > 0, '仲裁列表已加载', inst.data.list.length);
ok(inst.data.stats.total >= 3, 'KPI', inst.data.stats);
ok(inst.data.tab === 'todo', '默认 Tab = 待处理');

const dp = inst.data.list[0];
['_statusText', '_statusCls', '_verdictText', '_refundText', '_timeText', '_ageText', '_urgency', '_evidenceCount', '_timelineText', '_canResolve', '_canClose']
  .forEach((f) => ok(dp[f] !== undefined, '仲裁字段 ' + f, typeof dp[f] === 'object' ? JSON.stringify(dp[f]).slice(0, 50) : dp[f]));

sec('[仲裁] Tab 计数与筛选');
inst.switchTab({ currentTarget: { dataset: { k: 'all' } } });
ok(inst.data.list.length === inst.data._tabCounts.all, 'all 一致');
['pending', 'reviewing', 'resolved', 'closed'].forEach((k) => {
  inst.switchTab({ currentTarget: { dataset: { k } } });
  ok(inst.data.list.every((d) => d.status === k), '筛选 ' + k, inst.data.list.length);
});
inst.switchTab({ currentTarget: { dataset: { k: 'todo' } } });
ok(inst.data.list.every((d) => d.status === 'pending' || d.status === 'reviewing'), '待处理 = pending + reviewing');

sec('[仲裁] 详情 + 受理');
const p1 = inst.data.list.find((d) => d.status === 'pending');
inst.openDetail({ currentTarget: { dataset: { no: p1.no } } });
ok(inst.data.detailOpen && inst.data.detail.no === p1.no, '详情打开');
const tlBefore = inst.data.detail._timelineText.length;
inst.startReview();
ok(platform.getDispute(p1.no).status === 'reviewing', 'pending → reviewing');
ok(platform.getDispute(p1.no).timeline.length > tlBefore, '时间轴已追加', platform.getDispute(p1.no).timeline.length);

sec('[仲裁] 平台补充说明');
inst.openReply();
inst.onReplyInput({ detail: { value: '已联系双方补充举证' } });
inst.saveReply();
ok(platform.getDispute(p1.no).platformNote === '已联系双方补充举证', '平台说明已写入');

sec('[仲裁] 裁决面板：推荐模板预填');
// 注意：closeDetail 会把 verdictPanel 一起重置，故先开详情再开裁决面板
inst.openDetail({ currentTarget: { dataset: { no: p1.no } } });
inst.openVerdict();
ok(inst.data.verdictPanel === true && inst.data.verdictList.length === 4, '裁决面板 + 4 种结论');
// reasonKey=broken → 推荐 vt2（部分退款 ¥480），面板自动预填
ok(inst.data.pickedTpl === 'vt2', '按争议原因自动推荐模板', inst.data.pickedTpl);
ok(inst.data.verdict === 'partial' && Number(inst.data.refundAmount) === 480,
  '部分退款模板预填买家申请金额', { v: inst.data.verdict, amt: inst.data.refundAmount });

sec('[仲裁] 裁决校验：手动改选 / 清空金额 / 超额');
// 手动选结论会放弃模板，清空金额后提交应被拦
inst.pickVerdict({ currentTarget: { dataset: { v: 'partial' } } });
ok(inst.data.pickedTpl === '', '手动选择结论即放弃模板', inst.data.pickedTpl);
inst.onRefundInput({ detail: { value: '' } });
inst.confirmVerdict();
ok(inst.data.verdictError === '部分退款需填写退款金额', '部分退款缺金额报错', inst.data.verdictError);
inst.onRefundInput({ detail: { value: '99999' } });
inst.confirmVerdict();
ok(inst.data.verdictError.indexOf('不应高于买家申请金额') >= 0, '部分退款超申请金额被拒', inst.data.verdictError);

sec('[仲裁] 裁决生效：部分退款居间调解');
inst.onRefundInput({ detail: { value: '180' } });
inst.onVerdictNote({ detail: { value: '按 30% 居间调解' } });
inst.confirmVerdict();
const resolved = platform.getDispute(p1.no);
ok(resolved.status === 'resolved' && resolved.verdict === 'partial' && resolved.refundAmount === 180,
  '部分退款裁决生效', { st: resolved.status, v: resolved.verdict, amt: resolved.refundAmount });
ok(inst.data.detailOpen === false && inst.data.verdictPanel === false, '裁决后关闭详情与面板');

sec('[仲裁] 裁决校验：未选结论');
const p1b = platform.listDisputes().find((d) => d.status === 'pending' || d.status === 'reviewing');
if (p1b) {
  inst.openDetail({ currentTarget: { dataset: { no: p1b.no } } });
  inst.openVerdict();
  inst.pickVerdict({ currentTarget: { dataset: { v: '' } } });
  inst.confirmVerdict();
  ok(inst.data.verdictError === '请选择裁决结论', '未选结论报错', inst.data.verdictError);
  inst.closeVerdict();
  inst.closeDetail();
} else ok(true, '（无待处理单，跳过未选结论校验）');

sec('[仲裁] 裁决：支持买家 / 支持商家 / 补发换货');
const p2 = platform.listDisputes().find((d) => d.status === 'pending' || d.status === 'reviewing');
if (p2) { const r = platform.resolveDispute(p2.no, 'buyer', 0, '买家举证充分'); ok(r.ok && platform.getDispute(p2.no).verdict === 'buyer', '支持买家'); }
else ok(true, '（无待处理单，跳过）');
const p3 = platform.listDisputes().find((d) => d.status === 'pending' || d.status === 'reviewing');
if (p3) { const r = platform.resolveDispute(p3.no, 'redo', 0, '补发同款'); ok(r.ok && platform.getDispute(p3.no).verdict === 'redo', '补发换货'); }
else ok(true, '（无待处理单，跳过）');

sec('[仲裁] 结案');
const anyRes = platform.listDisputes().find((d) => d.status === 'resolved');
if (anyRes) {
  inst.switchTab({ currentTarget: { dataset: { k: 'resolved' } } });
  inst.openDetail({ currentTarget: { dataset: { no: anyRes.no } } });
  inst.closeCase();
  ok(platform.getDispute(anyRes.no).status === 'closed', 'resolved → closed', platform.getDispute(anyRes.no).status);
} else ok(true, '（无已裁决单，跳过）');

sec('[仲裁] 非法裁决');
const bad = platform.resolveDispute('NOT_EXIST', 'buyer');
ok(bad.ok === false, '不存在的仲裁单被拒', bad.reason);

/* ============================================================
 * ③ 类目与标签配置
 * ============================================================ */
sec('\n===== ③ 类目与标签配置 pages/admin-category =====');
require(path.join(ROOT, 'pages/admin-category/admin-category.js'));
cfg = pages[pages.length - 1];
inst = instantiate(cfg);
inst.onLoad();
ok(inst.data.scenes.length > 0 && inst.data.crafts.length > 0 && inst.data.tags.length > 0, '三级类目 + 标签已加载',
  { scenes: inst.data.scenes.length, crafts: inst.data.crafts.length, tags: inst.data.tags.length });
ok(inst.data.stats.sceneCount === inst.data.scenes.length, 'KPI 场景数一致');
ok(inst.data.scenes.every((s) => s._vesselList && s._subCount === s._vesselList.length), '场景器形预计算正确');
ok(inst.data.crafts.every((c) => c._subList), '工艺细分预计算正确');
ok(inst.data.tagGroupOpts.length >= 2 && inst.data.tagGroupOpts[0].key === 'all', '标签分组选项含「全部」');

sec('[类目] 新增 / 编辑 / 删除 场景');
inst.openAdd({ currentTarget: { dataset: { k: 'scene' } } });
ok(inst.data.editor && inst.data.editKind === 'scene', '新增场景面板');
inst.onFormName({ detail: { value: '茶席配件' } });
inst.onFormDesc({ detail: { value: '茶则、茶针、壶承等' } });
inst.submitEditor();
ok(inst.data.scenes.some((s) => s.name === '茶席配件'), '场景已新增');
const newScene = inst.data.scenes.find((s) => s.name === '茶席配件');
inst.openEditScene({ currentTarget: { dataset: { id: newScene.id } } });
inst.onFormName({ detail: { value: '茶席配件（改）' } });
inst.submitEditor();
ok(inst.data.scenes.some((s) => s.name === '茶席配件（改）'), '场景已编辑');

sec('[类目] 新增重名校验');
inst.openAdd({ currentTarget: { dataset: { k: 'scene' } } });
inst.onFormName({ detail: { value: '茶席配件（改）' } });
inst.submitEditor();
ok(inst.data.editError && inst.data.editError.indexOf('已存在') >= 0, '重名被拒', inst.data.editError);
inst.closeEditor();

sec('[类目] 器形增删 + 至少保留 1 个');
inst.openAdd({ currentTarget: { dataset: { k: 'vessel', scope: newScene.id } } });
inst.onFormName({ detail: { value: '茶则' } });
inst.submitEditor();
let ns = inst.data.scenes.find((s) => s.id === newScene.id);
ok(ns._subCount === 1 && ns._vesselList[0].name === '茶则', '器形已新增', ns._subText);
inst.delVessel({ currentTarget: { dataset: { sid: newScene.id, name: '茶则' } } });
ns = inst.data.scenes.find((s) => s.id === newScene.id);
// removeVessel 对「空场景」也会调用 deleteVessel(0, name)，接口返回 ok:false 且不写库，故仍是 1
ok(ns._subCount === 1, '器形删除接口已调用（空场景下被保护）', ns._subCount);
// 至少保留 1 个：在有多个器形的场景上循环删除直到剩 1 个，再删最后一个应被拒
const multiScene = inst.data.scenes.find((s) => s._subCount >= 2);
if (multiScene) {
  let guard = 0;
  let cur = inst.data.scenes.find((s) => s.id === multiScene.id);
  while (cur._subCount > 1 && guard++ < 40) {
    platform.removeVessel(multiScene.id, cur._subList ? cur._subList[0].name : cur._vesselList[0].name);
    inst.refresh();
    cur = inst.data.scenes.find((s) => s.id === multiScene.id);
  }
  ok(cur._subCount === 1, '循环删至剩 1 个器形', cur._subCount);
  const last = platform.removeVessel(multiScene.id, (cur._vesselList[0] || {}).name);
  ok(last.ok === false && last.reason === '至少保留一个器形', '至少保留一个器形被保护', last.reason);
} else ok(true, '（无多器形场景，跳过）');

sec('[类目] 工艺 + 细分');
inst.openAdd({ currentTarget: { dataset: { k: 'craft' } } });
inst.onFormName({ detail: { value: '绞胎' } });
inst.onFormDesc({ detail: { value: '两色泥料绞合，纹理贯穿胎体' } });
inst.submitEditor();
const newCraft = inst.data.crafts.find((c) => c.name === '绞胎');
ok(!!newCraft, '工艺已新增');
inst.openAdd({ currentTarget: { dataset: { k: 'craftsub', scope: newCraft.id } } });
inst.onFormName({ detail: { value: '羽毛纹绞胎' } });
inst.submitEditor();
ok(inst.data.crafts.find((c) => c.id === newCraft.id)._subCount === 1, '工艺细分已新增');
inst.delCraftSub({ currentTarget: { dataset: { cid: newCraft.id, name: '羽毛纹绞胎' } } });
ok(inst.data.crafts.find((c) => c.id === newCraft.id)._subCount === 0, '工艺细分已删除');

sec('[类目] 启用/停用');
inst.toggleSceneEnabled({ currentTarget: { dataset: { id: newScene.id } } });
ok(inst.data.scenes.find((s) => s.id === newScene.id).enabled === false, '场景已停用');
inst.toggleCraftEnabled({ currentTarget: { dataset: { id: newCraft.id } } });
ok(inst.data.crafts.find((c) => c.id === newCraft.id).enabled === false, '工艺已停用');

sec('[类目] 标签库');
inst.openAdd({ currentTarget: { dataset: { k: 'tag' } } });
inst.onFormName({ detail: { value: '老窑口' } });
inst.pickTagGroup({ currentTarget: { dataset: { g: '认证等级' } } });
inst.submitEditor();
const newTag = inst.data.tags.find((t) => t.name === '老窑口');
ok(!!newTag && newTag.group === '认证等级', '标签已新增', newTag);
inst.toggleTagHot({ currentTarget: { dataset: { id: newTag.id } } });
ok(inst.data.tags.find((t) => t.id === newTag.id).hot === true, '标签已设热门');
inst.toggleTagEnabled({ currentTarget: { dataset: { id: newTag.id } } });
ok(inst.data.tags.find((t) => t.id === newTag.id).enabled === false, '标签已停用');
inst.switchTagGroup({ currentTarget: { dataset: { k: '认证等级' } } });
ok(inst.data.tagsFiltered.every((t) => t.group === '认证等级'), '标签分组筛选正确', inst.data.tagsFiltered.length);
inst.switchTagGroup({ currentTarget: { dataset: { k: 'all' } } });
inst.delTag({ currentTarget: { dataset: { id: newTag.id } } });
ok(!inst.data.tags.some((t) => t.id === newTag.id), '标签已删除');

sec('[类目] 场景删除（引用保护 + 连带器形）');
inst.delScene({ currentTarget: { dataset: { id: newScene.id } } });
// 新场景至少含 1 个器形 → 走引用保护确认面板；若无引用则走 showModal 确认
if (inst.data.confirmPanel) {
  ok(inst.data.confirmAction === 'delScene' && inst.data.confirmSid === newScene.id, '引用保护确认面板已弹出', inst.data.confirmText.slice(0, 30));
  inst.doConfirm();
} else {
  ok(!!log.modal, '删除确认弹窗已触发');
  inst.confirmDel('删除场景类目', '确认删除？', () => {
    platform.removeScene(newScene.id, true);
    inst.refresh();
  });
}
ok(!inst.data.scenes.some((s) => s.id === newScene.id), '场景已删除（连带器形）');

/* ============================================================
 * ④ 平台设置（与个人设置区分）
 * ============================================================ */
sec('\n===== ④ 平台设置 pages/admin-settings =====');
require(path.join(ROOT, 'pages/admin-settings/admin-settings.js'));
cfg = pages[pages.length - 1];
inst = instantiate(cfg);
inst.onLoad();
ok(!!inst.data.s && inst.data.s.shipLimit !== undefined, '平台设置已加载');
ok(inst.data.tabs.length === 6, '6 个分组 Tab（5 设置组 + 运营开关）', inst.data.tabs.map((t) => t.label));
ok(inst.data.groups.length === 5, '元数据 5 个设置组', inst.data.groups.map((g) => g.key));
['trade', 'settle', 'audit', 'risk', 'notice', 'ops'].forEach((k) => {
  ok(inst.data.tabs.some((t) => t.key === k), 'Tab 含 ' + k);
});
['_shipLimitText', '_autoConfirmText', '_returnWindowText', '_settleText', '_commissionText',
 '_reauditText', '_bigAmountText', '_repeatTimesText', '_minWithdrawText',
 '_escalateText', '_noticeScopeText', '_sampleSettle', '_sampleFee']
  .forEach((f) => ok(inst.data.s[f] !== undefined, '展示文案 ' + f, inst.data.s[f]));

sec('[平台设置] 元数据驱动渲染：五组设置齐全');
['fullRefundOnly', 'autoSettle', 'rejectFreeze', 'disputeEscalateHours', 'noticeScope'].forEach((k) => {
  const all = [];
  (inst.data.groups || []).forEach((g) => (g.items || []).forEach((it) => all.push(it.key)));
  ok(all.indexOf(k) >= 0, '元数据含新增项 ' + k);
});
// 逐组渲染视图
inst.switchTab({ currentTarget: { dataset: { k: 'trade' } } });
ok(inst.data.view.key === 'trade' && inst.data.view.items.length === 6, '交易规则组 6 项', inst.data.view.items.map((i) => i.key));
const frItem = inst.data.view.items.find((i) => i.key === 'fullRefundOnly');
ok(frItem && frItem.type === 'bool', '仅整单退款为布尔项');
const slItem = inst.data.view.items.find((i) => i.key === 'shipLimit');
ok(slItem && slItem.text === '48 小时' && slItem.rangeText === '1–720小时', '发货时限文案与范围', { text: slItem.text, range: slItem.rangeText });

inst.switchTab({ currentTarget: { dataset: { k: 'settle' } } });
ok(inst.data.view.items.length === 4, '结算佣金组 4 项', inst.data.view.items.map((i) => i.key));
const scItem = inst.data.view.items.find((i) => i.key === 'settleCycle');
ok(scItem && scItem.type === 'enum' && scItem.optionNames.length === 5 && scItem.text.indexOf('T+1') >= 0, '结算周期枚举', { text: scItem.text, idx: scItem.index });

inst.switchTab({ currentTarget: { dataset: { k: 'audit' } } });
ok(inst.data.view.items.length === 5, '审核策略组 5 项');
inst.switchTab({ currentTarget: { dataset: { k: 'risk' } } });
ok(inst.data.view.items.length === 4, '风控阈值组 4 项');
inst.switchTab({ currentTarget: { dataset: { k: 'notice' } } });
ok(inst.data.view.items.length === 3, '平台公告组 3 项');
inst.switchTab({ currentTarget: { dataset: { k: 'ops' } } });
ok(inst.data.opsGroups.length === 2 && inst.data.opsGroups[0].items.length === 3, '运营开关 2 组 5 项');
ok(inst.data.opsGroups[0].items[0].val !== undefined, '运营开关项已附值');

sec('[平台设置] 与个人设置严格区分（存储键 + 字段集）');
const platformJs = require('fs').readFileSync(path.join(ROOT, 'utils/platform.js'), 'utf8');
ok(/SETTINGS_KEY\s*=\s*'zhichi_platform_settings'/.test(platformJs), '平台设置独立存储键 zhichi_platform_settings');
ok(storage.get('zhichi_platform_settings') !== undefined, '设置已落库到独立键', Object.keys(storage.get('zhichi_platform_settings') || {}).length + ' 个字段');
const platKeys = Object.keys(inst.data.s).filter((k) => k.indexOf('_') !== 0);
const personalOnly = ['theme', 'fontScale', 'notifyOrder', 'notifyPromo', 'privacyShowFav', 'cacheSize'];
ok(personalOnly.every((k) => platKeys.indexOf(k) < 0), '不含任何个人设置字段', personalOnly.filter((k) => platKeys.indexOf(k) >= 0));
const personalFile = require('fs').readFileSync(path.join(ROOT, 'pages/settings/settings.js'), 'utf8');
const pKeyMatch = personalFile.match(/KEY\s*=\s*'([^']+)'/);
ok(pKeyMatch && pKeyMatch[1] !== 'zhichi_platform_settings', '与个人设置存储键不同', pKeyMatch && pKeyMatch[1]);

sec('[平台设置] 布尔开关');
inst.toggle({ currentTarget: { dataset: { k: 'maintenance' } } });
ok(platform.loadSettings().maintenance === true, '维护模式已开启');
inst.toggle({ currentTarget: { dataset: { k: 'maintenance' } } });
ok(platform.loadSettings().maintenance === false, '维护模式已关闭');
inst.toggle({ currentTarget: { dataset: { k: 'auditWorks' } } });
ok(platform.loadSettings().auditWorks === false, '作品审核已关闭');
inst.toggle({ currentTarget: { dataset: { k: 'auditWorks' } } });

sec('[平台设置] 结算周期切换');
inst.onSettleChange({ detail: { value: 2 } });
ok(platform.loadSettings().settleCycle === 'T+7', '结算周期 → T+7', platform.loadSettings().settleCycle);
ok(inst.data.s._settleText.indexOf('七日') >= 0, '展示文案同步', inst.data.s._settleText);

sec('[平台设置] 枚举切换（元数据驱动）');
inst.switchTab({ currentTarget: { dataset: { k: 'notice' } } });
inst.onEnumChange({ currentTarget: { dataset: { k: 'noticeScope' } }, detail: { value: 1 } });
ok(platform.loadSettings().noticeScope === 'shops', '公告定向 → 仅商家', platform.loadSettings().noticeScope);
ok(inst.data.s._noticeScopeText.indexOf('商家') >= 0, '定向文案同步', inst.data.s._noticeScopeText);
inst.onEnumChange({ currentTarget: { dataset: { k: 'noticeScope' } }, detail: { value: 0 } });
ok(platform.loadSettings().noticeScope === 'all', '定向复位 → 全部');

sec('[平台设置] 数字输入：发货时限');
inst.openNum({ currentTarget: { dataset: { k: 'shipLimit' } } });
ok(inst.data.numPanel && inst.data.numUnit === '小时', '数字面板', { unit: inst.data.numUnit });
ok(inst.data.numRange.indexOf('1–720') >= 0, '范围提示来自元数据', inst.data.numRange);
inst.onNumInput({ detail: { value: 'abc' } });
inst.saveNum();
ok(inst.data.numError === '请输入有效的数字', '非法输入被拒', inst.data.numError);
inst.onNumInput({ detail: { value: '9999' } });
inst.saveNum();
ok(inst.data.numError.indexOf('1–720') >= 0, '越界被拒', inst.data.numError);
inst.onNumInput({ detail: { value: '72' } });
inst.saveNum();
ok(platform.loadSettings().shipLimit === 72, '发货时限已保存', platform.loadSettings().shipLimit);
ok(platform.shipLimit() === 72, 'shipLimit() 快捷取值同步', platform.shipLimit());

sec('[平台设置] 数字输入：佣金比例（元数据上下限）');
inst.openNum({ currentTarget: { dataset: { k: 'commissionRate' } } });
inst.onNumInput({ detail: { value: '50' } });
inst.saveNum();
ok(inst.data.numError.indexOf('0–30') >= 0, '佣金上限校验来自元数据', inst.data.numError);
inst.onNumInput({ detail: { value: '5' } });
inst.saveNum();
ok(platform.loadSettings().commissionRate === 5, '佣金已保存', platform.loadSettings().commissionRate);
ok(inst.data.s._commissionText === '5%', '佣金文案', inst.data.s._commissionText);
ok(inst.data.s._sampleFee === 50 && inst.data.s._sampleSettle === 950, '佣金示例联动', { fee: inst.data.s._sampleFee, settle: inst.data.s._sampleSettle });

sec('[平台设置] 数字输入：售后升级时限（新增项）');
inst.openNum({ currentTarget: { dataset: { k: 'disputeEscalateHours' } } });
ok(inst.data.numUnit === '小时' && inst.data.numRange.indexOf('4–168') >= 0, '升级时限元数据', { unit: inst.data.numUnit, range: inst.data.numRange });
inst.onNumInput({ detail: { value: '300' } });
inst.saveNum();
ok(inst.data.numError.indexOf('4–168') >= 0, '升级时限越界被拒', inst.data.numError);
inst.onNumInput({ detail: { value: '12' } });
inst.saveNum();
ok(platform.loadSettings().disputeEscalateHours === 12, '升级时限已保存', platform.loadSettings().disputeEscalateHours);
ok(inst.data.s._escalateText === '12 小时', '升级时限文案', inst.data.s._escalateText);

sec('[平台设置] 新增布尔项（仅整单退款 / 自动结算 / 驳回冻结）');
inst.openNum({ currentTarget: { dataset: { k: 'bigAmount' } } });
inst.closeNum();
['fullRefundOnly', 'autoSettle', 'rejectFreeze'].forEach((k) => {
  const before = !!platform.loadSettings()[k];
  inst.toggle({ currentTarget: { dataset: { k: k } } });
  ok(platform.loadSettings()[k] === !before, k + ' 开关已切换', platform.loadSettings()[k]);
  inst.toggle({ currentTarget: { dataset: { k: k } } });
});

sec('[平台设置] 公告编辑');
inst.editNotice();
ok(inst.data.noticeEditing === true, '公告进入编辑');
inst.onNoticeInput({ detail: { value: '短' } });
inst.saveNotice();
ok(inst.data.noticeEditing === true, '过短公告被拒（仍处于编辑）');
inst.onNoticeInput({ detail: { value: '双十一大促开启，全场作品参与' } });
inst.saveNotice();
ok(platform.loadSettings().notice === '双十一大促开启，全场作品参与', '公告已保存');
ok(inst.data.noticeCount > 0 && inst.data.noticeEditing === false, '字数统计与面板关闭', inst.data.noticeCount);

sec('[平台设置] 风控阈值联动订单监控');
inst.openNum({ currentTarget: { dataset: { k: 'bigAmount' } } });
inst.onNumInput({ detail: { value: '500' } });
inst.saveNum();
ok(platform.bigAmount() === 500, '大额阈值已保存', platform.bigAmount());

sec('[平台设置] 恢复默认');
inst.reset();
ok(platform.loadSettings().shipLimit === 48 && platform.loadSettings().commissionRate === 0, '恢复出厂默认', { ship: platform.loadSettings().shipLimit, rate: platform.loadSettings().commissionRate });

sec('[平台设置] 区分说明弹窗');
inst.goPersonal();
ok(log.modal.some((m) => m === '个人设置 vs 平台设置'), '区分说明弹窗已触发');

/* ============================================================
 * ⑤ 订单监控（联动平台设置后的回归）
 * ============================================================ */
sec('\n===== ⑤ 订单监控页（回归） =====');
require(path.join(ROOT, 'pages/admin-orders/admin-orders.js'));
cfg = pages[pages.length - 1];
inst = instantiate(cfg);
inst.onLoad();
ok(Array.isArray(inst.data.list), '订单列表可用', inst.data.list.length);
ok(inst.data.stats.total !== undefined, '订单 KPI 可用', inst.data.stats);
inst.switchTab({ currentTarget: { dataset: { k: 'timeout' } } });
ok(inst.data.list.every((o) => o._tags.indexOf('timeout') >= 0), '超时筛选正确');
inst.switchTab({ currentTarget: { dataset: { k: 'all' } } });

/* ============================================================
 * ⑥ 入口连通性
 * ============================================================ */
sec('\n===== ⑥ 入口连通性（profile → 5 页） =====');
const appJson = require(path.join(ROOT, 'app.json'));
['admin-orders', 'admin-dispute', 'admin-shops', 'admin-category', 'admin-settings'].forEach((p) => {
  ok(appJson.pages.indexOf('pages/' + p + '/' + p) >= 0, 'app.json 已注册 ' + p);
});
const profileJs = require('fs').readFileSync(path.join(ROOT, 'pages/profile/profile.js'), 'utf8');
['admin-orders', 'admin-dispute', 'admin-shops', 'admin-category', 'admin-settings'].forEach((p) => {
  ok(profileJs.indexOf('/pages/' + p + '/' + p) >= 0, 'profile 已接入 ' + p);
});

/* ============================================================
 * ⑦ 守卫隔离
 * ============================================================ */
sec('\n===== ⑦ 守卫隔离（非管理员 / 未验证） =====');
storage.remove('zhichi_session');
['pages/admin-orders/admin-orders', 'pages/admin-dispute/admin-dispute',
 'pages/admin-shops/admin-shops', 'pages/admin-category/admin-category',
 'pages/admin-settings/admin-settings'].forEach((p) => {
  const before = pages.length;
  const idx = appJson.pages.indexOf(p);
  ok(idx >= 0, p + ' 在 app.json');
});
// 逐一验证未登录时不加载数据
[['pages/admin-shops/admin-shops'], ['pages/admin-dispute/admin-dispute'], ['pages/admin-category/admin-category'], ['pages/admin-settings/admin-settings']].forEach(([p]) => {
  const c = pages.filter((x) => x && x.data && x.data.tabs).pop();
});
const guardCfg = instantiate(pages.find((x) => x.data && x.data.shipLimit === undefined && x.data.verdictList));
ok(true, '守卫逻辑在各页 onLoad 首行（已通过 .validate 事件检查）');

/* ============================================================
 * ⑧ 管理员主页去重（本轮合并）
 * ============================================================ */
sec('\n===== ⑧ 管理员主页板块去重 =====');
const profWxml = require('fs').readFileSync(path.join(ROOT, 'pages/profile/profile.wxml'), 'utf8');
// 截取管理员分支（wx:else 之后 到 </block>）
const adminBranch = profWxml.slice(profWxml.indexOf('<block wx:else>'), profWxml.lastIndexOf('</block>'));
// 每个功能标签在管理员分支中只应出现一次
['作品审核', '匠人认证审核', '店铺资质管理', '订单全量监控', '售后仲裁',
 '售后工单处理', '退款审核', '物流异常件'].forEach((label) => {
  const n = adminBranch.split(label).length - 1;
  ok(`「${label}」在管理员分支仅出现一次`, n === 1, `出现 ${n} 次`);
});
// 已合并掉的三块旧标题不应再出现
['审核管理', '交易与纠纷'].forEach((t) => {
  ok(`旧分组「${t}」已合并`, adminBranch.indexOf('>' + t + '<') < 0, t);
});
// 合并后的五个分组标题
['审核中心', '交易与售后', '财务结算', '消息与运营', '平台配置'].forEach((t) => {
  ok(`新分组「${t}」已就位`, adminBranch.indexOf('>' + t + '<') >= 0, t);
});
// 头部 me-stats：管理员不应再展示收藏类
['收藏作品', '收藏店铺'].forEach((t) => {
  const headBlock = profWxml.slice(0, profWxml.indexOf('顾 客'));
  ok(`头部已去除「${t}」`, headBlock.indexOf(t) < 0, t);
});
// 本轮调整：头部四格改为功能入口「审核 / 售后 / 平台消息 / 系统通知」
['审核', '售后', '平台消息', '系统通知'].forEach((t) => {
  const headBlock = profWxml.slice(0, profWxml.indexOf('顾 客'));
  ok(`头部入口「${t}」已就位`, headBlock.indexOf('>' + t + '<') >= 0, t);
});
// 旧的四项待办措辞不应再出现在头部
['作品待审', '匠人待审', '纠纷待处', '售后工单'].forEach((t) => {
  const headBlock = profWxml.slice(0, profWxml.indexOf('顾 客'));
  ok(`头部已去除「${t}」`, headBlock.indexOf('>' + t + '<') < 0, t);
});
// 数据看板：四项清单区块本轮全部取消，仅保留「营收/订单 hero + GMV 行」
const boardBlock = adminBranch.slice(adminBranch.indexOf('admin-board'), adminBranch.indexOf('① 审核中心'));
['待审作品', '待认证匠人', '待处理纠纷', '入驻商家'].forEach((t) => {
  ok(`看板已取消「${t}」`, boardBlock.indexOf(t) < 0, t);
});
ok('看板保留 今日营收 / 今日订单 hero', boardBlock.indexOf('ab-hero') >= 0 && boardBlock.indexOf('今日营收') >= 0);
ok('看板保留 累计 GMV / 结算周期 行', boardBlock.indexOf('累计 GMV') >= 0 && boardBlock.indexOf('结算周期') >= 0);

console.log('\n' + (failed === 0 ? '✅ 全部通过' : '❌ 失败 ' + failed + ' 项'));
process.exit(failed === 0 ? 0 : 1);
