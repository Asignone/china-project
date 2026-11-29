package com.zhichi.zhichibackend.module.media.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 媒体对象元数据（{@code media_object}，V4）。
 *
 * <p>只做四件事：登记、按 key 查、批量查（绑定校验）、软删。
 * <b>没有 list/update 方法</b>：媒体表不是业务读模型，多一个查询入口就等于多一处越权面。
 */
@Mapper
public interface MediaObjectMapper {

    int insert(MediaObjectRow row);

    /** 未删除的单个对象；不存在返回 null。 */
    MediaObjectRow selectByKey(@Param("objectKey") String objectKey);

    /** 批量取未删除对象（绑定校验用，避免 N 次往返）。 */
    List<MediaObjectRow> selectByKeys(@Param("keys") Collection<String> keys);

    /** 软删（文件本体由存储层删除；元数据保留以便审计"曾经上传过"）。 */
    int softDelete(@Param("id") long id, @Param("at") LocalDateTime at);

    @Data
    class MediaObjectRow {
        private Long id;
        private String objectKey;
        private Long ownerUserId;
        private String scope;
        private Long shopId;
        private String contentType;
        private Long sizeBytes;
        private String originalName;
        private String storage;
        private LocalDateTime createdAt;
        private LocalDateTime deletedAt;
    }
}
