package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.common.api.PageResult;
import com.zhichi.zhichibackend.module.admin.dto.AdminAftersaleQuery;
import com.zhichi.zhichibackend.module.admin.mapper.AdminAftersaleMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminAftersaleVO;
import com.zhichi.zhichibackend.module.aftersale.service.AftersaleService;
import com.zhichi.zhichibackend.module.aftersale.vo.AftersaleVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台后台 · 售后管理。
 *
 * <p><b>职责划分</b>：
 * <ul>
 *   <li>列表/筛选/分页：本服务的后台口径查询（{@link AdminAftersaleMapper}）；</li>
 *   <li>详情与状态流转：<b>全部委托</b> {@link AftersaleService}——
 *       它是售后状态机、归属判定与业务流水（{@code aftersale_status_log}）的唯一实现，
 *       后台不复制一份，避免"两边白名单不一致"这种最难排查的故障；</li>
 *   <li>退款：<b>不可用</b>。{@code AftersaleService} 只开放 {@code pending→agreed|rejected}、
 *       {@code agreed→rejected} 三条非退款边，{@code refunding}/{@code done} 一律 409 并说明原因。
 *       后台页面把这两个动作标为"待退款能力"而不是假装成功。</li>
 * </ul>
 *
 * <p>后台操作人身份由 {@link AftersaleService} 从 {@code Identity} 取，
 * 写入售后流水的 {@code actor_user_id} 是真实管理员账号，不是硬编码。
 */
@Service
public class AdminAftersaleService {

    private static final Map<String, String> TYPE_TEXT = Map.of(
            "refundOnly", "仅退款",
            "returnRefund", "退货退款",
            "exchange", "换货");

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "pending", "待商家处理",
            "agreed", "商家已同意 · 待寄回",
            "inspecting", "平台验货中",
            "refunding", "退款中",
            "done", "售后完成",
            "rejected", "商家已驳回",
            "closed", "已关闭");

    private final AdminAftersaleMapper mapper;
    private final AftersaleService aftersaleService;

    public AdminAftersaleService(AdminAftersaleMapper mapper, AftersaleService aftersaleService) {
        this.mapper = mapper;
        this.aftersaleService = aftersaleService;
    }

    public PageResult<AdminAftersaleVO> list(AdminAftersaleQuery query) {
        long total = mapper.countAftersales(query.getStatus(), query.getType(), query.getKeyword(),
                query.getShopId(), query.fromTime(), query.toTimeExclusive());
        List<AdminAftersaleMapper.Row> rows = mapper.selectAftersales(query.getStatus(),
                query.getType(), query.getKeyword(), query.getShopId(),
                query.fromTime(), query.toTimeExclusive(), query.offset(), query.getPageSize());

        List<AdminAftersaleVO> list = new ArrayList<>(rows.size());
        for (AdminAftersaleMapper.Row row : rows) {
            list.add(toVO(row));
        }
        return PageResult.of(list, total, query.getPage(), query.getPageSize());
    }

    /** 状态计数（工作台与售后页顶部用）；7 个状态全量返回，缺省 0。 */
    public Map<String, Long> statusCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String status : STATUS_TEXT.keySet().stream().sorted().toList()) {
            counts.put(status, 0L);
        }
        for (AdminAftersaleMapper.StatusCount row : mapper.countByStatus()) {
            counts.put(row.getStatus(), row.getTotal() == null ? 0L : row.getTotal());
        }
        return counts;
    }

    /** 详情：委托既有服务（含明细行、凭证图、状态流水，且带归属校验）。 */
    public AftersaleVO detail(String no) {
        return aftersaleService.detail(no);
    }

    /**
     * 处理售后（非退款边）。
     *
     * <p>请求体只允许 {@code to} / {@code note} / {@code approved_amount}，
     * 与 C 端商家侧完全同一套校验——后台不因为"是管理员"就放宽字段白名单。
     */
    public AftersaleVO decide(String no, java.util.Map<String, Object> body) {
        return aftersaleService.changeStatus(no, body);
    }

    private static AdminAftersaleVO toVO(AdminAftersaleMapper.Row row) {
        AdminAftersaleVO vo = new AdminAftersaleVO();
        vo.setNo(row.getAftersaleNo());
        vo.setOrderNo(row.getOrderNo());
        vo.setShopId(row.getShopId());
        vo.setShopName(row.getShopName());
        vo.setBuyerNickname(row.getBuyerNickname());
        vo.setType(row.getType());
        vo.setTypeText(TYPE_TEXT.getOrDefault(row.getType(), row.getType()));
        vo.setReason(row.getReasonCode());
        vo.setDesc(row.getDescription());
        vo.setRequestedAmount(row.getRequestedAmount());
        vo.setApprovedAmount(row.getApprovedAmount());
        vo.setStatus(row.getStatus());
        vo.setStatusText(STATUS_TEXT.getOrDefault(row.getStatus(), row.getStatus()));
        vo.setAgingHours(row.getAgingHours());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setResolvedAt(row.getResolvedAt());
        return vo;
    }
}
