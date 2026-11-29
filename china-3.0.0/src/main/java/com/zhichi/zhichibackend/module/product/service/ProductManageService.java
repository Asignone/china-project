package com.zhichi.zhichibackend.module.product.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.module.media.service.MediaKeyRules;
import com.zhichi.zhichibackend.module.media.service.MediaService;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.product.dto.ProductManageQuery;
import com.zhichi.zhichibackend.module.product.mapper.ProductWriteMapper;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 作品（商品）管理服务（P2）。
 *
 * <p><b>职责边界</b>：只管"商家侧"的写与状态流转。C 端读仍走 {@code ProductQueryService}
 * （只认 {@code on_sale}）；审核通过（{@code pending → on_sale}）属于 P3 平台审核，本类不实现。
 *
 * <p><b>状态机（与前端 {@code productAdmin.service.js} 的 ACTIONS 唯一事实来源一致）</b>
 * <pre>
 *   draft ──submit──▶ pending ──P3 通过──▶ on_sale ──off-shelf──▶ off_shelf
 *     ▲                  │                    （P3 驳回）▶ rejected ▲
 *     └────────────────────────────────────────────────────────────┘
 *                                                              （submit 重新提审）
 * </pre>
 *
 * <p>商家侧可触发的状态迁移（{@code POST /products/{id}/status}）：
 * <ul>
 *   <li>{@code draft / rejected → pending}（提交审核）；</li>
 *   <li>{@code on_sale → off_shelf}（下架）；</li>
 *   <li>{@code off_shelf → pending}（重新提审，<b>不</b>直接回 on_sale）。</li>
 * </ul>
 * {@code on_sale} 只能由 P3 审核置位：商家侧自设 {@code to=on_sale} 一律 409（不能绕过审核）。
 * 编辑：{@code draft / rejected / off_shelf} 可直接改；{@code on_sale} 必须先下架再改
 * （前端 ACTIONS 同样禁止 on_sale 直接编辑）；{@code pending} 一律不可改。
 *
 * <p><b>三条安全约束</b>
 * <ol>
 *   <li>店铺归属一律走 {@link ShopGuard}：按「当前登录态 + 作品所属店铺」判定，
 *       <b>不接受</b>请求体里的 {@code userId} 作为身份依据；{@code shopId} 只用于定位目标店，
 *       仍要过成员校验；</li>
 *   <li>状态只由本类按当前库值 + 行锁推导，请求体里的 {@code status} 属白名单外字段，直接 400；</li>
 *   <li>媒体只接受已登记、未删除、属于本店的 objectKey；历史外链仅在"与该槽位当前值相同"时放行。</li>
 * </ol>
 */
@Service
public class ProductManageService {

    private static final Logger log = LoggerFactory.getLogger(ProductManageService.class);

    public static final String STATUS_DRAFT = "draft";
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_ON_SALE = "on_sale";
    public static final String STATUS_OFF_SHELF = "off_shelf";
    public static final String STATUS_REJECTED = "rejected";

    private static final Map<String, String> STATUS_TEXT = new LinkedHashMap<>();

    static {
        STATUS_TEXT.put(STATUS_DRAFT, "草稿");
        STATUS_TEXT.put(STATUS_PENDING, "待审核");
        STATUS_TEXT.put(STATUS_ON_SALE, "在售");
        STATUS_TEXT.put(STATUS_OFF_SHELF, "已下架");
        STATUS_TEXT.put(STATUS_REJECTED, "已驳回");
    }

    private static final String ROLE_COVER = "cover";
    private static final String ROLE_GALLERY = "gallery";
    private static final String ROLE_INTRO = "intro";
    private static final String ROLE_VIDEO = "video";

    private static final int MAX_GALLERY = 6;
    private static final int MAX_INTRO = 9;
    /** 作品短视频上限：库注释与发布页均为 10 秒 */
    private static final int MAX_VIDEO_SECONDS = 10;
    private static final int MAX_TITLE = 128;
    private static final int MAX_DESC = 5000;
    private static final int MAX_SIZE_NOTE = 255;
    private static final int MAX_INVENTORY = 999999;
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    /** 创建/编辑基础资料的字段白名单；不在其中的键一律 400（含 status / userId / salesCount）。 */
    private static final Set<String> BASIC_FIELDS = Set.of(
            "shopId", "title", "desc", "description", "price", "original", "originalPrice",
            "scene", "craft", "craftSub", "region",
            "stockMode", "stock", "inventory", "sizeNote",
            "themeColorFrom", "themeColorTo",
            "vessels", "sub", "tags", "spec", "material");

    /** 作品装修（素材）：只碰运营素材，不回退审核状态。 */
    private static final Set<String> PROFILE_FIELDS = Set.of(
            "cover", "gallery", "imgs", "video", "introImgs");

    private static final Map<String, String> MATERIAL_NAMES = new LinkedHashMap<>();

    static {
        MATERIAL_NAMES.put("body", "胎质");
        MATERIAL_NAMES.put("firing", "烧成方式");
        MATERIAL_NAMES.put("surface", "釉面质感");
        MATERIAL_NAMES.put("pigment", "色釉成分");
    }

    private final ProductWriteMapper mapper;
    private final ShopGuard shopGuard;
    private final MediaService mediaService;
    private final MediaUrlResolver urlResolver;
    private final Identity identity;

    public ProductManageService(ProductWriteMapper mapper,
                                ShopGuard shopGuard,
                                MediaService mediaService,
                                MediaUrlResolver urlResolver,
                                Identity identity) {
        this.mapper = mapper;
        this.shopGuard = shopGuard;
        this.mediaService = mediaService;
        this.urlResolver = urlResolver;
        this.identity = identity;
    }

    /* ============================================================
     * 1. 管理端读
     * ============================================================ */

