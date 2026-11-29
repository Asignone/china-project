package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Set;

/**
 * 后台投放计划列表查询。
 *
 * <p>{@code status} 白名单与 {@code ad_campaign.status} 取值一致（draft / online / paused / offline）。
 * 下架历史计划不删除，因此 {@code offline} 是常态筛选值之一。
 */
public class AdminAdQuery extends AdminPageQuery {

    private static final Set<String> STATUSES = Set.of("draft", "online", "paused", "offline");

    private String positionCode;
    private String status;
    private String keyword;
    private Long shopId;

    public String getPositionCode() {
        return positionCode;
    }

    public void setPositionCode(String positionCode) {
        this.positionCode = blankToNull(positionCode);
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw BizException.invalidParam("不支持的投放状态：" + normalized);
        }
        this.status = normalized;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = blankToNull(keyword);
    }

    public Long getShopId() {
        return shopId;
    }

    public void setShopId(Long shopId) {
        this.shopId = shopId;
    }
}
