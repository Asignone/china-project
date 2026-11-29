package com.zhichi.zhichibackend.module.content.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 公告分页出参。
 *
 * <p>{@code stats} 为 KPI 卡所需的聚合（published / scheduled / draft / withdrawn / total / views），
 * 其中 views 是 {@code announcement_read} 的总条数——库里没有 views 列，不凭空造字段。
 */
@Data
public class AnnouncementPageVO {

    private List<AnnouncementVO> list;
    private long total;
    private int page;
    private int pageSize;
    private Map<String, Object> stats;
}
