package com.zhichi.zhichibackend.module.trace.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 商品溯源视图。
 *
 * <p>注意：证书信息（certificate）在库中为空时，表示「尚未出具」，
 * 前端应展示「待出具」，不得由服务端编造证书编号或检测机构。
 */
@Data
public class TraceVO {

    /** 溯源码，一物一码 */
    private String traceCode;
    /** active 有效 / revoked 已撤销 */
    private String status;
    private String summary;

    private Long productId;
    private String productNo;
    private String title;
    private String cover;

    private Shop shop;
    private Craft craft;
    private Origin origin;

    /** 材质四要素 */
    private Material material;
    /** 规格明细 */
    private Map<String, String> spec;

    private String batchNo;
    private String kilnNo;
    private String firedAt;

    private Certificate certificate;

    private List<Node> nodes;

    @Data
    public static class Shop {
        private String sid;
        private String shopName;
        private String artisan;
        private String level;
        private String levelText;
        private String city;
        private String cert;
    }

    @Data
    public static class Craft {
        private String code;
        private String name;
        private String sub;
        /** 该工艺的鉴定标准说明 */
        private String check;
    }

    @Data
    public static class Origin {
        private String code;
        private String name;
    }

    @Data
    public static class Material {
        private String body;
        private String firing;
        private String surface;
        private String pigment;
    }

    @Data
    public static class Certificate {
        private String no;
        private String issuer;
        private String reportUrl;
        /** pending 待出具 / issued 已出具 / void 作废 */
        private String status;
        private String statusText;
    }

    @Data
    public static class Node {
        /** material 选料 / shape 成型 / paint 装饰 / glaze 施釉 / fire 烧成 / qc 验收 / cert 出证 */
        private String type;
        private String name;
        private String description;
        private String operator;
        /** yyyy-MM-dd HH:mm，未知为空串 */
        private String occurredAt;
        private String media;
    }
}
