package com.zhichi.zhichibackend.module.product.service;

import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.auth.ShopGuard;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.config.MediaProperties;
import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import com.zhichi.zhichibackend.module.media.service.MediaService;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.product.dto.ProductManageQuery;
import com.zhichi.zhichibackend.module.product.mapper.ProductWriteMapper;
import com.zhichi.zhichibackend.module.product.vo.ProductManageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ProductManageService} 单测（P2 / L2，13 条）。
 *
 * <p>重点不是"能存进去"，而是五条边界：
 * <ol>
 *   <li>状态机：草稿 → 待审 → （P3 通过）→ 在售 → 下架 → 再上架；非法流转 409，不是静默成功；</li>
 *   <li>不允许绕过审核：草稿/驳回作品点"上架"必须失败；在售作品改价格回退待审；</li>
 *   <li>越权：非成员读/写他人作品一律 404；请求体里的 status / userId 直接 400；</li>
 *   <li>媒体：只接受本店已登记的 objectKey；历史外链不能当新值注入；</li>
 *   <li>重复提交：pending 再提交 409，且只产生一条待审流水。</li>
 * </ol>
 */
public class ProductManageServiceTest {

    private static final long ME = 118L;
    /** Identity 桩：身份只来自登录态，测试里固定为同一账号。 */
    private static final Identity STUB_IDENTITY = new Identity() {
        @Override
        public long id() {
            return ME;
        }

        @Override
        public String userNo() {
            return "U-118";
        }

        @Override
        public List<String> roles() {
            return List.of("artisan");
        }

        @Override
        public boolean hasRole(String role) {
            return "artisan".equals(role);
        }

        @Override
        public String jti() {
            return "test-jti";
        }
    };
    private static final long MY_SHOP = 19L;
    private static final long OTHER_SHOP = 1L;

    private StubMapper mapper;
    private StubMediaService mediaService;
    private StubGuard guard;
    private ProductManageService service;

    @BeforeEach
    void setUp() {
        MediaProperties properties = new MediaProperties();
        mapper = new StubMapper();
        guard = new StubGuard();
        mediaService = new StubMediaService(properties, new MediaUrlResolver(properties));
        guard.allow(MY_SHOP);
        mapper.guard = guard;
        service = new ProductManageService(mapper, guard, mediaService, new MediaUrlResolver(properties),
                STUB_IDENTITY);
    }

    /* ============================================================
     * 1. 白名单 / 越权
     * ============================================================ */

