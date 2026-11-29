package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Set;

/** 后台关键词竞价列表查询（status 白名单与 {@code keyword_bid.status} 一致）。 */
public class AdminBidQuery extends AdminPageQuery {

    private static final Set<String> STATUSES = Set.of("enabled", "disabled");

    private String status;
    private String keyword;
    private Long shopId;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw BizException.invalidParam("不支持的关键词状态：" + normalized);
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
