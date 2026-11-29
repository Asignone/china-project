package com.zhichi.zhichibackend.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 数据访问层装配：业务模块 Mapper 放在各模块的 mapper 包下；
 * 横切基础设施 Mapper（如审计）放在 common.audit 下（T0-7）。
 */
@Configuration
@MapperScan({"com.zhichi.zhichibackend.module.**.mapper",
        "com.zhichi.zhichibackend.common.audit"})
public class MyBatisConfig {
}
