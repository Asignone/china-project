package com.zhichi.zhichibackend.module.admin.dto;

import com.zhichi.zhichibackend.common.exception.BizException;

import java.util.Set;

/** 后台平台资金流水查询（account_type / direction / source_type 均按库值白名单）。 */
public class AdminLedgerQuery extends AdminPageQuery {

    private static final Set<String> ACCOUNT_TYPES = Set.of("platform", "shop", "ad");
    private static final Set<String> DIRECTIONS = Set.of("in", "out");
    private static final Set<String> SOURCE_TYPES = Set.of("order", "refund", "settlement", "ad", "cert");

    private String accountType;
    private String direction;
    private String sourceType;

    public String getAccountType() {
        return accountType;
    }

    public void setAccountType(String accountType) {
        this.accountType = check(accountType, ACCOUNT_TYPES, "account_type");
    }

    public String getDirection() {
        return direction;
    }

    public void setDirection(String direction) {
        this.direction = check(direction, DIRECTIONS, "direction");
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = check(sourceType, SOURCE_TYPES, "source_type");
    }

    private static String check(String value, Set<String> allowed, String field) {
        String normalized = blankToNull(value);
        if (normalized != null && !allowed.contains(normalized)) {
            throw BizException.invalidParam("不支持的 " + field + "：" + normalized);
        }
        return normalized;
    }
}
