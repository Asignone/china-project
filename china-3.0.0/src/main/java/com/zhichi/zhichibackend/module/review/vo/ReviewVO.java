package com.zhichi.zhichibackend.module.review.vo;

import lombok.Data;

import java.util.List;

/**
 * 作品评价。字段对齐详情页评价块（pages/detail/detail.wxml）：
 * user / anon / stars / text / imgs / append / tags / at。
 */
@Data
public class ReviewVO {

    private Long id;

    /** 评价人昵称；匿名时为空串（页面按 anon 显示「匿名用户」） */
    private String user;
    private Boolean anon;

    private Integer stars;
    private String text;
    private List<String> imgs;
    /** 追评内容，多条用「 / 」连接；无追评为空串 */
    private String append;
    private List<String> tags;
    /** 评价时间 yyyy-MM-dd HH:mm */
    private String at;
}
