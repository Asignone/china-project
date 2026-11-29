package com.zhichi.zhichibackend.module.address.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.config.TestGuards;
import com.zhichi.zhichibackend.module.address.dto.AddressInput;
import com.zhichi.zhichibackend.module.address.mapper.AddressMapper;
import com.zhichi.zhichibackend.module.address.vo.AddressVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 地址服务的业务规则（B 线）。
 *
 * <p>不启动 Spring、不连库：用内存版 {@link AddressMapper} 复现 SQL 的归属与软删语义，
 * 手机号加密走**真实** {@link PhoneCipher}（密钥来自 {@link TestGuards} 的测试向量），
 * 因此"密文落库、明文回读"这条链路是真的被验证了，而不是打桩打掉的。
 *
 * <p>重点覆盖三条容易写错的规则：
 * <ol>
 *   <li>默认地址恒唯一（首个自动默认 / 显式设置 / 删除后补位）；</li>
 *   <li>别人的地址 id 一律 404（不是 403），且不影响本人数据；</li>
 *   <li>PATCH 的 {@code isDefault=false} 不能把唯一默认取消掉。</li>
 * </ol>
 */
class AddressServiceTest {

    private static final long USER_A = 901L;
    private static final long USER_B = 902L;

    private FakeAddressMapper mapper;
    private AddressService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeAddressMapper();
        service = new AddressService(mapper, new PhoneCipher(TestGuards.guard(TestGuards.auth())));
    }

    private static AddressInput input(Map<String, Object> body) {
        return AddressInput.from(body);
    }

    private static Map<String, Object> body(String name, String phone, String detail) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("phone", phone);
        m.put("province", "江西省");
        m.put("city", "景德镇市");
        m.put("district", "珠山区");
        m.put("detail", detail);
        return m;
    }

    @Test
    @DisplayName("首个地址自动成为默认，第二个显式默认会把第一个降级")
    void firstIsDefaultAndExplicitDefaultDemotesPrevious() {
        AddressVO first = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));
        assertThat(first.getIsDefault()).isTrue();

        Map<String, Object> second = body("李四", "13900002222", "陶溪川 2 号");
        second.put("isDefault", true);
        AddressVO created = service.create(USER_A, input(second));
        assertThat(created.getIsDefault()).isTrue();

        List<AddressVO> list = service.list(USER_A);
        assertThat(list).hasSize(2);
        assertThat(list.stream().filter(AddressVO::getIsDefault)).hasSize(1);
        assertThat(list.stream().filter(AddressVO::getIsDefault).findFirst().orElseThrow().getId())
                .isEqualTo(created.getId());
    }

    @Test
    @DisplayName("手机号规范化后加密落库、按本人身份明文回读")
    void phoneIsEncryptedButReadableByOwner() {
        AddressVO vo = service.create(USER_A, input(body("张三", "+86 139-0000-1111", "新厂路 1 号")));
        assertThat(vo.getPhone()).isEqualTo("13900001111");

        AddressMapper.AddressRow stored = mapper.rows.get(Long.valueOf(vo.getId()));
        assertThat(stored.getPhoneEncrypted()).isNotNull();
        assertThat(new String(stored.getPhoneEncrypted(), java.nio.charset.StandardCharsets.UTF_8))
                .as("密文里不应出现明文号码")
                .doesNotContain("13900001111");
    }

    @Test
    @DisplayName("PATCH isDefault=false 不会取消当前默认（避免零默认）")
    void cannotUnsetTheOnlyDefault() {
        AddressVO only = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));

        Map<String, Object> patch = new HashMap<>();
        patch.put("name", "张三改");
        patch.put("isDefault", false);
        AddressVO updated = service.update(USER_A, Long.parseLong(only.getId()), input(patch));

        assertThat(updated.getName()).isEqualTo("张三改");
        assertThat(updated.getIsDefault()).isTrue();
        assertThat(service.list(USER_A)).hasSize(1);
        assertThat(service.list(USER_A).get(0).getIsDefault()).isTrue();
    }

    @Test
    @DisplayName("删除默认地址后，剩余最早的一条补位为默认")
    void deleteDefaultPromotesRemaining() {
        AddressVO first = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));
        AddressVO second = service.create(USER_A, input(body("李四", "13900002222", "陶溪川 2 号")));
        assertThat(first.getIsDefault()).isTrue();
        assertThat(second.getIsDefault()).isFalse();

        service.delete(USER_A, Long.parseLong(first.getId()));

        List<AddressVO> list = service.list(USER_A);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).getId()).isEqualTo(second.getId());
        assertThat(list.get(0).getIsDefault()).isTrue();
    }

    @Test
    @DisplayName("设默认幂等：重复设置仍是同一条，不产生第二个默认")
    void setDefaultIsIdempotent() {
        AddressVO first = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));
        AddressVO second = service.create(USER_A, input(body("李四", "13900002222", "陶溪川 2 号")));

        service.setDefault(USER_A, Long.parseLong(second.getId()));
        service.setDefault(USER_A, Long.parseLong(second.getId()));

        List<AddressVO> list = service.list(USER_A);
        assertThat(list.stream().filter(AddressVO::getIsDefault)).hasSize(1);
        assertThat(list.stream().filter(AddressVO::getIsDefault).findFirst().orElseThrow().getId())
                .isEqualTo(second.getId());
        assertThat(list).extracting(AddressVO::getId).contains(first.getId());
    }

    @Test
    @DisplayName("PATCH isDefault=true 把默认切到本条，旧默认同时降级")
    void patchDefaultMovesDefault() {
        AddressVO first = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));
        AddressVO second = service.create(USER_A, input(body("李四", "13900002222", "陶溪川 2 号")));
        assertThat(first.getIsDefault()).isTrue();
        assertThat(second.getIsDefault()).isFalse();

        Map<String, Object> patch = new HashMap<>();
        patch.put("isDefault", true);
        service.update(USER_A, Long.parseLong(second.getId()), input(patch));

        List<AddressVO> list = service.list(USER_A);
        assertThat(list.stream().filter(AddressVO::getIsDefault)).hasSize(1);
        assertThat(list.stream().filter(AddressVO::getIsDefault).findFirst().orElseThrow().getId())
                .isEqualTo(second.getId());
        assertThat(list.stream().filter(a -> a.getId().equals(first.getId())).findFirst().orElseThrow().getIsDefault())
                .isFalse();
    }

    @Test
    @DisplayName("PATCH 只传一个字段时其余字段保持原值")
    void partialPatchKeepsOtherFields() {
        AddressVO created = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));

        Map<String, Object> patch = new HashMap<>();
        patch.put("detail", "新厂路 99 号");
        AddressVO updated = service.update(USER_A, Long.parseLong(created.getId()), input(patch));

        assertThat(updated.getDetail()).isEqualTo("新厂路 99 号");
        assertThat(updated.getName()).isEqualTo("张三");
        assertThat(updated.getPhone()).isEqualTo("13900001111");
        assertThat(updated.getProvince()).isEqualTo("江西省");
        assertThat(updated.getDistrict()).isEqualTo("珠山区");
    }

    @Test
    @DisplayName("别人的地址 id：改 / 删 / 设默认一律 404，且本人数据不变")
    void foreignAddressIsNotReachable() {
        AddressVO mine = service.create(USER_A, input(body("张三", "13900001111", "新厂路 1 号")));
        long id = Long.parseLong(mine.getId());

        Map<String, Object> patch = new HashMap<>();
        patch.put("name", "被B篡改");
        assertThatThrownBy(() -> service.update(USER_B, id, input(patch)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.delete(USER_B, id))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> service.setDefault(USER_B, id))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        assertThat(service.list(USER_B)).isEmpty();
        assertThat(service.list(USER_A)).hasSize(1);
        assertThat(service.list(USER_A).get(0).getName()).isEqualTo("张三");
    }

    @Test
    @DisplayName("请求体带 userId 直接 400（不是忽略）")
    void userIdInBodyIsRejected() {
        Map<String, Object> tampered = body("张三", "13900001111", "新厂路 1 号");
        tampered.put("userId", USER_B);

        assertThatThrownBy(() -> AddressInput.from(tampered))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PARAM);
    }

    @Test
    @DisplayName("新增缺字段 / 手机号非法 / 超上限均拒绝")
    void createValidation() {
        Map<String, Object> noPhone = body("张三", "13900001111", "新厂路 1 号");
        noPhone.remove("phone");
        assertThatThrownBy(() -> service.create(USER_A, input(noPhone)))
                .isInstanceOf(BizException.class);

        Map<String, Object> badPhone = body("张三", "12345", "新厂路 1 号");
        assertThatThrownBy(() -> AddressInput.from(badPhone))
                .isInstanceOf(BizException.class);

        for (int i = 0; i < 20; i++) {
            service.create(USER_A, input(body("第" + i + "条", "13900001111", "路 " + i + " 号")));
        }
        assertThatThrownBy(() -> service.create(USER_A, input(body("第21条", "13900001111", "路 21 号"))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("最多保存 20 条");
    }

    /* ============================================================
     * 内存版 Mapper：复现"带 user_id 条件 + 软删不可见"的 SQL 语义
     * ============================================================ */
    static final class FakeAddressMapper implements AddressMapper {

        final Map<Long, AddressRow> rows = new HashMap<>();
        final Map<Long, LocalDateTime> deletedAt = new HashMap<>();
        private final AtomicLong seq = new AtomicLong(1);
        private int clock = 0;

        private LocalDateTime nextTime() {
            clock += 1;
            return LocalDateTime.of(2026, 11, 13, 10, 0).plusMinutes(clock);
        }

        private boolean visible(AddressRow row) {
            return !deletedAt.containsKey(row.getId());
        }

        @Override
        public List<AddressRow> selectByUser(long userId) {
            List<AddressRow> list = new ArrayList<>();
            for (AddressRow row : rows.values()) {
                if (row.getUserId() == userId && visible(row)) {
                    list.add(row);
                }
            }
            list.sort(Comparator
                    .comparing((AddressRow r) -> Boolean.TRUE.equals(r.getIsDefault()) ? 0 : 1)
                    .thenComparing(AddressRow::getCreatedAt, Comparator.reverseOrder())
                    .thenComparing(AddressRow::getId, Comparator.reverseOrder()));
            return list;
        }

        @Override
        public AddressRow selectOwned(long id, long userId) {
            AddressRow row = rows.get(id);
            if (row == null || row.getUserId() != userId || !visible(row)) {
                return null;
            }
            return row;
        }

        @Override
        public int countByUser(long userId) {
            return selectByUser(userId).size();
        }

        @Override
        public AddressRow selectEarliest(long userId) {
            return selectByUser(userId).stream()
                    .min(Comparator.comparing(AddressRow::getCreatedAt).thenComparing(AddressRow::getId))
                    .orElse(null);
        }

        @Override
        public int insert(AddressRow row) {
            row.setId(seq.getAndIncrement());
            row.setCreatedAt(nextTime());
            row.setUpdatedAt(row.getCreatedAt());
            rows.put(row.getId(), row);
            return 1;
        }

        @Override
        public int updateOwned(AddressRow row) {
            AddressRow current = selectOwned(row.getId(), row.getUserId());
            if (current == null) {
                return 0;
            }
            current.setReceiverName(row.getReceiverName());
            current.setPhoneEncrypted(row.getPhoneEncrypted());
            current.setProvince(row.getProvince());
            current.setCity(row.getCity());
            current.setDistrict(row.getDistrict());
            current.setDetail(row.getDetail());
            current.setIsDefault(row.getIsDefault());
            current.setUpdatedAt(nextTime());
            return 1;
        }

        @Override
        public int clearDefault(long userId, Long exceptId) {
            int affected = 0;
            for (AddressRow row : rows.values()) {
                if (row.getUserId() == userId && visible(row) && Boolean.TRUE.equals(row.getIsDefault())
                        && (exceptId == null || !exceptId.equals(row.getId()))) {
                    row.setIsDefault(false);
                    affected++;
                }
            }
            return affected;
        }

        @Override
        public int markDefault(long id, long userId) {
            AddressRow row = selectOwned(id, userId);
            if (row == null) {
                return 0;
            }
            row.setIsDefault(true);
            return 1;
        }

        @Override
        public int softDelete(long id, long userId) {
            AddressRow row = selectOwned(id, userId);
            if (row == null) {
                return 0;
            }
            row.setIsDefault(false);
            deletedAt.put(id, LocalDateTime.now());
            return 1;
        }
    }
}
