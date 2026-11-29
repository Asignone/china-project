package com.zhichi.zhichibackend.module.admin.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 店铺资质文件（P3 · 店铺与匠人审核）。
 *
 * <p>{@code documentUrl} 由 {@code MediaUrlResolver} 解析 {@code object_key} 得到：
 * 历史外链原样返回，站内相对 key 拼成可访问地址，脏数据返回空串（不回显内部路径）。
 *
 * <p>{@code expiringSoon} 按"有效期在 90 天内"判定，仅用于审核台排序/高亮，
 * 不改变任何审核结论——过期与否由审核人决定是否驳回。
 */
@Data
public class AdminQualificationVO {

    private Long id;
    private Long shopId;
    /** license / artisan_cert / trademark / other */
    private String documentType;
    private String documentTypeText;
    private String objectKey;
    private String documentUrl;
    private String documentNo;
    private LocalDate validUntil;
    /** 有效期已过（validUntil < 今天）；长期有效为 false */
    private Boolean expired;
    /** 90 天内到期；长期有效为 false */
    private Boolean expiringSoon;
    /** pending / passed / rejected */
    private String reviewStatus;
    private String reviewStatusText;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime createdAt;
}
