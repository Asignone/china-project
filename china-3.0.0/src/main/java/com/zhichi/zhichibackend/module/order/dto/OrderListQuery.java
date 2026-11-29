package com.zhichi.zhichibackend.module.order.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.order.OrderStatuses;

/**
 * 订单列表查询条件（P0-1 读侧）。
 *
 * <p><b>为什么有 {@code as}</b>：同一个账号可能既是买家又是店主（平台允许匠人自己下单），
 * 只按"当前角色"猜视图会把两种订单混在一起。因此视图由请求显式选择，
 * 服务端只接受 {@code buyer} / {@code seller} 两个值，其他一律 400——
 * 不接受"猜不出就当买家"的兜底。
 *
 * <p><b>status 只接受 7 个库值</b>（F-01，字典见 {@link OrderStatuses}）。传空 = 全部；
 * 传 {@code done}/{@code afterSale} 等历史别名一律 400，避免后端替前端做映射。
 */
public class OrderListQuery {

    /** 库值，见 {@link OrderStatuses}；null = 全部。 */
    private String status;
    /** buyer（默认）/ seller。 */
    private String as = "buyer";
    private int page = 1;
    private int pageSize = 20;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        if (status == null || status.trim().isEmpty()) {
            this.status = null;
            return;
        }
        String t = status.trim();
        if (!OrderStatuses.isKnown(t)) {
            throw BizException.invalidParam("不支持的订单状态：" + t);
        }
        this.status = t;
    }

    public String getAs() {
        return as;
    }

    public void setAs(String as) {
        if (as == null || as.trim().isEmpty()) {
            this.as = "buyer";
            return;
        }
        String t = as.trim().toLowerCase();
        if (!"buyer".equals(t) && !"seller".equals(t)) {
            throw BizException.invalidParam("不支持的视图：" + as + "（仅 buyer / seller）");
        }
        this.as = t;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(1, page);
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        // 上限 50：列表页一次最多两屏，避免被当作全量导出接口
        this.pageSize = Math.min(50, Math.max(1, pageSize));
    }

    public int offset() {
        return (page - 1) * pageSize;
    }

    public boolean isSellerView() {
        return "seller".equals(as);
    }
}
