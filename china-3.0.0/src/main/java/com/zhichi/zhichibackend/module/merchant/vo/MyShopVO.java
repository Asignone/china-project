package com.zhichi.zhichibackend.module.merchant.vo;

import com.zhichi.zhichibackend.module.shop.mapper.ShopMapper;
import lombok.Data;

/**
 * 匠人端"我的店"（Batch 1 / T0-3）。
 *
 * <p>只含店铺管理所需字段，<b>不复用</b> C 端 {@code ShopVO}：
 * 后者带粉丝数、作品数、标签、渐变色等展示聚合，管理端用不到，还会让每次读我的店都跑一堆子查询。
 *
 * <p>{@code memberRole} 是前端要显示"店主 / 员工"的依据；{@code status} 用于前端区分
 * 正常 / 暂停 / 关闭（本接口只返回 active 的店，故实际恒为 active，保留字段是为了契约稳定）。
 */
@Data
public class MyShopVO {

    /** 对外店铺编号（路由与展示用）。 */
    private String sid;
    private Long id;
    private String shopName;
    private String status;
    private String levelCode;
    private String city;
    private String intro;
    /** owner / staff / customer_service */
    private String memberRole;

    public static MyShopVO from(ShopMapper.MyShopRow row) {
        MyShopVO vo = new MyShopVO();
        vo.setSid(row.getShopNo());
        vo.setId(row.getId());
        vo.setShopName(row.getName() == null ? "" : row.getName());
        vo.setStatus(row.getStatus());
        vo.setLevelCode(row.getLevelCode());
        vo.setCity(row.getCity() == null ? "" : row.getCity());
        vo.setIntro(row.getIntro() == null ? "" : row.getIntro());
        vo.setMemberRole(row.getMemberRole());
        return vo;
    }
}