    @Test
    @DisplayName("① 白名单：status / userId / salesCount 一律 400，且不落库")
    void rejectsPlatformFields() {
        BizException e = assertThrows(BizException.class,
                () -> service.create(Map.of("shopId", MY_SHOP, "title", "青花杯", "status", "on_sale")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("status");

        assertThrows(BizException.class,
                () -> service.create(Map.of("shopId", MY_SHOP, "title", "青花杯", "userId", 1)));
        assertThrows(BizException.class,
                () -> service.create(Map.of("shopId", MY_SHOP, "title", "青花杯", "salesCount", 999)));
        assertThat(mapper.products).isEmpty();
    }

    @Test
    @DisplayName("② 越权：非成员店铺创建 404；他人作品读改写 404")
    void rejectsNonMember() {
        guard.forbid(MY_SHOP);
        BizException e = assertThrows(BizException.class,
                () -> service.create(Map.of("shopId", MY_SHOP, "title", "青花杯")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(mapper.products).isEmpty();

        guard.allow(MY_SHOP);
        long id = newProduct(OTHER_SHOP, ProductManageService.STATUS_DRAFT, null);
        assertThrows(BizException.class, () -> service.detail(id));
        assertThrows(BizException.class,
                () -> service.update(id, Map.of("title", "改标题")));
    }

    @Test
    @DisplayName("③ 请求体 shopId 与作品所属店铺不一致 → 400（不能借改作品挪店）")
    void rejectsShopMismatch() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        BizException e = assertThrows(BizException.class,
                () -> service.update(id, Map.of("shopId", OTHER_SHOP, "title", "改标题")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.products.get(id).getTitle()).isEqualTo("测试作品");
    }

    /* ============================================================
     * 2. 创建 / 草稿
     * ============================================================ */

    @Test
    @DisplayName("④ 创建草稿：状态 draft、编号 P{id}、写一条流水")
    void createDraft() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("shopId", MY_SHOP);
        body.put("title", "天青釉主人杯");
        body.put("price", "368.00");
        body.put("scene", "tea");
        body.put("craft", "glaze");
        body.put("craftSub", "汝窑天青");
        body.put("region", "jingdezhen");
        body.put("stock", "现货");
        body.put("inventory", 3);
        body.put("material", Map.of("firing", "柴窑"));
        body.put("spec", Map.of("容量", "120ml"));
        ProductManageVO vo = service.create(body);

        assertThat(vo.getStatus()).isEqualTo(ProductManageService.STATUS_DRAFT);
        assertThat(vo.getStatusText()).isEqualTo("草稿");
        assertThat(vo.getProductNo()).isEqualTo("P" + vo.getId());
        assertThat(vo.getStockMode()).isEqualTo("spot");
        assertThat(vo.getCraftSub()).isEqualTo("汝窑天青");
        assertThat(vo.getMaterial().getFiring()).isEqualTo("柴窑");
        assertThat(vo.getSpec()).containsEntry("容量", "120ml");
        assertThat(mapper.logs).hasSize(1);
        assertThat(mapper.logs.get(0).getToStatus()).isEqualTo(ProductManageService.STATUS_DRAFT);
    }

    @Test
    @DisplayName("⑤ 创建缺少必填 scene/craft/price → 400，不落库")
    void createRequiresMandatory() {
        BizException e = assertThrows(BizException.class, () -> service.create(Map.of(
                "shopId", MY_SHOP, "title", "缺字段作品")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(e.getMessage()).contains("场景");
        assertThat(mapper.products).isEmpty();
    }

    /* ============================================================
     * 3. 状态机
     * ============================================================ */

    @Test
    @DisplayName("⑥ 草稿提交审核：draft → pending，流水 from/to 正确")
    void submitMovesToPending() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        mapper.media(id, "gallery", "products/19/a.jpg");

        ProductManageVO vo = service.changeStatus(id, Map.of("to", "pending"));
        assertThat(vo.getStatus()).isEqualTo(ProductManageService.STATUS_PENDING);
        assertThat(mapper.logs).anyMatch(l -> "draft".equals(l.getFromStatus())
                && "pending".equals(l.getToStatus()));
    }

    @Test
    @DisplayName("⑦ 重复提交：pending 再提交 409，不产生第二条待审流水")
    void submitTwiceConflicts() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        mapper.media(id, "gallery", "products/19/a.jpg");
        service.changeStatus(id, Map.of("to", "pending"));
        int before = mapper.logs.size();

        BizException e = assertThrows(BizException.class, () -> service.changeStatus(id, Map.of("to", "pending")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.logs).hasSize(before);
        assertThat(mapper.products.get(id).getStatus()).isEqualTo(ProductManageService.STATUS_PENDING);
    }

    @Test
    @DisplayName("⑧ 商家自行上架（to=on_sale）→ 409（不允许绕过审核）")
    void merchantCannotSelfOnSale() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_OFF_SHELF, LocalDateTime.now());
        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(id, Map.of("to", "on_sale")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).contains("审核");
        assertThat(mapper.products.get(id).getStatus()).isEqualTo(ProductManageService.STATUS_OFF_SHELF);
    }

    @Test
    @DisplayName("⑨ 下架：on_sale → off_shelf；再重新提审 → pending（不直接回 on_sale）")
    void offShelfThenResubmit() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_ON_SALE, LocalDateTime.now());
        mapper.media(id, "cover", "products/19/c.jpg");

        ProductManageVO off = service.changeStatus(id, Map.of("to", "off_shelf"));
        assertThat(off.getStatus()).isEqualTo(ProductManageService.STATUS_OFF_SHELF);
        assertThat(mapper.logs).anyMatch(l -> "on_sale".equals(l.getFromStatus())
                && "off_shelf".equals(l.getToStatus()));

        ProductManageVO resubmit = service.changeStatus(id, Map.of("to", "pending"));
        assertThat(resubmit.getStatus()).isEqualTo(ProductManageService.STATUS_PENDING);
        assertThat(mapper.logs).anyMatch(l -> "off_shelf".equals(l.getFromStatus())
                && "pending".equals(l.getToStatus()));
    }

