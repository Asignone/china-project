package com.zhichi.zhichibackend.module.auth.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 鉴权专用的账号状态只读查询。
 *
 * <p>只取 {@code status} 与 {@code deleted_at} 两列：鉴权路径上的查询越窄越好，
 * 不 JOIN、不取业务字段，避免把用户资料变更带进 5 分钟缓存。
 */
@Mapper
public interface UserAccountStatusMapper {

    /** 账号不存在时返回 null。 */
    AccountStatusRow selectStatus(@Param("userId") long userId);

    @Data
    class AccountStatusRow {
        /** active / disabled / deleted */
        private String status;
        /** 软删除时间，非空即不可用 */
        private LocalDateTime deletedAt;
    }
}
