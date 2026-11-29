package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.admin.dto.ApplicationAuditQuery;
import com.zhichi.zhichibackend.module.admin.vo.AdminShopApplicationVO;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper;
import com.zhichi.zhichibackend.module.shopapplication.mapper.ShopApplicationMapper.AdminApplicationRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link ShopApplicationQueryService} 单测（P3 · 店铺与匠人审核 / L2）。
 *
 * <p>只读队列看似"查一下就行"，实际有四条不能破的边界：
 * <ol>
 *   <li><b>默认只给待办</b>：审核台默认 pending，否则审核员第一眼看到的是已完成单；</li>
 *   <li><b>状态白名单</b>：非法状态必须 400，不能拼进 SQL；</li>
 *   <li><b>空队列不打分页查询</b>：total=0 直接返回，避免无谓的 LIMIT 查询；</li>
 *   <li><b>手机号只出掩码</b>：审核台不是明文出口，解密失败也只能给空串。</li>
 * </ol>
 */
class ShopApplicationQueryServiceTest {

    private StubMapper mapper;
    private ShopApplicationQueryService service;

    @BeforeEach
    void setUp() {
        mapper = new StubMapper();
        // cipher 传 null：本类只验证"不泄露"，掩码本身由 PhoneNormalizer 单测与实机巡检覆盖
        service = new ShopApplicationQueryService(mapper, null);
    }

    @Test
    @DisplayName("缺省查询：只看 pending，按 offset/limit 下推分页")
    void defaultQueryOnlyPending() {
        mapper.total = 3;
        mapper.rows = List.of(row("SQ-1", "pending"));

        PageResult<AdminShopApplicationVO> page = service.list(new ApplicationAuditQuery());

        assertThat(page.getTotal()).isEqualTo(3);
        assertThat(page.getList()).hasSize(1);
        assertThat(mapper.lastStatus).isEqualTo("pending");
        assertThat(mapper.lastOffset).isZero();
        assertThat(mapper.lastLimit).isEqualTo(20);
    }

    @Test
    @DisplayName("全部状态：status=null 时不过滤，SQL 收到 null")
    void nullStatusMeansAll() {
        mapper.total = 1;
        mapper.rows = List.of(row("SQ-2", "approved"));
        ApplicationAuditQuery query = new ApplicationAuditQuery();
        query.setStatus(null);

        service.list(query);

        assertThat(mapper.lastStatus).isNull();
    }

    @Test
    @DisplayName("非法状态：400/40001，且不查库")
    void illegalStatusRejectedWithoutQuery() {
        ApplicationAuditQuery query = new ApplicationAuditQuery();
        query.setStatus("deleted");

        BizException e = assertThrows(BizException.class, () -> service.list(query));

        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PARAM);
        assertThat(mapper.countCalls).isZero();
        assertThat(mapper.selectCalls).isZero();
    }

    @Test
    @DisplayName("空队列：total=0 时不执行分页查询")
    void emptyQueueSkipsPageQuery() {
        mapper.total = 0;

        PageResult<AdminShopApplicationVO> page = service.list(new ApplicationAuditQuery());

        assertThat(page.getTotal()).isZero();
        assertThat(page.getList()).isEmpty();
        assertThat(mapper.countCalls).isEqualTo(1);
        assertThat(mapper.selectCalls).isZero();
    }

    @Test
    @DisplayName("分页夹取：page<1 归一到 1，page_size 夹在 1–100")
    void pageNormalized() {
        ApplicationAuditQuery query = new ApplicationAuditQuery();
        query.setPage(0);
        query.setPageSize(1000);
        mapper.total = 0;

        PageResult<AdminShopApplicationVO> page = service.list(query);

        assertThat(page.getPage()).isEqualTo(1);
        assertThat(page.getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("PII：手机号字段只出空串（无密钥时不解密、不回退明文/密文）")
    void phoneNeverLeaks() {
        mapper.total = 1;
        AdminApplicationRow r = row("SQ-3", "pending");
        r.setContactPhone(new byte[]{1, 2, 3});
        mapper.rows = List.of(r);

        AdminShopApplicationVO vo = service.list(new ApplicationAuditQuery()).getList().get(0);

        assertThat(vo.getContactPhone()).isEmpty();
        assertThat(vo.getApplicantUserNo()).isEqualTo("U100001");
        assertThat(vo.getApplicantNickname()).isEqualTo("申请人");
    }

    /* ============================================================ */

    private static AdminApplicationRow row(String applyNo, String status) {
        AdminApplicationRow r = new AdminApplicationRow();
        r.setId(1L);
        r.setApplyNo(applyNo);
        r.setApplicantUserId(117L);
        r.setApplicantUserNo("U100001");
        r.setApplicantNickname("申请人");
        r.setApplicantStatus("active");
        r.setEntityType("personal");
        r.setShopName("测试店");
        r.setContactName("张三");
        r.setStatus(status);
        r.setSubmittedAt(LocalDateTime.now());
        r.setReviewNote("");
        return r;
    }

    /** 只实现本类用到的两个查询，其余按"不该被调用"处理。 */
    private static class StubMapper implements ShopApplicationMapper {

        long total;
        List<AdminApplicationRow> rows = new ArrayList<>();
        String lastStatus;
        int lastOffset = -1;
        int lastLimit = -1;
        int countCalls;
        int selectCalls;

        @Override
        public long countForAudit(String status, String keyword) {
            countCalls++;
            lastStatus = status;
            return total;
        }

        @Override
        public List<AdminApplicationRow> selectForAudit(String status, String keyword, int offset, int limit) {
            selectCalls++;
            lastStatus = status;
            lastOffset = offset;
            lastLimit = limit;
            return rows;
        }

        @Override
        public Long lockUserRow(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int countPending(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ShopApplicationRow selectByApplyNo(String applyNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ShopApplicationRow selectForUpdate(String applyNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int markDecided(String applyNo, String status, long reviewerUserId, String note) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int withdraw(String applyNo, long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int insert(ShopApplicationRow row) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ShopApplicationRow> selectMine(long userId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String selectSequence() {
            throw new UnsupportedOperationException();
        }
    }
}