    @Test
    @DisplayName("⑩ 非法状态：draft 直接下架 → 409")
    void draftCannotOffShelf() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        BizException e = assertThrows(BizException.class,
                () -> service.changeStatus(id, Map.of("to", "off_shelf")));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(mapper.products.get(id).getStatus()).isEqualTo(ProductManageService.STATUS_DRAFT);
    }

    @Test
    @DisplayName("⑪ 在售作品不可直接编辑（改价/改素材都 409，必须先下架）")
    void onSaleNotDirectlyEditable() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_ON_SALE, LocalDateTime.now());
        mapper.media(id, "cover", "products/19/c.jpg");

        BizException basic = assertThrows(BizException.class,
                () -> service.update(id, Map.of("price", "399.00")));
        assertThat(basic.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(basic.getMessage()).contains("下架");

        BizException profile = assertThrows(BizException.class,
                () -> service.updateProfile(id, Map.of("introImgs", List.of())));
        assertThat(profile.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        assertThat(mapper.products.get(id).getStatus()).isEqualTo(ProductManageService.STATUS_ON_SALE);
    }

    @Test
    @DisplayName("⑫ 软删：on_sale 409；off_shelf 成功且列表不再返回")
    void deleteRules() {
        long onSale = newProduct(MY_SHOP, ProductManageService.STATUS_ON_SALE, LocalDateTime.now());
        BizException e = assertThrows(BizException.class, () -> service.delete(onSale));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);

        long offShelf = newProduct(MY_SHOP, ProductManageService.STATUS_OFF_SHELF, LocalDateTime.now());
        service.delete(offShelf);
        assertThat(mapper.deleted).contains(offShelf);

        ProductManageQuery query = new ProductManageQuery();
        query.setSid("S-DEV-01");
        assertThat(service.list(query).getList()).extracting(ProductManageVO::getId)
                .doesNotContain(offShelf);
    }

    /* ============================================================
     * 4. 媒体 / 列表
     * ============================================================ */

    @Test
    @DisplayName("⑬ 媒体：非法 key（他人店/未登记）400；历史外链当新值注入也 400")
    void mediaBindingIsStrict() {
        long id = newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        mediaService.rejectIfNotBindable("products/1/steal.jpg");

        BizException e = assertThrows(BizException.class,
                () -> service.updateProfile(id, Map.of("gallery", List.of("products/1/steal.jpg"))));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        BizException ext = assertThrows(BizException.class, () -> service.updateProfile(id,
                Map.of("gallery", List.of("https://images.unsplash.com/photo-1"))));
        assertThat(ext.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(ext.getMessage()).contains("本地上传");
    }

    @Test
    @DisplayName("⑭ 列表：缺 sid 400；按状态过滤只返回本店作品")
    void listRequiresShopAndFilters() {
        BizException e = assertThrows(BizException.class, () -> service.list(new ProductManageQuery()));
        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);

        newProduct(MY_SHOP, ProductManageService.STATUS_DRAFT, null);
        newProduct(MY_SHOP, ProductManageService.STATUS_ON_SALE, LocalDateTime.now());
        newProduct(OTHER_SHOP, ProductManageService.STATUS_DRAFT, null);

        ProductManageQuery query = new ProductManageQuery();
        query.setSid("S-DEV-01");
        query.setStatus(ProductManageService.STATUS_DRAFT);
        assertThat(service.list(query).getTotal()).isEqualTo(1);

        query.setStatus("not-a-status");
        assertThrows(BizException.class, () -> service.list(query));
    }

    /* ============================================================
     * 夹具 / 桩
     * ============================================================ */

    private long newProduct(long shopId, String status, LocalDateTime publishedAt) {
        long id = mapper.nextId++;
        ProductWriteMapper.ManageRow row = new ProductWriteMapper.ManageRow();
        row.setId(id);
        row.setProductNo("P" + id);
        row.setShopId(shopId);
        row.setShopNo(shopId == MY_SHOP ? "S-DEV-01" : "S1");
        row.setTitle("测试作品");
        row.setDescription("");
        row.setPrice(new BigDecimal("368.00"));
        row.setStockMode("spot");
        row.setInventory(5);
        row.setSalesCount(0);
        row.setStatus(status);
        row.setSizeNote("");
        row.setSceneCode("tea");
        row.setCraftCode("glaze");
        row.setRegionCode("jingdezhen");
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        row.setPublishedAt(publishedAt);
        mapper.products.put(id, row);
        guard.productShop.put(id, shopId);
        return id;
    }

    /** ShopGuard 桩：只保留"是否成员 / 是否作品归属"两个判定，其余逻辑与生产实现无关。 */
    static class StubGuard extends ShopGuard {
        private final List<Long> allowedShops = new ArrayList<>();
        /** 模拟 ShopMemberMapper.selectProductShopId：作品 → 店铺。 */
        final Map<Long, Long> productShop = new HashMap<>();

        StubGuard() {
            super(null, null);
        }

        void allow(long shopId) {
            allowedShops.add(shopId);
        }

        void forbid(long shopId) {
            allowedShops.remove(shopId);
        }

        @Override
        public void requireMember(long shopId) {
            if (!allowedShops.contains(shopId)) {
                throw BizException.notFound("店铺");
            }
        }

        @Override
        public long requireProductOwner(long productId) {
            Long shopId = productShop.get(productId);
            if (shopId == null || !allowedShops.contains(shopId)) {
                throw BizException.notFound("作品");
            }
            return shopId;
        }

        @Override
        public String requireMemberRole(long shopId) {
            return "owner";
        }
    }

    /** MediaService 桩：只实现"绑定校验"，不碰磁盘与数据库。 */
    static class StubMediaService extends MediaService {
        private final List<String> rejected = new ArrayList<>();

        StubMediaService(MediaProperties properties, MediaUrlResolver resolver) {
            super(properties, null, null, resolver, STUB_IDENTITY, null);
        }

        void rejectIfNotBindable(String key) {
            rejected.add(key);
        }

        @Override
        public Map<String, MediaObjectMapper.MediaObjectRow> requireBindable(Collection<String> keys, long shopId) {
            for (String key : keys) {
                if (rejected.contains(key) || key.startsWith("products/1/")) {
                    throw BizException.invalidParam("媒体不属于该店铺：" + key);
                }
            }
            return Map.of();
        }
    }

    /**
     * 内存版 Mapper：只实现本服务用到的方法，行为尽量贴近 SQL（软删过滤、按店过滤、状态更新）。
     * 用真实接口而不是 Mockito，避免"桩方法名一改，测试还是绿的"。
     *
     * <p>{@code public} 是给 P3 的 {@code ProductAuditServiceTest} 复用同一套内存模型
     * （审核端与商家端读写的是同一批行，两套桩容易在"状态语义"上分叉）。
     */
    public static class StubMapper implements ProductWriteMapper {

        final Map<Long, ManageRow> products = new LinkedHashMap<>();
        final Map<Long, List<MediaRow>> media = new HashMap<>();
        final Map<Long, List<AttrRow>> attrs = new HashMap<>();
        final Map<Long, List<String>> vessels = new HashMap<>();
        final Map<Long, List<String>> tags = new HashMap<>();
        final List<StatusLog> logs = new ArrayList<>();
        /** 审核流水读模型（按作品分组），模拟 SQL 的标量子查询 reject_reason / submitted_at。 */
        final Map<Long, List<StatusLogRow>> logRows = new HashMap<>();
        long logSeq = 0;
        final List<Long> deleted = new ArrayList<>();
        long nextId = 2000;
        StubGuard guard;

        /** P3 测试用：直接塞一条作品（避免走 create 的完整校验）。 */
        public void put(ManageRow row) {
            products.put(row.getId(), row);
        }

        /** P3 测试用：查看已写入的审核流水（业务侧）。 */
        public List<StatusLog> statusLogs() {
            return logs;
        }

        /**
         * 模拟 manageColumns 里的两个标量子查询：
         * 最近一条 rejected 流水的 note、最近一条 pending 流水的时间。
         */
        private ManageRow decorate(ManageRow row) {
            List<StatusLogRow> rows = logRows.getOrDefault(row.getId(), List.of());
            String reject = null;
            LocalDateTime submitted = null;
            for (StatusLogRow r : rows) {
                if ("rejected".equals(r.getToStatus())) {
                    reject = r.getNote();
                }
                if ("pending".equals(r.getToStatus())) {
                    submitted = r.getCreatedAt();
                }
            }
            row.setRejectReason(reject);
            row.setSubmittedAt(submitted);
            return row;
        }

        void media(long productId, String role, String key) {
            MediaRow row = new MediaRow();
            row.setMediaRole(role);
            row.setObjectKey(key);
            row.setPosterKey("");
            row.setDurationSeconds(0);
            row.setSortNo(0);
            media.computeIfAbsent(productId, k -> new ArrayList<>()).add(row);
        }

        private boolean visible(ManageRow row) {
            return !deleted.contains(row.getId());
        }

        @Override
        public List<ManageRow> selectManagePage(long shopId, String status, String keyword, int offset, int limit) {
            return products.values().stream()
                    .filter(this::visible)
                    .filter(p -> p.getShopId() == shopId)
                    .filter(p -> status == null || status.equals(p.getStatus()))
                    .filter(p -> keyword == null || p.getTitle().contains(keyword))
                    .sorted(Comparator.comparing(ManageRow::getId).reversed())
                    .skip(offset).limit(limit)
                    .map(this::decorate)
                    .collect(Collectors.toList());
        }

        @Override
        public long countManage(long shopId, String status, String keyword) {
            return selectManagePage(shopId, status, keyword, 0, Integer.MAX_VALUE).size();
        }

        @Override
        public ManageRow selectManageDetail(long id) {
            ManageRow row = products.get(id);
            return row != null && visible(row) ? decorate(row) : null;
        }

        /* ---------- P3：平台审核端读 ---------- */

        @Override
        public List<ManageRow> selectAuditPage(String status, String keyword, Long shopId, int offset, int limit) {
            return products.values().stream()
                    .filter(this::visible)
                    .filter(p -> shopId == null || p.getShopId().equals(shopId))
                    .filter(p -> status == null || status.equals(p.getStatus()))
                    .filter(p -> keyword == null
                            || (p.getTitle() != null && p.getTitle().contains(keyword))
                            || (p.getProductNo() != null && p.getProductNo().contains(keyword))
                            || (p.getShopName() != null && p.getShopName().contains(keyword)))
                    .sorted(Comparator.comparing(ManageRow::getId).reversed())
                    .skip(offset).limit(limit)
                    .map(this::decorate)
                    .collect(Collectors.toList());
        }

        @Override
        public long countAudit(String status, String keyword, Long shopId) {
            return selectAuditPage(status, keyword, shopId, 0, Integer.MAX_VALUE).size();
        }

        @Override
        public List<StatusLogRow> selectStatusLogs(long productId) {
            return logRows.getOrDefault(productId, List.of()).stream()
                    .sorted(Comparator.comparing(StatusLogRow::getId).reversed())
                    .collect(Collectors.toList());
        }

        @Override
        public Long selectShopId(long id) {
            ManageRow row = products.get(id);
            return row != null && visible(row) ? row.getShopId() : null;
        }

        @Override
        public Long selectShopIdByNo(String shopNo) {
            if ("S-DEV-01".equals(shopNo)) {
                return 19L;
            }
            if ("S1".equals(shopNo)) {
                return 1L;
            }
            return null;
        }

        @Override
        public StatusRow selectForUpdate(long id) {
            ManageRow row = selectManageDetail(id);
            if (row == null) {
                return null;
            }
            StatusRow status = new StatusRow();
            status.setId(row.getId());
            status.setShopId(row.getShopId());
            status.setStatus(row.getStatus());
            status.setPublishedAt(row.getPublishedAt());
            status.setProductNo(row.getProductNo());
            return status;
        }

        @Override
        public int insertProduct(ProductInsert insert) {
            long id = nextId++;
            insert.setId(id);
            ManageRow row = new ManageRow();
            row.setId(id);
            row.setProductNo(insert.getProductNo());
            row.setShopId(insert.getShopId());
            row.setShopNo("S-DEV-01");
            row.setTitle(insert.getTitle());
            row.setDescription(insert.getDescription());
            row.setCraftSubName(insert.getCraftSubId() == null ? null : "汝窑天青");
            row.setPrice(insert.getPrice());
            row.setOriginalPrice(insert.getOriginalPrice());
            row.setStockMode(insert.getStockMode());
            row.setInventory(insert.getInventory());
            row.setSalesCount(0);
            row.setStatus(insert.getStatus());
            row.setSizeNote(insert.getSizeNote());
            row.setSceneCode(insert.getSceneId() == null ? null : "tea");
            row.setCraftCode(insert.getCraftId() == null ? null : "glaze");
            row.setRegionCode(insert.getRegionId() == null ? null : "jingdezhen");
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            products.put(id, row);
            if (guard != null) {
                guard.productShop.put(id, insert.getShopId());
            }
            return 1;
        }

        @Override
        public int updateProductNo(long id, String productNo) {
            products.get(id).setProductNo(productNo);
            return 1;
        }

        @Override
        public int updateBasic(ProductUpdate u) {
            ManageRow row = products.get(u.getId());
            if (row == null) {
                return 0;
            }
            if (u.getTitle() != null) {
                row.setTitle(u.getTitle());
            }
            if (u.getDescription() != null) {
                row.setDescription(u.getDescription());
            }
            if (u.getPrice() != null) {
                row.setPrice(u.getPrice());
            }
            if (u.isOriginalPriceProvided()) {
                row.setOriginalPrice(u.getOriginalPrice());
            }
            if (u.getSceneId() != null) {
                row.setSceneCode("tea");
            }
            if (u.getCraftId() != null) {
                row.setCraftCode("glaze");
            }
            if (u.isCraftSubProvided()) {
                row.setCraftSubName(u.getCraftSubId() == null ? null : "汝窑天青");
            }
            if (u.isRegionProvided()) {
                row.setRegionCode(u.getRegionId() == null ? null : "jingdezhen");
            }
            if (u.getStockMode() != null) {
                row.setStockMode(u.getStockMode());
            }
            if (u.getInventory() != null) {
                row.setInventory(u.getInventory());
            }
            if (u.getSizeNote() != null) {
                row.setSizeNote(u.getSizeNote());
            }
            row.setUpdatedAt(LocalDateTime.now());
            return 1;
        }

        @Override
        public int updateStatus(long id, String status, LocalDateTime publishedAt, boolean fillPublished) {
            ManageRow row = products.get(id);
            if (row == null) {
                return 0;
            }
            row.setStatus(status);
            if (fillPublished && row.getPublishedAt() == null) {
                row.setPublishedAt(publishedAt);
            }
            return 1;
        }

        /** 模拟 {@code UPDATE ... AND status = #{from}}：源状态不符返回 0 行（并发审核的最后一道闸）。 */
        @Override
        public int updateStatusFrom(long id, String from, String to,
                                    LocalDateTime publishedAt, boolean fillPublished) {
            ManageRow row = products.get(id);
            if (row == null || !from.equals(row.getStatus())) {
                return 0;
            }
            row.setStatus(to);
            if (fillPublished && row.getPublishedAt() == null) {
                row.setPublishedAt(publishedAt);
            }
            return 1;
        }

        @Override
        public int softDelete(long id) {
            deleted.add(id);
            return 1;
        }

        @Override
        public List<MediaRow> selectMedia(long productId) {
            return media.getOrDefault(productId, List.of());
        }

        @Override
        public int deleteMediaByRoles(long productId, List<String> roles) {
            List<MediaRow> list = media.get(productId);
            if (list != null) {
                list.removeIf(m -> roles.contains(m.getMediaRole()));
            }
            return 1;
        }

        @Override
        public int insertMedia(MediaInsert row) {
            MediaRow m = new MediaRow();
            m.setMediaRole(row.getMediaRole());
            m.setObjectKey(row.getObjectKey());
            m.setPosterKey(row.getPosterKey());
            m.setDurationSeconds(row.getDurationSeconds());
            m.setSortNo(row.getSortNo());
            media.computeIfAbsent(row.getProductId(), k -> new ArrayList<>()).add(m);
            return 1;
        }

        @Override
        public List<AttrRow> selectAttributes(long productId) {
            return attrs.getOrDefault(productId, List.of());
        }

        @Override
        public int deleteAttributes(long productId) {
            attrs.remove(productId);
            return 1;
        }

        @Override
        public int insertAttribute(AttrInsert row) {
            AttrRow a = new AttrRow();
            a.setAttributeGroup(row.getAttributeGroup());
            a.setAttributeName(row.getAttributeName());
            a.setAttributeValue(row.getAttributeValue());
            a.setSortNo(row.getSortNo());
            attrs.computeIfAbsent(row.getProductId(), k -> new ArrayList<>()).add(a);
            return 1;
        }

        @Override
        public List<VesselRow> selectVessels(long productId) {
            return vessels.getOrDefault(productId, List.of()).stream().map(name -> {
                VesselRow v = new VesselRow();
                v.setName(name);
                return v;
            }).collect(Collectors.toList());
        }

        @Override
        public int deleteVessels(long productId) {
            vessels.remove(productId);
            return 1;
        }

        @Override
        public int insertVessel(long productId, long categoryId) {
            vessels.computeIfAbsent(productId, k -> new ArrayList<>()).add("主人杯");
            return 1;
        }

        @Override
        public List<TagRow> selectTags(long productId) {
            return tags.getOrDefault(productId, List.of()).stream().map(name -> {
                TagRow t = new TagRow();
                t.setName(name);
                return t;
            }).collect(Collectors.toList());
        }

        @Override
        public int deleteTags(long productId) {
            tags.remove(productId);
            return 1;
        }

        @Override
        public int insertTag(long productId, long tagId) {
            tags.computeIfAbsent(productId, k -> new ArrayList<>()).add("手作");
            return 1;
        }

        @Override
        public int insertStatusLog(StatusLog row) {
            logs.add(row);
            StatusLogRow read = new StatusLogRow();
            read.setId(++logSeq);
            read.setActorUserId(row.getActorUserId());
            read.setFromStatus(row.getFromStatus());
            read.setToStatus(row.getToStatus());
            read.setNote(row.getNote());
            // 递增时间，保证"最新一条"的判定在测试里稳定
            read.setCreatedAt(LocalDateTime.of(2026, 11, 13, 9, 0).plusMinutes(logSeq));
            logRows.computeIfAbsent(row.getProductId(), k -> new ArrayList<>()).add(read);
            return 1;
        }

        @Override
        public Long selectCategoryIdByCode(String categoryType, String code) {
            return switch (categoryType + ":" + code) {
                case "scene:tea" -> 1L;
                case "craft:glaze" -> 203L;
                case "region:jingdezhen" -> 401L;
                default -> null;
            };
        }

        @Override
        public Long selectCategoryIdByName(String categoryType, String name) {
            if ("vessel".equals(categoryType) && "主人杯".equals(name)) {
                return 501L;
            }
            if ("craft_sub".equals(categoryType) && "汝窑天青".equals(name)) {
                return 310L;
            }
            return null;
        }

        @Override
        public Long selectCraftSubId(String craftCode, String name) {
            return "glaze".equals(craftCode) && "汝窑天青".equals(name) ? 310L : null;
        }

        @Override
        public Long selectTagIdByName(String name) {
            return "手作".equals(name) ? 9L : null;
        }
    }
}
