package com.zhichi.zhichibackend.module.trace.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 作品溯源查询（读模型）。
 */
@Mapper
public interface TraceMapper {

    /**
     * 按溯源码查询。
     *
     * @param includeTest 是否允许命中测试店铺作品（dev 直访开关），false 时测试数据按不存在处理
     */
    TraceRow selectByCode(@Param("traceCode") String traceCode,
                          @Param("includeTest") boolean includeTest);

    TraceRow selectByProductId(@Param("productId") Long productId,
                               @Param("includeTest") boolean includeTest);

    List<NodeRow> selectNodes(@Param("traceId") Long traceId);

    List<AttrRow> selectAttributes(@Param("productId") Long productId);

    @Data
    class TraceRow {
        private Long id;
        private String traceCode;
        private String status;
        private String batchNo;
        private String kilnNo;
        private LocalDateTime firedAt;
        private String certificateNo;
        private String certificateIssuer;
        private String reportUrl;
        private String certStatus;
        private String summary;

        private Long productId;
        private String productNo;
        private String title;
        private String coverKey;

        private String shopNo;
        private String shopName;
        private String levelCode;
        private String city;
        private String artisanName;

        private String craftCode;
        private String craftName;
        private String craftCheck;
        private String craftSubName;

        private String regionCode;
        private String regionName;
    }

    @Data
    class NodeRow {
        private String nodeType;
        private String nodeName;
        private String description;
        private String operator;
        private LocalDateTime occurredAt;
        private String mediaKey;
        private Integer sortNo;
    }

    @Data
    class AttrRow {
        private String attributeGroup;
        private String attributeName;
        private String attributeValue;
    }
}
