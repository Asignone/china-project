package com.zhichi.zhichibackend.module.shop.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/**
 * 店铺查询（读模型）。店铺 = shop + 店主账号 + 产区 + 作品聚合。
 */
@Mapper
public interface ShopMapper {

    /**
     * 店铺列表。
     *
     * @param artisan 匠人姓名（兼容旧契约 /shops?artisan=xxx，内部按店主昵称/店铺名匹配）
     */
    List<ShopRow> selectList(@Param("artisan") String artisan);

    ShopRow selectByNo(@Param("shopNo") String shopNo);

    ShopRow selectById(@Param("id") Long id);

    List<MediaRow> selectMedia(@Param("shopIds") List<Long> shopIds);

    /**
     * 按"已确定的 shopId"取匠人端店铺详情（Batch 1 / T0-3）。
     *
     * <p>与 {@link #selectById(Long)} 的区别：本查询<b>再次绑定 userId</b>，要求调用者仍是该店有效成员，
     * 且店铺 active 未软删。因此即使 shopId 被篡改，也拿不到别人的店（双重校验）。
     *
     * <p>shopId 必须由 {@code ShopGuard.findMyShopId()} 解析得到，<b>不得</b>用 {@code LIMIT 1} 反查。
     *
     * @return 不是成员 / 店铺不可用时返回 null
     */
    MyShopRow selectByIdForMember(@Param("shopId") long shopId, @Param("userId") long userId);

    /**
     * 当前用户的全部有效店铺（P1 / U-10 一人多店）。
     *
     * <p>一次查完，避免"先查 id 再逐店查详情"的 N+1；顺序固定 {@code shop_id ASC}，
     * 仅用于输出稳定，<b>不代表</b>前端可以取第一条当"当前店铺"（当前店铺由用户选择）。
     */
    List<MyShopRow> selectMyShops(@Param("userId") long userId);

    /**
     * 建店（T0-5 审批通过）：先用临时号插入，拿回自增 id 后同事务内回填正式号。
     *
     * <p>为何两步：正式号 {@code S + LPAD(id,6,'0')} 依赖自增 id，而 id 要插入后才有；
     * {@code shop_no} 又是 NOT NULL 无默认值，故先填临时号（≤32 字符），回填后再正式。
     *
     * @return 受影响行数；主键回填到 {@code row.id}
     */
    int insertWithNo(ShopInsertRow row);

    /** 回填正式 shop_no（T0-5）：{@code UPDATE shop SET shop_no=? WHERE id=?}。 */
    int updateShopNo(@Param("id") long id, @Param("shopNo") String shopNo);

    /**
     * 该用户名下<b>未软删</b>的店铺数（P3 · 匠人撤销前的安全前置）。
     *
     * <p>撤销 artisan 角色会让"我的店铺"整片 403，但店铺数据仍在——因此撤销前必须先看清
     * 他还有几家店。本方法只计数，不返回店铺内容。
     */
    int countOwnedShops(@Param("userId") long userId);

    /** 建店入参（T0-5）。 */
    @Data
    class ShopInsertRow {
        private Long id;
        private String shopNo;
        private String name;
        private String entityType;
        private String intro;
        private Long ownerUserId;
        private String status;
        private Boolean isTest;
        private String levelCode;
        private String city;
    }

    /** 匠人端"我的店"读模型：只含管理所需字段，不含 C 端展示用的聚合字段。 */
    @Data
    class MyShopRow {
        private Long id;
        private String shopNo;
        private String name;
        private String status;
        private String levelCode;
        private String city;
        private String intro;
        private String memberRole;
    }

    @Data
    class ShopRow {
        private Long id;
        private String shopNo;
        private String name;
        private String intro;
        private String status;
        private String levelCode;
        private String city;
        private String regionCode;
        private String regionName;
        private Integer foundedYear;
        private Integer yearsInBusiness;
        private BigDecimal goodRate;
        private Integer fansCount;
        private String artisanName;
        private String avatarUrl;
        private String coverUrl;
        private String tagNames;
        private String hueFrom;
        private String hueTo;
        private Integer worksCount;
    }

    @Data
    class MediaRow {
        private Long shopId;
        private String mediaType;
        private String objectKey;
        private String posterKey;
        private Integer durationSeconds;
        private Integer sortNo;
    }
}
