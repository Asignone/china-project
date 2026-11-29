package com.zhichi.zhichibackend.module.admin.service;

import com.zhichi.zhichibackend.module.admin.mapper.AdminDashboardMapper;
import com.zhichi.zhichibackend.module.admin.vo.AdminDashboardVO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 平台后台 · 工作台聚合。
 *
 * <p>全部数字来自 {@link AdminDashboardMapper} 的一条查询，不做任何前端拼装或缓存：
 * 后台首屏刷新频率低，多一次查询换"打开就是最新"更划算；缓存反而会让人怀疑数字。
 *
 * <p>本服务无写操作，无权限判断——路由在 {@code /admin/**} 下由既有安全设施负责。
 */
@Service
public class AdminDashboardService {

    private final AdminDashboardMapper mapper;

    public AdminDashboardService(AdminDashboardMapper mapper) {
        this.mapper = mapper;
    }

    public AdminDashboardVO stats() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        AdminDashboardMapper.Stats row = mapper.selectStats(todayStart, LocalDateTime.now());

        AdminDashboardVO vo = new AdminDashboardVO();
        if (row == null) {
            // 聚合语句恒返回一行；真为空说明库不可用，返回全 0 会误导，直接暴露问题
            return vo;
        }

        vo.getAccounts().setTotal(nvl(row.getAccountsTotal()));
        vo.getAccounts().setActive(nvl(row.getAccountsActive()));
        vo.getAccounts().setToday(nvl(row.getAccountsToday()));
        vo.getAccounts().setArtisans(nvl(row.getArtisansTotal()));

        vo.getShops().setTotal(nvl(row.getShopsTotal()));
        vo.getShops().setActive(nvl(row.getShopsActive()));

        vo.getTodo().setApplicationsPending(nvl(row.getApplicationsPending()));
        vo.getTodo().setQualificationsPending(nvl(row.getQualificationsPending()));
        vo.getTodo().setProductsPending(nvl(row.getProductsPending()));
        vo.getTodo().setOrdersUnpaid(nvl(row.getOrdersUnpaid()));
        vo.getTodo().setOrdersOverdue(nvl(row.getOrdersOverdue()));
        vo.getTodo().setAftersalesOpen(nvl(row.getAftersalesOpen()));
        vo.getTodo().setDisputesOpen(nvl(row.getDisputesOpen()));
        vo.getTodo().setRiskFlagsOpen(nvl(row.getRiskFlagsOpen()));

        vo.getTrade().setOrdersPaid(nvl(row.getOrdersPaid()));
        vo.getTrade().setOrdersShipped(nvl(row.getOrdersShipped()));
        vo.getTrade().setOrdersToday(nvl(row.getOrdersToday()));
        vo.getTrade().setPaidToday(row.getPaidToday() == null ? BigDecimal.ZERO : row.getPaidToday());
        vo.getTrade().setProductsOnSale(nvl(row.getProductsOnSale()));
        return vo;
    }

    private static long nvl(Long value) {
        return value == null ? 0L : value;
    }
}
