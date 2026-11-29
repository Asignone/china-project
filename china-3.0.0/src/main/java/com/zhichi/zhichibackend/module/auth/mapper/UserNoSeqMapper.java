package com.zhichi.zhichibackend.module.auth.mapper;

import org.apache.ibatis.annotations.Mapper;

/**
 * 用户编号序列（技术方案 V2.1.1 §4.1）。
 *
 * <p>唯一编号来源：{@code INSERT} 一条空行取 {@code AUTO_INCREMENT}，再读 {@code LAST_INSERT_ID()}。
 * 调用方必须保证两条语句在同一事务/同一连接内，否则取到的是别的连接的值。
 */
@Mapper
public interface UserNoSeqMapper {

    int insertEmpty();

    long lastInsertId();
}
