package com.zhichi.zhichibackend.module.shopapplication.dto;

import java.util.Map;

/**
 * 入驻申请提交入参（T0-3 最小集）。
 *
 * <p><b>字段命名兼容两种写法</b>：小程序 {@code pages/apply/apply.js} 实际提交的是 camelCase
 * （{@code shopName / contact / phone / entityType / intro / licenseNo}），而施工单里用下划线描述字段。
 * 该接口此前是 501 占位、无既有契约，因此这里同时接受两种命名，<b>响应统一 camelCase</b>。
 * 不引入第三套命名，也不做大小写模糊匹配。
 *
 * <p><b>不接受的字段</b>：{@code status / reviewer / decided_at / apply_no / applicant_user_id / submitted_at}——
 * 这些只能由服务端决定。DTO 里根本没有这些字段，所以请求体里带了也不会生效（不是"过滤"，是结构上不存在）。
 *
 * <p>本类只承载"搬参数"，不含校验逻辑；校验在 Service，便于单测直接构造。
 */
public record ShopApplicationSubmitRequest(
        String shopName,
        String contactName,
        String phone,
        String entityType,
        String licenseNo,
        String intro
) {

    private static final String PERSONAL = "personal";
    private static final String COMPANY = "company";

    /** 请求体为空时返回全 null 的对象，由 Service 统一报"必填缺失"，避免 NPE 变成 500。 */
    public static ShopApplicationSubmitRequest from(Map<String, Object> body) {
        if (body == null) {
            return new ShopApplicationSubmitRequest(null, null, null, null, null, null);
        }
        return new ShopApplicationSubmitRequest(
                pick(body, "shopName", "shop_name"),
                pick(body, "contact", "contactName", "contact_name"),
                pick(body, "phone", "contactPhone", "contact_phone"),
                pick(body, "entityType", "entity_type"),
                pick(body, "licenseNo", "license_no"),
                pick(body, "intro")
        );
    }

    /** 实体类型缺省为 personal；非法值原样返回，由 Service 报 40001。 */
    public String entityTypeOrDefault() {
        return entityType == null || entityType.isBlank() ? PERSONAL : entityType.trim();
    }

    public static boolean isKnownEntityType(String value) {
        return PERSONAL.equals(value) || COMPANY.equals(value);
    }

    private static String pick(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            Object value = body.get(key);
            if (value != null) {
                String text = String.valueOf(value).trim();
                return text.isEmpty() ? null : text;
            }
        }
        return null;
    }
}
