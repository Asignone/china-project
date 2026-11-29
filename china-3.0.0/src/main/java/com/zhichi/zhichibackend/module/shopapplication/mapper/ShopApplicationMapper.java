package com.zhichi.zhichibackend.module.shopapplication.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 入驻申请数据访问（T0-3）。
 *
 * <p>SQL 全部在 {@code resources/mapper/ShopApplicationMapper.xml}，动态条件不进注解（项目既定约定）。
 */
@Mapper
public interface ShopApplicationMapper {

    /**
     * 锁用户主键行，用于串行化"同一用户的并发提交"。
     *
     * <p>为什么锁 {@code user_account} 而不是 {@code shop_application}：要防的是"两条 pending 都不存在时
     * 同时插入"，锁一条还不存在的记录不可靠；用户主键行必然存在。
     *
     * @return 用户 id；账号不存在时返回 null（调用方按 401 处理）
     */
    Long lockUserRow(@Param("userId") long userId);

    /** 该用户当前的 pending 申请数（0 或 1；理想状态下恒 ≤1）。 */
    int countPending(@Param("userId") long userId);

    /** 按 apply_no 取一条（T0-4：撤回前定位，含密文手机号）。 */
    ShopApplicationRow selectByApplyNo(@Param("applyNo") String applyNo);

    /**
     * 锁申请行（T0-5 审批，防并发重复审批 → D-06）。
     *
     * <p>{@code SELECT ... FOR UPDATE} 串行化对同一申请的两个管理员审批，
     * 第二个进入后看到的状态已非 pending，从而只决策一次。
     *
     * @return 申请行；不存在返回 null
     */
    ShopApplicationRow selectForUpdate(@Param("applyNo") String applyNo);

    /**
     * 标记已决策（T0-5）。审批通过/驳回统一走这里，状态与审批人、意见一并落库。
     *
     * <p>带状态谓词 {@code AND status='pending'}：即使上层漏判，SQL 层也保证不重复决策。
     *
     * @return 受影响行数；0 表示已被并发决策（调用方据此报 400）
     */
    int markDecided(@Param("applyNo") String applyNo,
                    @Param("status") String status,
                    @Param("reviewerUserId") long reviewerUserId,
                    @Param("note") String note);

    /**
     * 撤回：仅本人 + 仅 pending 时置为 withdrawn（带状态谓词，防并发/越权）。
     *
     * @return 受影响行数；0 表示已被并发撤回 / 已审批 / 非本人（调用方据此报 409/404）
     */
    int withdraw(@Param("applyNo") String applyNo, @Param("userId") long userId);

    /** 插入申请；主键回填到 {@code row.id}。 */
    int insert(ShopApplicationRow row);

    /** 我的申请，按提交时间倒序（最新在前）。 */
    List<ShopApplicationRow> selectMine(@Param("userId") long userId);

    /**
     * 审核台队列总数（P3 · 店铺与匠人审核）。
     *
     * @param status  pending / approved / rejected / withdrawn；null = 全部
     * @param keyword 申请单号 / 店铺名 / 联系人 模糊匹配；null = 不过滤
     */
    long countForAudit(@Param("status") String status, @Param("keyword") String keyword);

    /**
     * 审核台队列分页（P3）。
     *
     * <p>比 {@link #selectMine(long)} 多 JOIN {@code user_account}，因为审核员必须知道
     * "这条申请是谁提交的"；但<b>不 JOIN {@code user_identity}</b>——手机号只在密文列里，
     * 解密与掩码在服务层做，SQL 不参与 PII 处理。
     *
     * <p>排序：{@code status=pending} 时按提交时间<b>正序</b>（先来先审，避免老申请饿死）；
     * 其余状态按倒序（最近处理的在前）。
     */
    List<AdminApplicationRow> selectForAudit(@Param("status") String status,
                                             @Param("keyword") String keyword,
                                             @Param("offset") int offset,
                                             @Param("limit") int limit);

    /**
     * 取一个数据库侧的唯一序列值，用于拼 {@code apply_no}。
     *
     * <p>为什么不用自增 id：施工单明确禁止（会暴露业务量、且 id 是内部主键，不应外泄）。
     * 为什么不新建序列表：本阶段不允许 DDL，故使用 MySQL 的 {@code UUID_SHORT()}
     * （8 字节、按实例单调递增、全局唯一），拼接后为 {@code SQ} + 20 位数字 = 22 字符，
     * 满足 {@code VARCHAR(32)} 与唯一索引。生成规则集中在 {@code ApplyNoGenerator} 一处，
     * T0-4 若要求"可读日序列"，只需替换该方法，不触碰调用方。
     */
    String selectSequence();

    /** 行模型：与表结构一一对应，不做展示裁剪（裁剪在 VO）。 */
    @Data
    class ShopApplicationRow {
        private Long id;
        private String applyNo;
        private Long applicantUserId;
        private String entityType;
        private String shopName;
        private String contactName;
        /** 密文（VARBINARY），永不落明文、不出网关。 */
        private byte[] contactPhone;
        private String licenseNo;
        private String intro;
        private String status;
        private LocalDateTime submittedAt;
        private LocalDateTime decidedAt;
        private String reviewNote;
    }

    /**
     * 审核台行模型：申请本体 + 申请人最小信息（编号/昵称/账号状态）。
     *
     * <p>不继承 {@link ShopApplicationRow}：审核台的字段是"给平台看的"，与"给我自己看的"
     * 是两种形状，混用会让后续任一端加字段时被迫污染另一端。
     */
    @Data
    class AdminApplicationRow {
        private Long id;
        private String applyNo;
        private Long applicantUserId;
        private String applicantUserNo;
        private String applicantNickname;
        /** 申请人的账号状态：active / disabled / deleted（审核员据此判断是否还有意义） */
        private String applicantStatus;
        private String entityType;
        private String shopName;
        private String contactName;
        /** 密文（VARBINARY），服务层解密后只出掩码 */
        private byte[] contactPhone;
        private String licenseNo;
        private String intro;
        private String status;
        private LocalDateTime submittedAt;
        private LocalDateTime decidedAt;
        private String reviewNote;
        private Long reviewerUserId;
    }
}