    /**
     * 店铺作品列表（全状态）。
     *
     * @param query sid 必填（多店显式选择，U-10）；服务层解析为 shopId 后做成员校验
     */
    public PageResult<ProductManageVO> list(ProductManageQuery query) {
        Long shopId = resolveShopId(query.getSid());
        if (shopId == null) {
            throw BizException.invalidParam("请指定店铺（sid）");
        }
        shopGuard.requireMember(shopId);
        if (query.getStatus() != null && !STATUS_TEXT.containsKey(query.getStatus())) {
            throw BizException.invalidParam("不支持的状态筛选：" + query.getStatus());
        }
        long total = mapper.countManage(shopId, query.getStatus(), query.getKeyword());
        if (total == 0) {
            return PageResult.of(List.of(), 0, query.getPage(), query.getPageSize());
        }
        List<ProductWriteMapper.ManageRow> rows =
                mapper.selectManagePage(shopId, query.getStatus(), query.getKeyword(),
                        query.offset(), query.getPageSize());
        List<ProductManageVO> list = new ArrayList<>(rows.size());
        for (ProductWriteMapper.ManageRow row : rows) {
            list.add(toVO(row, false));
        }
        return PageResult.of(list, total, query.getPage(), query.getPageSize());
    }

    /** 管理端详情：含全部媒体 / 属性 / 器形 / 标签，不看 status。 */
    public ProductManageVO detail(long id) {
        shopGuard.requireProductOwner(id);
        ProductWriteMapper.ManageRow row = mapper.selectManageDetail(id);
        if (row == null) {
            throw BizException.notFound("作品");
        }
        return toVO(row, true);
    }

    /**
     * 平台审核详情（P3）：<b>不做店铺归属校验</b>。
     *
     * <p>管理员不属于任何店铺，{@code requireProductOwner} 必然 404；审核权限已由
     * {@code /admin/**} 的角色门 + {@code AdminStepUpInterceptor} 双重保证，
     * 这里不再叠加归属判定。除归属外，字段组装与商家端详情完全一致（复用 {@link #toVO}），
     * 保证"审核员看到的"就是"商家提交的"。
     *
     * <p>额外填充 {@code auditLogs}：管理员需要知道这件作品被驳回几次、上次原因是什么。
     */
    public ProductManageVO detailForAdmin(long id) {
        ProductWriteMapper.ManageRow row = mapper.selectManageDetail(id);
        if (row == null) {
            throw BizException.notFound("作品");
        }
        ProductManageVO vo = toVO(row, true);
        List<ProductManageVO.AuditLog> logs = new ArrayList<>();
        for (ProductWriteMapper.StatusLogRow logRow : mapper.selectStatusLogs(id)) {
            ProductManageVO.AuditLog item = new ProductManageVO.AuditLog();
            item.setActorUserId(logRow.getActorUserId() == null ? "" : String.valueOf(logRow.getActorUserId()));
            item.setFromStatus(nullToEmpty(logRow.getFromStatus()));
            item.setToStatus(nullToEmpty(logRow.getToStatus()));
            item.setNote(nullToEmpty(logRow.getNote()));
            item.setCreatedAt(Dates.minute(logRow.getCreatedAt()));
            logs.add(item);
        }
        vo.setAuditLogs(logs);
        return vo;
    }

    /* ============================================================
     * 2. 创建 / 编辑
     * ============================================================ */

