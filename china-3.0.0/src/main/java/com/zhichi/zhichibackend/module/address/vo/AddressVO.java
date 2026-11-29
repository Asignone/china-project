package com.zhichi.zhichibackend.module.address.vo;

import lombok.Data;

/**
 * 收货地址视图。
 *
 * <p>字段名对齐小程序 {@code pages/address}、{@code pages/checkout} 的既有形状：
 * {@code id / name / phone / province / city / district / detail / isDefault}。
 *
 * <p>{@code phone} 是**本人地址**的完整号码（解密后返回）：地址簿本身就是给本人核对与
 * 下单使用的，掩码会让用户无法确认填错没有。它只在本人的接口返回中出现，
 * 归属由服务层按当前身份限定；他人的地址在 SQL 层就取不到，因此不存在"越权看到完整号码"。
 *
 * <p>{@code id} 用字符串：与本地演示数据的历史形状一致（原为 {@code 'addr...'}），
 * 页面里 {@code data-id} 的严格相等比较不会因数字/字符串差异失效。
 */
@Data
public class AddressVO {

    private String id;
    private String name;
    private String phone;
    private String province;
    private String city;
    private String district;
    private String detail;
    private Boolean isDefault;

    /** 创建时间 yyyy-MM-dd HH:mm，列表排序说明用 */
    private String createdAt;
}
