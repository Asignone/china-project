package com.zhichi.zhichibackend.module.favorite.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.favorite.dto.FavoriteAddRequest;
import com.zhichi.zhichibackend.module.favorite.mapper.FavoriteMapper;
import com.zhichi.zhichibackend.module.product.service.ProductQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 收藏服务的幂等与隔离（B 线）。
 *
 * <p>幂等靠 {@code INSERT IGNORE} + 唯一索引 {@code uk_user_target}、以及无条件 {@code DELETE}，
 * 所以 fake 必须**复现唯一键**（同一 (user, type, target) 只存一份），否则"重复收藏"用例是假的。
 *
 * <p>作品快照的装配依赖作品域，由 HTTP 用例覆盖；本类只验证"收藏关系"本身。
 */
class FavoriteServiceTest {

    private static final long USER_A = 901L;
    private static final long USER_B = 902L;

    private FakeFavoriteMapper mapper;
    private FavoriteService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeFavoriteMapper();
        // add / remove / has 不经过作品域，故传空依赖；listWorks 由 HTTP 用例覆盖
        service = new FavoriteService(mapper, new ProductQueryService(null, null, null));
    }

    private static FavoriteAddRequest dto(String type, String id) {
        Map<String, Object> body = new HashMap<>();
        body.put("target_type", type);
        body.put("target_id", id);
        return FavoriteAddRequest.from(body);
    }

    @Test
    @DisplayName("重复收藏同一作品：两次都成功，但只有一行")
    void addIsIdempotent() {
        assertThat(service.add(USER_A, dto("product", "1001"))).isTrue();
        assertThat(service.add(USER_A, dto("product", "1001"))).isTrue();

        assertThat(mapper.count(USER_A, "product", 1001)).isEqualTo(1);
    }

    @Test
    @DisplayName("重复取消收藏：两次都成功，最终为未收藏")
    void removeIsIdempotent() {
        service.add(USER_A, dto("product", "1001"));

        assertThat(service.removeProduct(USER_A, "1001")).isTrue();
        assertThat(service.removeProduct(USER_A, "1001")).isTrue();

        assertThat(service.hasProduct(USER_A, "1001")).isFalse();
    }

    @Test
    @DisplayName("收藏状态按用户隔离：B 的收藏与取消都不影响 A")
    void isolationBetweenUsers() {
        service.add(USER_A, dto("product", "1001"));

        assertThat(service.hasProduct(USER_A, "1001")).isTrue();
        assertThat(service.hasProduct(USER_B, "1001")).isFalse();

        // B "取消"同一个作品：只可能删掉 B 自己的行（本来就没有）
        assertThat(service.removeProduct(USER_B, "1001")).isTrue();
        assertThat(service.hasProduct(USER_A, "1001")).isTrue();
        assertThat(mapper.count(USER_A, "product", 1001)).isEqualTo(1);
    }

    @Test
    @DisplayName("店铺用 shop_no 收藏，内部落 target_id = 内部主键")
    void shopResolvedByNo() {
        assertThat(service.add(USER_A, dto("shop", "S1"))).isTrue();
        assertThat(mapper.count(USER_A, "shop", 1)).isEqualTo(1);
        assertThat(service.hasShop(USER_A, "S1")).isTrue();
        assertThat(service.hasShop(USER_A, "1")).as("数字 sid 同样可解析").isTrue();
    }

    @Test
    @DisplayName("不存在 / 下架 / 测试店铺：404 与 410 分开报")
    void unavailableTargets() {
        assertThatThrownBy(() -> service.add(USER_A, dto("product", "999999")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        mapper.products.get(1002L).setStatus("off_shelf");
        assertThatThrownBy(() -> service.add(USER_A, dto("product", "1002")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.GONE);

        assertThatThrownBy(() -> service.add(USER_A, dto("product", "1003")))
                .as("测试店铺作品按不存在处理")
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThatThrownBy(() -> service.add(USER_A, dto("shop", "S404")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("非法 target_id 不写库、不报错（取消语义）")
    void removeWithBadIdIsNoop() {
        assertThat(service.removeProduct(USER_A, "abc")).isTrue();
        assertThat(service.hasProduct(USER_A, "abc")).isFalse();
    }

    /* ============================================================
     * 内存版 Mapper：用 (user, type, target) 三元组复现唯一索引
     * ============================================================ */
    static final class FakeFavoriteMapper implements FavoriteMapper {

        final Set<String> rows = new LinkedHashSet<>();
        final Map<Long, ProductRef> products = new HashMap<>();
        final Map<Long, ShopRef> shopsById = new HashMap<>();
        final Map<String, ShopRef> shopsByNo = new HashMap<>();

        FakeFavoriteMapper() {
            products.put(1001L, product(1001L, "on_sale", false));
            products.put(1002L, product(1002L, "on_sale", false));
            products.put(1003L, product(1003L, "on_sale", true));

            ShopRef shop = new ShopRef();
            shop.setId(1L);
            shop.setShopNo("S1");
            shop.setStatus("active");
            shop.setIsTest(false);
            shopsById.put(1L, shop);
            shopsByNo.put("S1", shop);
        }

        private static ProductRef product(long id, String status, boolean testShop) {
            ProductRef ref = new ProductRef();
            ref.setId(id);
            ref.setStatus(status);
            ref.setShopIsTest(testShop);
            return ref;
        }

        int count(long userId, String type, long targetId) {
            return rows.contains(key(userId, type, targetId)) ? 1 : 0;
        }

        private static String key(long userId, String type, long targetId) {
            return userId + "|" + type + "|" + targetId;
        }

        @Override
        public List<FavoriteRow> selectProductIds(long userId) {
            List<FavoriteRow> out = new ArrayList<>();
            for (String key : rows) {
                String[] parts = key.split("\\|");
                if (Long.parseLong(parts[0]) != userId || !"product".equals(parts[1])) {
                    continue;
                }
                FavoriteRow row = new FavoriteRow();
                row.setTargetId(Long.parseLong(parts[2]));
                row.setCreatedAt(LocalDateTime.now());
                out.add(row);
            }
            return out;
        }

        @Override
        public List<ShopRow> selectShops(long userId) {
            return List.of();
        }

        @Override
        public int exists(long userId, String targetType, long targetId) {
            return rows.contains(key(userId, targetType, targetId)) ? 1 : 0;
        }

        @Override
        public int insertIgnore(long userId, String targetType, long targetId) {
            // 唯一索引语义：已存在时不影响行数
            return rows.add(key(userId, targetType, targetId)) ? 1 : 0;
        }

        @Override
        public int delete(long userId, String targetType, long targetId) {
            return rows.remove(key(userId, targetType, targetId)) ? 1 : 0;
        }

        @Override
        public ProductRef selectProduct(long id) {
            return products.get(id);
        }

        @Override
        public ShopRef selectShopById(long id) {
            return shopsById.get(id);
        }

        @Override
        public ShopRef selectShopByNo(String shopNo) {
            return shopsByNo.get(shopNo);
        }
    }
}