    /**
     * 新建作品（草稿）。
     *
     * <p>数据库 NOT NULL 约束：{@code scene_id / craft_id / price} 三列不允许为空，
     * 故首存时这三项必填（草稿可缺图、缺产区、缺划线价）。缺项返回 400 明确提示。
     */
    @Transactional
    public ProductManageVO create(Map<String, Object> body) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, BASIC_FIELDS, "作品");
        if (payload.isEmpty()) {
            throw BizException.invalidParam("没有需要保存的字段");
        }
        Long shopId = requireShopId(payload.get("shopId"));
        shopGuard.requireMember(shopId);

        String title = requireTitle(payload);
        Long sceneId = requireCategory("scene", payload.get("scene"), "使用场景");
        Long craftId = requireCategory("craft", payload.get("craft"), "装饰工艺");
        BigDecimal price = requirePrice(payload.get("price"));

        ProductWriteMapper.ProductInsert insert = new ProductWriteMapper.ProductInsert();
        insert.setShopId(shopId);
        insert.setTitle(title);
        insert.setDescription(optionalText(payload, "desc", "description", MAX_DESC, "作品描述"));
        insert.setPrice(price);
        insert.setOriginalPrice(optionalMoney(payload, "original", "originalPrice", "划线价"));
        insert.setSceneId(sceneId);
        insert.setCraftId(craftId);
        insert.setCraftSubId(resolveCraftSub(payload.get("craftSub"), payload.get("craft")));
        insert.setRegionId(resolveRegion(payload.get("region")));
        insert.setStockMode(resolveStockMode(payload));
        Integer inventory = optionalInventory(payload);
        insert.setInventory(inventory == null ? 0 : inventory);
        insert.setSizeNote(optionalText(payload, "sizeNote", null, MAX_SIZE_NOTE, "规格备注"));
        String themeFrom = optionalColor(payload.get("themeColorFrom"), "渐变色起始");
        String themeTo = optionalColor(payload.get("themeColorTo"), "渐变色结束");
        insert.setThemeColorFrom(themeFrom == null ? "" : themeFrom);
        insert.setThemeColorTo(themeTo == null ? "" : themeTo);
        insert.setStatus(STATUS_DRAFT);

        insert.setProductNo("T" + Long.toHexString(System.currentTimeMillis()));
        mapper.insertProduct(insert);
        long id = insert.getId();
        if (id <= 0) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "作品创建失败");
        }
        mapper.updateProductNo(id, "P" + id);

        applyAttributes(id, payload);
        applyVessels(id, payload);
        applyTags(id, payload);
        logStatus(id, null, STATUS_DRAFT, "创建草稿");

        log.info("作品创建 已认证 shopId={} productId={}", shopId, id);
        return detail(id);
    }

    /**
     * 编辑基础资料。
     *
     * <p>{@code on_sale} 不可直接编辑（前端 ACTIONS 亦禁止）：必须先下架再改，
     * 改完重新提审（off_shelf → pending）。{@code pending} 不可改。
     */
    @Transactional
    public ProductManageVO update(long id, Map<String, Object> body) {
        ProductWriteMapper.StatusRow locked = lockOwned(id);
        if (STATUS_PENDING.equals(locked.getStatus())) {
            throw conflict("作品正在审核中，暂不可编辑");
        }
        if (STATUS_ON_SALE.equals(locked.getStatus())) {
            throw conflict("在售作品请先下架再修改");
        }
        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, BASIC_FIELDS, "作品");
        if (payload.isEmpty()) {
            throw BizException.invalidParam("没有需要更新的字段");
        }
        if (payload.containsKey("shopId")) {
            Long declared = requireShopId(payload.get("shopId"));
            if (!declared.equals(locked.getShopId())) {
                throw BizException.invalidParam("作品不属于该店铺");
            }
        }
        long shopId = locked.getShopId();

        ProductWriteMapper.ProductUpdate update = new ProductWriteMapper.ProductUpdate();
        update.setId(id);
        if (payload.containsKey("title")) {
            update.setTitle(requireTitle(payload));
        }
        if (payload.containsKey("desc") || payload.containsKey("description")) {
            update.setDescription(optionalText(payload, "desc", "description", MAX_DESC, "作品描述"));
        }
        if (payload.containsKey("price")) {
            update.setPrice(requirePrice(payload.get("price")));
        }
        if (payload.containsKey("original") || payload.containsKey("originalPrice")) {
            update.setOriginalPriceProvided(true);
            update.setOriginalPrice(optionalMoney(payload, "original", "originalPrice", "划线价"));
        }
        if (payload.containsKey("scene")) {
            update.setSceneId(requireCategory("scene", payload.get("scene"), "使用场景"));
        }
        if (payload.containsKey("craft")) {
            update.setCraftId(requireCategory("craft", payload.get("craft"), "装饰工艺"));
        }
        if (payload.containsKey("craftSub")) {
            update.setCraftSubProvided(true);
            ProductWriteMapper.ManageRow current = mapper.selectManageDetail(id);
            Object craftRaw = payload.containsKey("craft") ? payload.get("craft")
                    : (current == null ? null : current.getCraftCode());
            update.setCraftSubId(resolveCraftSub(payload.get("craftSub"), craftRaw));
        }
        if (payload.containsKey("region")) {
            update.setRegionProvided(true);
            update.setRegionId(resolveRegion(payload.get("region")));
        }
        if (payload.containsKey("stockMode") || payload.containsKey("stock")) {
            update.setStockMode(resolveStockMode(payload));
        }
        if (payload.containsKey("inventory")) {
            update.setInventory(optionalInventory(payload));
        }
        if (payload.containsKey("sizeNote")) {
            update.setSizeNote(optionalText(payload, "sizeNote", null, MAX_SIZE_NOTE, "规格备注"));
        }
        if (payload.containsKey("themeColorFrom")) {
            update.setThemeColorFrom(optionalColor(payload.get("themeColorFrom"), "渐变色起始"));
        }
        if (payload.containsKey("themeColorTo")) {
            update.setThemeColorTo(optionalColor(payload.get("themeColorTo"), "渐变色结束"));
        }

        if (hasBasicChange(update)) {
            mapper.updateBasic(update);
        }
        applyAttributes(id, payload);
        applyVessels(id, payload);
        applyTags(id, payload);

        log.info("作品更新 已认证 shopId={} productId={} fields={}", shopId, id, payload.keySet());
        return detail(id);
    }

    /**
     * 编辑作品装修（素材：封面/画廊/介绍图/短视频）。
     *
     * <p>素材不回退审核状态（不改价格/分类）。{@code pending} 亦不可改素材
     * （审核中锁定，避免审核员看到的内容与商家正在改的内容不一致）。
     */
    @Transactional
    public ProductManageVO updateProfile(long id, Map<String, Object> body) {
        ProductWriteMapper.StatusRow locked = lockOwned(id);
        if (STATUS_PENDING.equals(locked.getStatus())) {
            throw conflict("作品正在审核中，暂不可编辑");
        }
        if (STATUS_ON_SALE.equals(locked.getStatus())) {
            throw conflict("在售作品请先下架再修改");
        }
        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, PROFILE_FIELDS, "作品装修");
        if (payload.isEmpty()) {
            throw BizException.invalidParam("没有需要更新的素材");
        }
        long shopId = locked.getShopId();
        validateMediaBindable(shopId, payload, mapper.selectMedia(id));
        applyMedia(id, shopId, payload);
        log.info("作品装修更新 已认证 shopId={} productId={}", shopId, id);
        return detail(id);
    }

    /* ============================================================
     * 3. 状态迁移（商家侧统一入口）
     * ============================================================ */

    /**
     * 状态迁移：{@code {shopId, to}}，{@code to ∈ {pending, off_shelf}}。
     *
     * <p>允许集（与前端 ACTIONS 一致）：
     * <ul>
     *   <li>{@code draft / rejected → pending}（提交审核；提交前做完整校验）；</li>
     *   <li>{@code off_shelf → pending}（重新提审，不直接回 on_sale）；</li>
     *   <li>{@code on_sale → off_shelf}（下架）。</li>
     * </ul>
     * {@code to=on_sale} 一律 409：{@code on_sale} 只能由 P3 审核置位。
     */
    @Transactional
    public ProductManageVO changeStatus(long id, Map<String, Object> body) {
        ProductWriteMapper.StatusRow locked = lockOwned(id);
        Map<String, Object> payload = body == null ? Map.of() : body;
        rejectUnknown(payload, Set.of("shopId", "to"), "状态迁移");
        Object rawTo = payload.get("to");
        if (rawTo == null) {
            throw BizException.invalidParam("缺少目标状态（to）");
        }
        String to = text(rawTo).trim();
        if (!STATUS_PENDING.equals(to) && !STATUS_OFF_SHELF.equals(to)) {
            if (STATUS_ON_SALE.equals(to)) {
                throw conflict("上架需通过平台审核，商家不能自行上架");
            }
            throw BizException.invalidParam("不支持的状态：" + to);
        }
        if (payload.containsKey("shopId")) {
            Long declared = requireShopId(payload.get("shopId"));
            if (!declared.equals(locked.getShopId())) {
                throw BizException.invalidParam("作品不属于该店铺");
            }
        }
        String from = locked.getStatus();

        if (STATUS_PENDING.equals(to)) {
            return submitLocked(locked);
        }
        // to == off_shelf
        if (!STATUS_ON_SALE.equals(from)) {
            throw conflict(from == null ? "当前状态不允许下架" : "当前状态（" + from + "）不允许下架");
        }
        mapper.updateStatus(id, STATUS_OFF_SHELF, null, false);
        logStatus(id, from, STATUS_OFF_SHELF, "商家下架");
        log.info("作品下架 已认证 productId={}", id);
        return detail(id);
    }

    /** 提交审核：draft / rejected / off_shelf → pending（已加行锁）。 */
    private ProductManageVO submitLocked(ProductWriteMapper.StatusRow locked) {
        long id = locked.getId();
        String from = locked.getStatus();
        if (STATUS_PENDING.equals(from)) {
            throw conflict("作品已提交审核，请等待平台处理");
        }
        if (STATUS_ON_SALE.equals(from)) {
            throw conflict("作品已在售，无需再次提交审核");
        }
        if (!(STATUS_DRAFT.equals(from) || STATUS_REJECTED.equals(from) || STATUS_OFF_SHELF.equals(from))) {
            throw conflict("当前状态不允许提交审核");
        }
        requireComplete(id);
        mapper.updateStatus(id, STATUS_PENDING, null, false);
        logStatus(id, from, STATUS_PENDING, "提交平台审核");
        log.info("作品提交审核 已认证 productId={} from={}", id, from);
        return detail(id);
    }

    /**
     * 软删：只允许 draft / rejected / off_shelf。
     *
     * <p>在售作品必须先下架；待审作品不能删（审核队列会指向空记录）。
     */
    @Transactional
    public void delete(long id) {
        ProductWriteMapper.StatusRow locked = lockOwned(id);
        String from = locked.getStatus();
        if (!(STATUS_DRAFT.equals(from) || STATUS_REJECTED.equals(from) || STATUS_OFF_SHELF.equals(from))) {
            throw conflict(STATUS_ON_SALE.equals(from)
                    ? "在售作品请先下架再删除"
                    : "作品正在审核中，暂不能删除");
        }
        if (mapper.softDelete(id) == 0) {
            throw BizException.notFound("作品");
        }
        logStatus(id, from, "deleted", "商家删除作品");
        log.info("作品软删 已认证 productId={} from={}", id, from);
    }

    /** 提交审核前的完整校验：缺图、缺分类、价格非正一律拦住。 */
    private void requireComplete(long id) {
        ProductWriteMapper.ManageRow row = mapper.selectManageDetail(id);
        if (row == null) {
            throw BizException.notFound("作品");
        }
        if (isBlank(row.getTitle())) {
            throw BizException.invalidParam("请填写作品标题");
        }
        if (row.getPrice() == null || row.getPrice().signum() <= 0) {
            throw BizException.invalidParam("请填写有效的作品价格");
        }
        if (row.getSceneCode() == null) {
            throw BizException.invalidParam("请选择使用场景");
        }
        if (row.getCraftCode() == null) {
            throw BizException.invalidParam("请选择装饰工艺");
        }
        if (row.getRegionCode() == null) {
            throw BizException.invalidParam("请选择产区窑口");
        }
        boolean hasImage = mapper.selectMedia(id).stream()
                .anyMatch(m -> ROLE_COVER.equals(m.getMediaRole()) || ROLE_GALLERY.equals(m.getMediaRole()));
        if (!hasImage) {
            throw BizException.invalidParam("请至少上传一张作品图");
        }
    }

    /* ============================================================
     * 4. 媒体 / 属性 / 器形 / 标签
     * ============================================================ */

    private void validateMediaBindable(long shopId, Map<String, Object> payload,
                                       List<ProductWriteMapper.MediaRow> current) {
        Set<String> currentKeys = new LinkedHashSet<>();
        for (ProductWriteMapper.MediaRow m : current) {
            if (m.getObjectKey() != null) {
                currentKeys.add(m.getObjectKey());
            }
            if (m.getPosterKey() != null && !m.getPosterKey().isBlank()) {
                currentKeys.add(m.getPosterKey());
            }
        }
        List<String> relative = new ArrayList<>();
        collectKey(payload.get("cover"), currentKeys, relative, "封面图");
        collectListKeys(payload.containsKey("gallery") ? payload.get("gallery") : payload.get("imgs"),
                currentKeys, relative, "作品图");
        collectListKeys(payload.get("introImgs"), currentKeys, relative, "介绍图");
        Object video = payload.get("video");
        if (video instanceof Map<?, ?> v) {
            collectKey(v.get("key") != null ? v.get("key") : v.get("url"), currentKeys, relative, "作品视频");
            collectKey(v.get("posterKey") != null ? v.get("posterKey") : v.get("poster"),
                    currentKeys, relative, "视频封面");
        } else if (video != null) {
            throw BizException.invalidParam("video 必须是对象或 null");
        }
        mediaService.requireBindable(relative, shopId);
    }

    private void applyMedia(long productId, long shopId, Map<String, Object> payload) {
        List<ProductWriteMapper.MediaRow> current = mapper.selectMedia(productId);
        Set<String> currentKeys = new LinkedHashSet<>();
        for (ProductWriteMapper.MediaRow m : current) {
            if (m.getObjectKey() != null) {
                currentKeys.add(m.getObjectKey());
            }
            if (m.getPosterKey() != null && !m.getPosterKey().isBlank()) {
                currentKeys.add(m.getPosterKey());
            }
        }
        List<String> relative = new ArrayList<>();

        String cover = null;
        if (payload.containsKey("cover")) {
            cover = normalizeKey(payload.get("cover"), currentKeys, relative, "封面图");
        }
        List<String> gallery = null;
        if (payload.containsKey("gallery") || payload.containsKey("imgs")) {
            gallery = normalizeKeyList(payload.containsKey("gallery") ? payload.get("gallery") : payload.get("imgs"),
                    currentKeys, relative, "作品图", MAX_GALLERY);
        }
        List<String> intro = null;
        if (payload.containsKey("introImgs")) {
            intro = normalizeKeyList(payload.get("introImgs"), currentKeys, relative, "介绍图", MAX_INTRO);
        }
        boolean videoProvided = payload.containsKey("video");
        VideoInput video = videoProvided ? parseVideo(payload.get("video"), currentKeys, relative) : null;

        mediaService.requireBindable(relative, shopId);

        if (cover != null) {
            deleteRoles(productId, ROLE_COVER);
            if (!cover.isEmpty()) {
                insertMedia(productId, ROLE_COVER, cover, "", 0, 0);
            }
        }
        if (gallery != null) {
            deleteRoles(productId, ROLE_GALLERY);
            int sort = 0;
            for (String key : gallery) {
                insertMedia(productId, ROLE_GALLERY, key, "", 0, sort++);
            }
        }
        if (intro != null) {
            deleteRoles(productId, ROLE_INTRO);
            int sort = 0;
            for (String key : intro) {
                insertMedia(productId, ROLE_INTRO, key, "", 0, sort++);
            }
        }
        if (videoProvided) {
            deleteRoles(productId, ROLE_VIDEO);
            if (video != null && !video.key.isEmpty()) {
                insertMedia(productId, ROLE_VIDEO, video.key, video.posterKey, video.seconds, 0);
            }
        }
    }

    private void deleteRoles(long productId, String role) {
        mapper.deleteMediaByRoles(productId, List.of(role));
    }

    private void insertMedia(long productId, String role, String key, String posterKey, int seconds, int sort) {
        ProductWriteMapper.MediaInsert insert = new ProductWriteMapper.MediaInsert();
        insert.setProductId(productId);
        insert.setMediaRole(role);
        insert.setMediaType(ROLE_VIDEO.equals(role) ? "video" : "image");
        insert.setObjectKey(key);
        insert.setPosterKey(posterKey == null ? "" : posterKey);
        insert.setDurationSeconds(seconds);
        insert.setSortNo(sort);
        mapper.insertMedia(insert);
    }

    private record VideoInput(String key, String posterKey, int seconds) {
    }

    private void applyAttributes(long productId, Map<String, Object> payload) {
        if (!payload.containsKey("spec") && !payload.containsKey("material")) {
            return;
        }
        List<ProductWriteMapper.AttrRow> rows = new ArrayList<>();
        Object spec = payload.get("spec");
        if (spec != null) {
            if (!(spec instanceof Map<?, ?> map)) {
                throw BizException.invalidParam("spec 必须是对象");
            }
            int sort = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String name = requireFieldName(entry.getKey());
                String value = text(entry.getValue()).trim();
                if (value.isEmpty()) {
                    continue;
                }
                rows.add(attr("spec", name, value, sort++));
            }
        }
        Object material = payload.get("material");
        if (material != null) {
            if (!(material instanceof Map<?, ?> map)) {
                throw BizException.invalidParam("material 必须是对象");
            }
            int sort = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String rawKey = requireFieldName(entry.getKey());
                String name = MATERIAL_NAMES.getOrDefault(rawKey, rawKey);
                if (!MATERIAL_NAMES.containsValue(name)) {
                    throw BizException.invalidParam("不支持的材质维度：" + rawKey);
                }
                String value = text(entry.getValue()).trim();
                if (value.isEmpty()) {
                    continue;
                }
                rows.add(attr("material", name, value, sort++));
            }
        }
        mapper.deleteAttributes(productId);
        for (ProductWriteMapper.AttrRow row : rows) {
            ProductWriteMapper.AttrInsert insert = new ProductWriteMapper.AttrInsert();
            insert.setProductId(productId);
            insert.setAttributeGroup(row.getAttributeGroup());
            insert.setAttributeName(row.getAttributeName());
            insert.setAttributeValue(row.getAttributeValue());
            insert.setSortNo(row.getSortNo());
            mapper.insertAttribute(insert);
        }
    }

    private ProductWriteMapper.AttrRow attr(String group, String name, String value, int sort) {
        ProductWriteMapper.AttrRow row = new ProductWriteMapper.AttrRow();
        row.setAttributeGroup(group);
        row.setAttributeName(name);
        row.setAttributeValue(value);
        row.setSortNo(sort);
        return row;
    }

    private void applyVessels(long productId, Map<String, Object> payload) {
        Object raw = payload.containsKey("vessels") ? payload.get("vessels") : payload.get("sub");
        if (!payload.containsKey("vessels") && !payload.containsKey("sub")) {
            return;
        }
        List<String> names = stringList(raw, "器形");
        List<Long> ids = new ArrayList<>();
        for (String name : names) {
            Long id = mapper.selectCategoryIdByName("vessel", name);
            if (id == null) {
                throw BizException.invalidParam("未知器形：" + name);
            }
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        mapper.deleteVessels(productId);
        for (Long id : ids) {
            mapper.insertVessel(productId, id);
        }
    }

    private void applyTags(long productId, Map<String, Object> payload) {
        if (!payload.containsKey("tags")) {
            return;
        }
        List<String> names = stringList(payload.get("tags"), "标签");
        List<Long> ids = new ArrayList<>();
        for (String name : names) {
            Long id = mapper.selectTagIdByName(name);
            if (id == null) {
                throw BizException.invalidParam("未知标签：" + name);
            }
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        mapper.deleteTags(productId);
        for (Long id : ids) {
            mapper.insertTag(productId, id);
        }
    }

    /* ============================================================
     * 5. 组装
     * ============================================================ */

    /**
     * 行 → 视图。{@code withMedia=false} 只回封面（列表），{@code true} 回全部素材（详情）。
     *
     * <p>公开而非 private：平台审核端（{@code ProductAuditService}）要复用同一套组装，
     * 保证"审核员看到的字段"与"商家看到的字段"完全一致，不会出现两边口径漂移。
     */
    public ProductManageVO toVO(ProductWriteMapper.ManageRow row, boolean withMedia) {
        ProductManageVO vo = new ProductManageVO();
        vo.setId(row.getId());
        vo.setProductNo(row.getProductNo());
        vo.setShopId(row.getShopId());
        vo.setSid(nullToEmpty(row.getShopNo()));
        vo.setShopName(nullToEmpty(row.getShopName()));
        vo.setTitle(nullToEmpty(row.getTitle()));
        vo.setDescription(nullToEmpty(row.getDescription()));
        vo.setPrice(row.getPrice());
        vo.setOriginalPrice(row.getOriginalPrice());
        vo.setScene(row.getSceneCode());
        vo.setSceneName(nullToEmpty(row.getSceneName()));
        vo.setCraft(row.getCraftCode());
        vo.setCraftName(nullToEmpty(row.getCraftName()));
        vo.setCraftSub(nullToEmpty(row.getCraftSubName()));
        vo.setRegion(row.getRegionCode());
        vo.setRegionName(nullToEmpty(row.getRegionName()));
        vo.setStockMode(row.getStockMode());
        vo.setInventory(row.getInventory());
        vo.setSalesCount(row.getSalesCount());
        vo.setSizeNote(nullToEmpty(row.getSizeNote()));
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), ""));
        vo.setRejectReason(nullToEmpty(row.getRejectReason()));
        vo.setSubmittedAt(Dates.minute(row.getSubmittedAt()));
        // 库列是 NOT NULL DEFAULT ''，空串也要兜底：否则前端列表的渐变底色会变成透明
        vo.setHue(List.of(
                isBlank(row.getThemeColorFrom()) ? "#B06550" : row.getThemeColorFrom(),
                isBlank(row.getThemeColorTo()) ? "#7A4A3A" : row.getThemeColorTo()));
        vo.setPublishedAt(Dates.minute(row.getPublishedAt()));
        vo.setCreatedAt(Dates.minute(row.getCreatedAt()));
        vo.setUpdatedAt(Dates.minute(row.getUpdatedAt()));

        fillMedia(vo, mapper.selectMedia(row.getId()), withMedia);

        List<String> vessels = new ArrayList<>();
        for (ProductWriteMapper.VesselRow v : mapper.selectVessels(row.getId())) {
            vessels.add(v.getName());
        }
        vo.setVessels(vessels);

        List<String> tags = new ArrayList<>();
        for (ProductWriteMapper.TagRow t : mapper.selectTags(row.getId())) {
            tags.add(t.getName());
        }
        vo.setTags(tags);

        Map<String, String> spec = new LinkedHashMap<>();
        ProductManageVO.Material material = new ProductManageVO.Material();
        for (ProductWriteMapper.AttrRow a : mapper.selectAttributes(row.getId())) {
            if ("spec".equals(a.getAttributeGroup())) {
                spec.put(a.getAttributeName(), a.getAttributeValue());
                continue;
            }
            if (!"material".equals(a.getAttributeGroup())) {
                continue;
            }
            switch (a.getAttributeName()) {
                case "胎质" -> material.setBody(a.getAttributeValue());
                case "烧成方式" -> material.setFiring(a.getAttributeValue());
                case "釉面质感" -> material.setSurface(a.getAttributeValue());
                case "色釉成分" -> material.setPigment(a.getAttributeValue());
                default -> {
                    // 后续新增材质维度不映射，避免静默丢字段
                }
            }
        }
        vo.setSpec(spec);
        vo.setMaterial(material);
        return vo;
    }

    /**
     * 组装媒体：url（渲染）与 key（写回）成对返回。
     * 列表（withMedia=false）只回封面，画廊/视频/介绍图留给详情。
     */
    private void fillMedia(ProductManageVO vo, List<ProductWriteMapper.MediaRow> media, boolean withMedia) {
        List<String> gallery = new ArrayList<>();
        List<String> galleryKeys = new ArrayList<>();
        List<String> intro = new ArrayList<>();
        List<String> introKeys = new ArrayList<>();
        ProductManageVO.Video video = ProductManageVO.Video.empty();
        String coverKey = null;
        String coverUrl = null;

        for (ProductWriteMapper.MediaRow m : media) {
            String role = m.getMediaRole() == null ? "" : m.getMediaRole();
            String key = m.getObjectKey();
            String url = urlResolver.toUrl(key);
            switch (role) {
                case ROLE_COVER -> {
                    if (coverKey == null) {
                        coverKey = key;
                        coverUrl = url;
                    }
                }
                case ROLE_GALLERY -> {
                    gallery.add(url);
                    galleryKeys.add(nullToEmpty(key));
                }
                case ROLE_INTRO -> {
                    intro.add(url);
                    introKeys.add(nullToEmpty(key));
                }
                case ROLE_VIDEO -> {
                    if (video.getKey().isEmpty()) {
                        video.setKey(nullToEmpty(key));
                        video.setUrl(url);
                        video.setPosterKey(nullToEmpty(m.getPosterKey()));
                        video.setPosterUrl(urlResolver.toUrl(m.getPosterKey()));
                        int seconds = m.getDurationSeconds() == null ? 0 : m.getDurationSeconds();
                        video.setDurationSeconds(seconds);
                        video.setDuration(seconds > 0
                                ? String.format("%02d:%02d", seconds / 60, seconds % 60) : "");
                    }
                }
                default -> {
                    // 未知角色忽略
                }
            }
        }

        // 没有独立封面时用画廊第一张兜底，保证列表/详情至少有图可展示
        if (coverKey == null && !galleryKeys.isEmpty()) {
            coverKey = galleryKeys.get(0);
            coverUrl = gallery.get(0);
        }

        vo.setCover(coverUrl == null ? "" : coverUrl);
        vo.setCoverKey(coverKey == null ? "" : coverKey);
        vo.setGallery(gallery);
        vo.setGalleryKeys(galleryKeys);
        if (withMedia) {
            vo.setIntroImgs(intro);
            vo.setIntroKeys(introKeys);
            vo.setVideo(video);
            vo.setVideoKey(video.getKey());
        } else {
            vo.setIntroImgs(List.of());
            vo.setIntroKeys(List.of());
            vo.setVideo(ProductManageVO.Video.empty());
            vo.setVideoKey("");
        }
    }

    /* ============================================================
     * 6. 参数校验 / 字典解析
     * ============================================================ */

    /** 归属校验 + 行锁：非成员 / 不存在一律 404，不确认"这个作品存在"。 */
    private ProductWriteMapper.StatusRow lockOwned(long id) {
        shopGuard.requireProductOwner(id);
        ProductWriteMapper.StatusRow row = mapper.selectForUpdate(id);
        if (row == null) {
            throw BizException.notFound("作品");
        }
        return row;
    }

    /** 店铺对外编号 → 内部主键；不认识/已删一律 null。 */
    private Long resolveShopId(String sid) {
        if (sid == null || sid.isBlank()) {
            return null;
        }
        String v = sid.trim();
        if (v.matches("\\d+")) {
            Long byNo = mapper.selectShopIdByNo(v);
            return byNo;
        }
        return mapper.selectShopIdByNo(v);
    }

    private Long requireShopId(Object raw) {
        if (raw == null) {
            throw BizException.invalidParam("请指定店铺（shopId）");
        }
        if (raw instanceof Number n) {
            return n.longValue();
        }
        String s = text(raw).trim();
        if (!s.matches("\\d+")) {
            throw BizException.invalidParam("shopId 必须是数字");
        }
        return Long.valueOf(s);
    }

    private Long requireCategory(String type, Object raw, String field) {
        if (raw == null) {
            throw BizException.invalidParam("请选择" + field);
        }
        String code = text(raw).trim();
        if (code.isEmpty()) {
            throw BizException.invalidParam("请选择" + field);
        }
        Long id = mapper.selectCategoryIdByCode(type, code);
        if (id == null) {
            throw BizException.invalidParam("未知" + field + "：" + code);
        }
        return id;
    }

    private Long resolveCategoryId(String type, Object raw, String field) {
        if (raw == null) {
            return null;
        }
        String code = text(raw).trim();
        if (code.isEmpty()) {
            return null;
        }
        Long id = mapper.selectCategoryIdByCode(type, code);
        if (id == null) {
            throw BizException.invalidParam("未知" + field + "：" + code);
        }
        return id;
    }

    private Long resolveRegion(Object raw) {
        return resolveCategoryId("region", raw, "产区窑口");
    }

    /** 写审核流水：操作人取自登录态（不读请求体里的 userId），P3 审批复用同一张表。 */
    private void logStatus(long productId, String from, String to, String note) {
        ProductWriteMapper.StatusLog row = new ProductWriteMapper.StatusLog();
        row.setProductId(productId);
        row.setActorUserId(identity.id());
        row.setFromStatus(from == null ? "" : from);
        row.setToStatus(to);
        row.setNote(note == null ? "" : note);
        mapper.insertStatusLog(row);
    }

    private Long resolveCraftSub(Object raw, Object craftRaw) {
        if (raw == null) {
            return null;
        }
        String name = text(raw).trim();
        if (name.isEmpty()) {
            return null;
        }
        if (craftRaw == null) {
            return mapper.selectCategoryIdByName("craft_sub", name);
        }
        String craftCode = text(craftRaw).trim();
        Long id = mapper.selectCraftSubId(craftCode, name);
        if (id == null) {
            id = mapper.selectCategoryIdByName("craft_sub", name);
        }
        if (id == null) {
            throw BizException.invalidParam("未知工艺细分：" + name);
        }
        return id;
    }

    private static BigDecimal requirePrice(Object raw) {
        BigDecimal value = parseMoney(raw, "作品价格", false);
        if (value.signum() <= 0) {
            throw BizException.invalidParam("请填写有效的作品价格");
        }
        return value;
    }

    private static BigDecimal optionalMoney(Map<String, Object> payload, String key, String alias, String field) {
        Object raw = payload.containsKey(key) ? payload.get(key) : payload.get(alias);
        return parseMoney(raw, field, true);
    }

    private static BigDecimal parseMoney(Object raw, String field, boolean allowNull) {
        if (raw == null || (raw instanceof String s && s.isBlank())) {
            if (allowNull) {
                return null;
            }
            throw BizException.invalidParam("请填写" + field);
        }
        BigDecimal value;
        if (raw instanceof Number n) {
            value = new BigDecimal(n.toString());
        } else {
            String s = text(raw).trim();
            try {
                value = new BigDecimal(s);
            } catch (NumberFormatException e) {
                throw BizException.invalidParam(field + "必须是数字");
            }
        }
        if (value.signum() < 0) {
            throw BizException.invalidParam(field + "不能为负数");
        }
        if (value.compareTo(MAX_PRICE) > 0) {
            throw BizException.invalidParam(field + "超出允许范围");
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Integer optionalInventory(Map<String, Object> payload) {
        Object raw = payload.get("inventory");
        if (raw == null) {
            return null;
        }
        int value;
        if (raw instanceof Number n) {
            value = n.intValue();
        } else {
            String s = text(raw).trim();
            if (s.isEmpty()) {
                return null;
            }
            try {
                value = Integer.parseInt(s);
            } catch (NumberFormatException e) {
                throw BizException.invalidParam("库存必须是整数");
            }
        }
        if (value < 0 || value > MAX_INVENTORY) {
            throw BizException.invalidParam("库存需在 0~" + MAX_INVENTORY + " 之间");
        }
        return value;
    }

    private static String optionalColor(Object raw, String field) {
        if (raw == null) {
            return "";
        }
        String value = text(raw).trim();
        if (value.isEmpty()) {
            return "";
        }
        String normalized = value.startsWith("#") ? value : "#" + value;
        if (!HEX_COLOR.matcher(normalized).matches()) {
            throw BizException.invalidParam(field + "必须是 #RRGGBB 格式");
        }
        return normalized.toUpperCase(Locale.ROOT);
    }

    private static String resolveStockMode(Map<String, Object> payload) {
        Object raw = payload.containsKey("stockMode") ? payload.get("stockMode") : payload.get("stock");
        if (raw == null) {
            return "spot";
        }
        String value = text(raw).trim();
        if (value.isEmpty()) {
            return "spot";
        }
        if ("现货".equals(value)) {
            return "spot";
        }
        if ("定制".equals(value)) {
            return "custom";
        }
        if (!"spot".equals(value) && !"custom".equals(value)) {
            throw BizException.invalidParam("stockMode 只支持 spot（现货）/ custom（定制）");
        }
        return value;
    }

    private String normalizeKey(Object raw, Set<String> currentKeys, List<String> relative, String what) {
        String value = raw instanceof Map<?, ?> map
                ? firstString(map.get("key"), map.get("url"))
                : (raw == null ? null : text(raw));
        if (value == null || value.isBlank()) {
            return "";
        }
        String key = value.trim();
        if (MediaKeyRules.isExternalUrl(key) || MediaKeyRules.isRootRelative(key)) {
            if (currentKeys.contains(key)) {
                return key;
            }
            throw BizException.invalidParam(what + "只接受本地上传的媒体，请重新上传");
        }
        if (!MediaKeyRules.isSafeRelativeKey(key)) {
            throw BizException.invalidParam(what + "路径不合法");
        }
        if (!relative.contains(key)) {
            relative.add(key);
        }
        return key;
    }

    private List<String> normalizeKeyList(Object raw, Set<String> currentKeys, List<String> relative,
                                          String what, int max) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw BizException.invalidParam(what + "必须是数组");
        }
        if (list.size() > max) {
            throw BizException.invalidParam(what + "最多 " + max + " 张");
        }
        List<String> keys = new ArrayList<>();
        for (Object item : list) {
            String key = normalizeKey(item, currentKeys, relative, what);
            if (!key.isEmpty()) {
                keys.add(key);
            }
        }
        return keys;
    }

    private void collectKey(Object raw, Set<String> currentKeys, List<String> relative, String what) {
        normalizeKey(raw, currentKeys, relative, what);
    }

    private void collectListKeys(Object raw, Set<String> currentKeys, List<String> relative, String what) {
        if (raw == null) {
            return;
        }
        if (!(raw instanceof List<?> list)) {
            throw BizException.invalidParam(what + "必须是数组");
        }
        for (Object item : list) {
            normalizeKey(item, currentKeys, relative, what);
        }
    }

    private VideoInput parseVideo(Object raw, Set<String> currentKeys, List<String> relative) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw BizException.invalidParam("video 必须是对象或 null");
        }
        String key = normalizeKey(map.get("key") != null ? map.get("key") : map.get("url"),
                currentKeys, relative, "作品视频");
        if (key.isEmpty()) {
            return null;
        }
        String poster = normalizeKey(map.get("posterKey") != null ? map.get("posterKey") : map.get("poster"),
                currentKeys, relative, "视频封面");
        int seconds = parseDuration(map.get("durationSeconds") != null
                ? map.get("durationSeconds") : map.get("duration"));
        return new VideoInput(key, poster, seconds);
    }

    private static int parseDuration(Object raw) {
        if (raw == null) {
            return 0;
        }
        int seconds;
        if (raw instanceof Number n) {
            seconds = n.intValue();
        } else {
            String s = text(raw).trim();
            if (s.isEmpty()) {
                return 0;
            }
            try {
                if (s.contains(":")) {
                    String[] parts = s.split(":");
                    seconds = Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
                } else {
                    seconds = Integer.parseInt(s);
                }
            } catch (RuntimeException e) {
                throw BizException.invalidParam("视频时长格式不正确");
            }
        }
        if (seconds < 0) {
            throw BizException.invalidParam("视频时长不能为负数");
        }
        if (seconds > MAX_VIDEO_SECONDS) {
            throw BizException.invalidParam("作品视频请控制在 " + MAX_VIDEO_SECONDS + " 秒内");
        }
        return seconds;
    }

    private static List<String> stringList(Object raw, String what) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw BizException.invalidParam(what + "必须是数组");
        }
        List<String> values = new ArrayList<>();
        for (Object item : list) {
            String v = text(item).trim();
            if (!v.isEmpty() && !values.contains(v)) {
                values.add(v);
            }
        }
        return values;
    }

    private static String requireFieldName(Object raw) {
        if (raw == null) {
            throw BizException.invalidParam("属性名不能为空");
        }
        String name = text(raw).trim();
        if (name.isEmpty() || name.length() > 64) {
            throw BizException.invalidParam("属性名不合法");
        }
        return name;
    }

    private static String requireTitle(Map<String, Object> payload) {
        Object raw = payload.get("title");
        if (raw == null) {
            throw BizException.invalidParam("请填写作品标题");
        }
        String title = text(raw).trim();
        if (title.isEmpty()) {
            throw BizException.invalidParam("请填写作品标题");
        }
        if (title.length() > MAX_TITLE) {
            throw BizException.invalidParam("作品标题不能超过 " + MAX_TITLE + " 字");
        }
        return title;
    }

    private static String optionalText(Map<String, Object> payload, String key, String alias,
                                       int max, String field) {
        Object raw = payload.containsKey(key) ? payload.get(key) : (alias == null ? null : payload.get(alias));
        if (raw == null) {
            return "";
        }
        String value = text(raw).trim();
        if (value.length() > max) {
            throw BizException.invalidParam(field + "不能超过 " + max + " 字");
        }
        return value;
    }

    /** {@code <set>} 为空会拼出非法 SQL，先判断是否真有字段要更新（只改媒体时走这里返回 false）。 */
    private static boolean hasBasicChange(ProductWriteMapper.ProductUpdate u) {
        return u.getTitle() != null
                || u.getDescription() != null
                || u.getSceneId() != null
                || u.getCraftId() != null
                || u.isCraftSubProvided()
                || u.isRegionProvided()
                || u.getPrice() != null
                || u.isOriginalPriceProvided()
                || u.getThemeColorFrom() != null
                || u.getThemeColorTo() != null
                || u.getStockMode() != null
                || u.getInventory() != null
                || u.getSizeNote() != null;
    }

    private static void rejectUnknown(Map<String, Object> payload, Set<String> allowed, String what) {
        Set<String> unknown = new LinkedHashSet<>(payload.keySet());
        unknown.removeAll(allowed);
        if (!unknown.isEmpty()) {
            List<String> sorted = unknown.stream().sorted(Comparator.naturalOrder()).toList();
            throw BizException.invalidParam(what + "不支持字段：" + String.join(",", sorted));
        }
    }

    private static String text(Object raw) {
        if (raw instanceof String s) {
            return s;
        }
        if (raw instanceof Number n) {
            return String.valueOf(n);
        }
        if (raw instanceof Boolean b) {
            return String.valueOf(b);
        }
        throw BizException.invalidParam("字段类型不正确");
    }

    private static String firstString(Object a, Object b) {
        Object v = a != null ? a : b;
        return v == null ? null : text(v);
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    private static boolean isBlank(String v) {
        return v == null || v.isBlank();
    }

    private static BizException conflict(String message) {
        return new BizException(ErrorCode.CONFLICT, message);
    }
}
