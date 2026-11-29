package com.zhichi.zhichibackend.module.history.service;

import com.zhichi.zhichibackend.support.TestMediaResolver;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.history.mapper.HistoryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 浏览足迹写入规则（W6-2）。
 *
 * <p>不启动 Spring、不连库：内存版 mapper 复现"同作品只留最新 / 只作用于本人 / 超上限裁剪"三条语义。
 * 重点覆盖：
 * <ol>
 *   <li>隐私开关关闭时<b>不写库</b>（返回 false，而不是"写了但前端不显示"）；</li>
 *   <li>同作品再次浏览是刷新时间，不新增行；</li>
 *   <li>他人足迹 id 一律 404（不是 403）；</li>
 *   <li>超过 200 条时删最早的，保留最近 MAX_ENTRIES 条。</li>
 * </ol>
 */
class HistoryServiceTest {

    private static final long USER_A = 501L;
    private static final long USER_B = 502L;
    private static final long PRODUCT_OK = 1001L;

    private FakeHistoryMapper mapper;
    private HistoryService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeHistoryMapper();
        service = new HistoryService(mapper, TestMediaResolver.create());
    }

    @Test
    @DisplayName("隐私开关关闭：不写库，返回 false")
    void privacyOffDoesNotWrite() {
        mapper.historyEnabled = 0;

        boolean recorded = service.record(USER_A, Map.of("product_id", PRODUCT_OK));

        assertThat(recorded).isFalse();
        assertThat(mapper.rows).isEmpty();
    }

    @Test
    @DisplayName("无隐私设置行时按开启处理（与建号默认值一致）")
    void missingPrivacyRowTreatedAsEnabled() {
        mapper.historyEnabled = null;

        assertThat(service.record(USER_A, Map.of("product_id", PRODUCT_OK))).isTrue();
        assertThat(mapper.rows).hasSize(1);
    }

    @Test
    @DisplayName("同作品再次浏览：刷新时间，不新增行")
    void sameProductTouchesInsteadOfInserting() {
        service.record(USER_A, Map.of("product_id", PRODUCT_OK));
        LocalDateTime first = mapper.rows.get(0).viewedAt;
        mapper.rows.get(0).viewedAt = first.minusMinutes(5);

        service.record(USER_A, Map.of("product_id", PRODUCT_OK));

        assertThat(mapper.rows).hasSize(1);
        assertThat(mapper.rows.get(0).viewedAt).isAfter(first.minusMinutes(5));
    }

    @Test
    @DisplayName("作品不存在或已软删：404")
    void unknownProductIs404() {
        assertThatThrownBy(() -> service.record(USER_A, Map.of("product_id", 999999L)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        mapper.deletedProductId = PRODUCT_OK;
        assertThatThrownBy(() -> service.record(USER_A, Map.of("product_id", PRODUCT_OK)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("非法字段与缺 product_id：400，且不产生写入")
    void invalidBodyRejected() {
        assertThatThrownBy(() -> service.record(USER_A, Map.of("user_id", 1)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThatThrownBy(() -> service.record(USER_A, new HashMap<>()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);

        assertThat(mapper.rows).isEmpty();
    }

    @Test
    @DisplayName("删除他人足迹：404；删除本人：生效")
    void deleteOwnership() {
        service.record(USER_A, Map.of("product_id", PRODUCT_OK));
        long id = mapper.rows.get(0).id;

        assertThatThrownBy(() -> service.remove(USER_B, String.valueOf(id)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(mapper.rows).hasSize(1);

        service.remove(USER_A, String.valueOf(id));
        assertThat(mapper.rows).isEmpty();
    }

    @Test
    @DisplayName("非数字 id：按 404 处理，不泄露解析细节")
    void nonNumericIdIs404() {
        assertThatThrownBy(() -> service.remove(USER_A, "abc"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("超过上限：保留最近 200 条，删最早的")
    void prunesOldestBeyondLimit() {
        mapper.rows.clear();
        for (int i = 0; i < HistoryService.MAX_ENTRIES + 5; i++) {
            FakeHistoryMapper.Row row = new FakeHistoryMapper.Row();
            row.id = 1000L + i;
            row.userId = USER_A;
            row.productId = 5000L + i;
            row.viewedAt = LocalDateTime.now().minusMinutes(HistoryService.MAX_ENTRIES + 10L - i);
            mapper.rows.add(row);
        }

        service.record(USER_A, Map.of("product_id", PRODUCT_OK));

        assertThat(mapper.countByUser(USER_A)).isEqualTo(HistoryService.MAX_ENTRIES);
    }

    /* ============================================================ 内存 mapper */

    static class FakeHistoryMapper implements HistoryMapper {

        final List<Row> rows = new ArrayList<>();
        Integer historyEnabled = 1;
        Long deletedProductId = null;
        private long seq = 1;

        static class Row {
            long id;
            long userId;
            long productId;
            LocalDateTime viewedAt;
        }

        @Override
        public Long selectLatestId(long userId, long productId) {
            return rows.stream()
                    .filter(r -> r.userId == userId && r.productId == productId)
                    .max(Comparator.comparing((Row r) -> r.viewedAt).thenComparingLong(r -> r.id))
                    .map(r -> r.id)
                    .orElse(null);
        }

        @Override
        public int touch(long id, long userId) {
            for (Row r : rows) {
                if (r.id == id && r.userId == userId) {
                    r.viewedAt = LocalDateTime.now();
                    return 1;
                }
            }
            return 0;
        }

        @Override
        public int insert(long userId, long productId) {
            Row row = new Row();
            row.id = seq++;
            row.userId = userId;
            row.productId = productId;
            row.viewedAt = LocalDateTime.now();
            rows.add(row);
            return 1;
        }

        @Override
        public int deleteOwned(long id, long userId) {
            return rows.removeIf(r -> r.id == id && r.userId == userId) ? 1 : 0;
        }

        @Override
        public int deleteAll(long userId) {
            int before = rows.size();
            rows.removeIf(r -> r.userId == userId);
            return before - rows.size();
        }

        @Override
        public int deleteOldest(long userId, int limit) {
            List<Row> mine = new ArrayList<>();
            for (Row r : rows) {
                if (r.userId == userId) {
                    mine.add(r);
                }
            }
            mine.sort(Comparator.comparing((Row r) -> r.viewedAt).thenComparingLong(r -> r.id));
            int removed = 0;
            for (Row r : mine) {
                if (removed >= limit) {
                    break;
                }
                rows.remove(r);
                removed++;
            }
            return removed;
        }

        @Override
        public int countByUser(long userId) {
            return (int) rows.stream().filter(r -> r.userId == userId).count();
        }

        @Override
        public Integer selectHistoryEnabled(long userId) {
            return historyEnabled;
        }

        @Override
        public ProductRef selectProduct(long id) {
            if (id != PRODUCT_OK) {
                return null;
            }
            ProductRef ref = new ProductRef();
            ref.setId(id);
            ref.setStatus("on_sale");
            ref.setDeletedAt(deletedProductId != null && deletedProductId == id
                    ? LocalDateTime.now() : null);
            return ref;
        }

        /**
         * 列表方法：本测试只覆盖写入路径，列表返回空即可。
         * 这里实现而不是抛异常，是为了让"读写共用同一个 mapper 接口"的编译期约束继续成立。
         */
        @Override
        public java.util.List<HistoryRow> selectByUser(long userId, int limit) {
            return java.util.List.of();
        }
    }
}
