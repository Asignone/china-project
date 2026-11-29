package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Set;

/**
 * 后台售后列表查询。
 *
 * <p>{@code type} 与 {@code status} 都按库值白名单校验（见 {@code AftersaleService} 的类型/状态字典），
 * 传别名或空串以外的东西一律 400：后台筛选条件写错时应当立刻报错，而不是静默返回全量。
 */
public class AdminAftersaleQuery extends AdminPageQuery {

    private static final Set<String> TYPES = Set.of("refundOnly", "returnRefund", "exchange");
    private static final Set<String> STATUSES = Set.of(
            "pending", "agreed", "inspecting", "refunding", "done", "rejected", "closed");

    private String status;
    private String type;
    private String keyword;
    private Long shopId;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw BizException.invalidParam("不支持的售后状态：" + normalized);
        }
        this.status = normalized;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        String normalized = blankToNull(type);
        if (normalized != null && !TYPES.contains(normalized)) {
            throw BizException.invalidParam(
                    "type 必须是 refundOnly / returnRefund / exchange");
        }
        this.type = normalized;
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
