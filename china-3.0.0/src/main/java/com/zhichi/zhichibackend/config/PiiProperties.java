package com.zhichi.zhichibackend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * PII 密钥配置（{@code zhichi.pii.*}）。对应技术方案 V2.1.1 §8.2 / §13.1。
 *
 * <p>两个密钥用途不同，<b>不可互换</b>：
 * <ul>
 *   <li>{@code pepper}：HMAC-SHA256 的密钥，用于 {@code user_identity.identity_key_hash} 查询；
 *       不可轮换（换 = 全量 hash 失配）。</li>
 *   <li>{@code phoneKeyV1}：AES-256-GCM 的数据密钥，用于 {@code user_identity.encrypted_value}；
 *       解码后必须**恰好 32 字节**，可按 {@code _V1/_V2} 版本轮换。</li>
 * </ul>
 *
 * <p>故意不使用 {@code @Data}：避免 toString 把密钥写进日志。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "zhichi.pii")
public class PiiProperties {

    /** Base64 编码，解码后必须 ≥32 字节。 */
    private String pepper = "";

    /** Base64 编码，解码后必须 == 32 字节（AES-256）。 */
    private String phoneKeyV1 = "";
}
