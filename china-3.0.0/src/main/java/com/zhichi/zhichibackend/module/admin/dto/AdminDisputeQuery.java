package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Set;

/**
 * 后台争议仲裁列表查询。
 *
 * <p>状态码取自 {@code dispute_case.status} 的既定取值（reviewing / resolved / closed），
 * 表里没有第四个值，因此不做"猜一个"的兜底。
 */
public class AdminDisputeQuery extends AdminPageQuery {

    private static final Set<String> STATUSES = Set.of("reviewing", "resolved", "closed");

    private String status;
    private String keyword;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        String normalized = blankToNull(status);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw BizException.invalidParam("不支持的争议状态：" + normalized);
        }
        this.status = normalized;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = blankToNull(keyword);
    }
}
