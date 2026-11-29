package com.zhichi.zhichibackend.module.trace.service;

import com.zhichi.zhichibackend.common.constant.ShopLevels;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.config.ContentProperties;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import com.zhichi.zhichibackend.module.trace.mapper.TraceMapper;
import com.zhichi.zhichibackend.module.trace.vo.TraceVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 商品溯源查询。
 *
 * <p>溯源数据全部来自 product_trace / product_trace_node 以及作品既有事实字段，
 * 不做任何推断或补造。
 */
@Service
public class TraceService {

    private static final String STATUS_ACTIVE = "active";

    private final TraceMapper traceMapper;
    private final ContentProperties contentProperties;
    private final MediaUrlResolver urlResolver;

    public TraceService(TraceMapper traceMapper, ContentProperties contentProperties,
                        MediaUrlResolver urlResolver) {
        this.traceMapper = traceMapper;
        this.contentProperties = contentProperties;
        this.urlResolver = urlResolver;
    }

    /** 与商品详情同源开关：false 时测试店铺作品按"不存在"处理（方案 §6.4）。 */
    private boolean allowTestDirectAccess() {
        return contentProperties.isAllowTestDirectAccess();
    }

    public TraceVO byProductId(Long productId) {
        TraceMapper.TraceRow row = traceMapper.selectByProductId(productId, allowTestDirectAccess());
        if (row == null) {
            throw BizException.notFound("该作品的溯源信息");
        }
        return assemble(row);
    }

    public TraceVO byCode(String traceCode) {
        String code = traceCode == null ? "" : traceCode.trim();
        if (code.isEmpty()) {
            throw BizException.invalidParam("溯源码不能为空");
        }
        // 溯源码是唯一入口：必须与按 id 查询走同一隔离条件，否则可绕开详情隔离
        TraceMapper.TraceRow row = traceMapper.selectByCode(code, allowTestDirectAccess());
        if (row == null) {
            throw BizException.notFound("溯源码");
        }
        return assemble(row);
    }

    private TraceVO assemble(TraceMapper.TraceRow row) {
        if (!STATUS_ACTIVE.equals(row.getStatus())) {
            throw new BizException(ErrorCode.GONE, "该溯源码已撤销");
        }

        TraceVO vo = new TraceVO();
        vo.setTraceCode(row.getTraceCode());
        vo.setStatus(row.getStatus());
        vo.setSummary(row.getSummary() == null ? "" : row.getSummary());
        vo.setProductId(row.getProductId());
        vo.setProductNo(row.getProductNo());
        vo.setTitle(row.getTitle());
        vo.setCover(urlResolver.toUrl(row.getCoverKey()));
        vo.setBatchNo(row.getBatchNo() == null ? "" : row.getBatchNo());
        vo.setKilnNo(row.getKilnNo() == null ? "" : row.getKilnNo());
        vo.setFiredAt(Dates.minute(row.getFiredAt()));

        TraceVO.Shop shop = new TraceVO.Shop();
        shop.setSid(row.getShopNo());
        shop.setShopName(row.getShopName());
        shop.setArtisan(row.getArtisanName() == null ? "" : row.getArtisanName());
        shop.setLevel(row.getLevelCode());
        shop.setLevelText(ShopLevels.text(row.getLevelCode()));
        shop.setCity(row.getCity() == null ? "" : row.getCity());
        shop.setCert(ShopLevels.cert(row.getLevelCode()));
        vo.setShop(shop);

        TraceVO.Craft craft = new TraceVO.Craft();
        craft.setCode(row.getCraftCode());
        craft.setName(row.getCraftName() == null ? "" : row.getCraftName());
        craft.setSub(row.getCraftSubName() == null ? "" : row.getCraftSubName());
        craft.setCheck(row.getCraftCheck() == null ? "" : row.getCraftCheck());
        vo.setCraft(craft);

        TraceVO.Origin origin = new TraceVO.Origin();
        origin.setCode(row.getRegionCode() == null ? "" : row.getRegionCode());
        origin.setName(row.getRegionName() == null ? "" : row.getRegionName());
        vo.setOrigin(origin);

        fillAttributes(vo, row.getProductId());

        TraceVO.Certificate cert = new TraceVO.Certificate();
        cert.setNo(row.getCertificateNo() == null ? "" : row.getCertificateNo());
        cert.setIssuer(row.getCertificateIssuer() == null ? "" : row.getCertificateIssuer());
        cert.setReportUrl(row.getReportUrl() == null ? "" : row.getReportUrl());
        cert.setStatus(row.getCertStatus());
        cert.setStatusText(certStatusText(row.getCertStatus()));
        vo.setCertificate(cert);

        List<TraceVO.Node> nodes = new ArrayList<>();
        for (TraceMapper.NodeRow n : traceMapper.selectNodes(row.getId())) {
            TraceVO.Node node = new TraceVO.Node();
            node.setType(n.getNodeType());
            node.setName(n.getNodeName());
            node.setDescription(n.getDescription() == null ? "" : n.getDescription());
            node.setOperator(n.getOperator() == null ? "" : n.getOperator());
            node.setOccurredAt(Dates.minute(n.getOccurredAt()));
            node.setMedia(n.getMediaKey() == null ? "" : n.getMediaKey());
            nodes.add(node);
        }
        vo.setNodes(nodes);
        return vo;
    }

    private void fillAttributes(TraceVO vo, Long productId) {
        Map<String, String> spec = new LinkedHashMap<>();
        TraceVO.Material material = new TraceVO.Material();
        for (TraceMapper.AttrRow attr : traceMapper.selectAttributes(productId)) {
            if ("spec".equals(attr.getAttributeGroup())) {
                spec.put(attr.getAttributeName(), attr.getAttributeValue());
                continue;
            }
            if (!"material".equals(attr.getAttributeGroup())) {
                continue;
            }
            switch (attr.getAttributeName()) {
                case "胎质" -> material.setBody(attr.getAttributeValue());
                case "烧成方式" -> material.setFiring(attr.getAttributeValue());
                case "釉面质感" -> material.setSurface(attr.getAttributeValue());
                case "色釉成分" -> material.setPigment(attr.getAttributeValue());
                default -> {
                    // 预留：后续新增材质维度在此扩展
                }
            }
        }
        vo.setSpec(spec);
        vo.setMaterial(material);
    }

    private String certStatusText(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "issued" -> "已出具";
            case "void" -> "已作废";
            case "pending" -> "待出具";
            default -> "";
        };
    }
}
