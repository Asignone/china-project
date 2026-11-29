package com.zhichi.zhichibackend.module.admin.dto;

import java.util.Map;

/**
 * 资质文件审核入参（P3 · 店铺与匠人审核）。
 *
 * <p>{@code decision} 直接使用库列 {@code shop_qualification_document.review_status} 的取值
 * {@code passed / rejected}，不再引入第二套名字（避免"接口写 approve、库里存 passed"的映射漂移）。
 *
 * <p>驳回必须给 {@code note}：资质被驳回而商家不知道原因，等于把店铺卡死在待审状态。
 */
public record QualificationReviewRequest(String decision, String note) {

    /** 与 {@code review_note VARCHAR(512)} 对齐 */
    public static final int MAX_NOTE = 512;

    public static QualificationReviewRequest from(Map<String, Object> body) {
        if (body == null) {
            return new QualificationReviewRequest(null, null);
        }
        return new QualificationReviewRequest(pick(body, "decision"), pick(body, "note"));
    }

    public boolean isPassed() {
        return "passed".equals(decision);
    }

    public boolean isRejected() {
        return "rejected".equals(decision);
    }

    public boolean isKnown() {
        return isPassed() || isRejected();
    }

    private static String pick(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }
}
