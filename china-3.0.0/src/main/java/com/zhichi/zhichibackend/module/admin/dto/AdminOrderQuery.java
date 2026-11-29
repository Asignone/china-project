package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.order.OrderStatuses;

/**
 * 后台订单列表查询。
 *
 * <p>{@code status} 只接受 {@link OrderStatuses#ALL} 里的 7 个库值，别名（{@code done}/{@code afterSale}）
 * 一律 400 —— 与 C 端列表同一口径，不替前端做映射。
 *
 * <p>{@code riskOnly} 是"只看有未解除风控标签的单"，不是"看所有历史打过标的单"：
 * 后者对运营没有意义（打完标就永远在列表里），历史标签在订单详情里可见。
 */
public class AdminOrderQuery extends AdminPageQuery {

    private String status;
    private String keyword;
    private Long shopId;
    private boolean riskOnly;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !OrderStatuses.isKnown(normalized)) {
            throw BizException.invalidParam("不支持的订单状态：" + normalized);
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

    public boolean isRiskOnly() {
        return riskOnly;
    }

    public void setRiskOnly(boolean riskOnly) {
        this.riskOnly = riskOnly;
    }
}
