package com.zhichi.zhichibackend.module.shop.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 店铺归属查询（T0-1）—— 归属判定的<b>唯一</b>数据来源。
 *
 * <p>与 {@link ShopMapper} 的分工：
 * <ul>
 *   <li>{@code ShopMapper}：对外展示用的店铺读模型（含店主昵称、产区、作品聚合、media）；</li>
 *   <li>{@code ShopMemberMapper}：只回答"这个人对这家店是什么关系""这个人有哪几家店"；</li>
 * </ul>
 * 两者不共用 SQL，避免展示字段变更牵连权限判定。
 *
 * <p><b>禁止在本接口出现 {@code LIMIT 1}</b>：一人多店时 {@code LIMIT 1} 会让"取到哪家店"由执行计划决定，
 * 同一账号两次调用可能得到不同店铺，且把数据问题藏起来。多店必须由 Java 侧显式判定为异常。
 */
@Mapper
public interface ShopMemberMapper {

    /**
     * 当前用户全部<b>有效</b>店铺 id：成员 active + 店铺 active + 店铺未软删。
     *
     * <p>确定性排序（{@code ORDER BY shop_id ASC}）只为让结果可复现，<b>不代表</b>取第一条作为"我的店"。
     *
     * @return 可能为空集合（未开店是合法状态），不返回 null
     */
    List<Long> selectShopIdsByUserId(@Param("userId") long userId);

    /**
     * 单店成员关系（含店铺状态），用于判定 owner / member。
     *
     * @return 不存在关系时返回 null
     */
    MemberRow selectMembership(@Param("shopId") long shopId, @Param("userId") long userId);

    /**
     * 作品所属店铺（作品未软删、店铺未软删）。
     *
     * @return 作品不存在或已软删时返回 null
     */
    Long selectProductShopId(@Param("productId") long productId);

    /**
     * 插入店主关系（T0-5 审批通过）：shop_id + user_id + role=owner + status=active。
     *
     * <p>由 {@code uk_shop_user(shop_id,user_id)} 兜底，重复插入会报唯一冲突（上层保证不重复）。
     */
    int insertOwner(@Param("shopId") long shopId, @Param("userId") long userId);

    /** 成员关系 + 店铺状态，供 {@code ShopGuard} 一次性判定，避免两次往返。 */
    @Data
    class MemberRow {
        /** owner / staff / customer_service */
        private String memberRole;
        /** active / removed */
        private String memberStatus;
        /** pending / active / suspended / closed */
        private String shopStatus;
        /** 店铺软删除时间，非空即视为不存在 */
        private LocalDateTime shopDeletedAt;
    }
}
