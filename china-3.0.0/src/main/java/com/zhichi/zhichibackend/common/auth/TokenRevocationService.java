package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.module.auth.mapper.RevokedTokenMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * JWT 吊销写入（W6-0.2 / 方案 C1）。
 *
 * <p>目前唯一的调用方是 {@code POST /auth/logout}：把<b>当前这一个</b> token 的 jti 写进黑名单。
 * 同一账号其它设备签发的 token 各有自己的 jti，不受影响——这正是方案 C1 的定义。
 *
 * <p><b>不做什么</b>（避免被误读成账号级能力）：
 * <ul>
 *   <li>不做"按用户批量吊销"：本表无法枚举已签发 token；禁用账号仍靠
 *       {@code AccountStatusStore}（5m）+ step-up 撤销；</li>
 *   <li>不撤 step-up：那是 {@code AdminStepUpService.revoke()} 的职责，两件事分别调用；</li>
 *   <li>不改 {@code JwtIssuer}/{@code JwtVerifier}：签发照旧、验签照旧，只在认证链路上多查一次黑名单。</li>
 * </ul>
 *
 * <p><b>失败即报错</b>：写黑名单失败时抛 {@link ErrorCode#INTERNAL_ERROR}（50000/500），
 * 不静默返回成功。理由是登出属于安全动作——"看起来登出了、其实 token 还能用"是最坏的失败形态。
 */
@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);

    /** 用户自助登出。其余取值（disabled / role_revoked …）预留给后续阶段。 */
    public static final String REASON_LOGOUT = "logout";

    /** 与 {@code revoked_token.reason VARCHAR(32)} 对齐。 */
    private static final int REASON_MAX_LEN = 32;

    private final RevokedTokenMapper mapper;
    private final Identity identity;
    private final CurrentUser currentUser;

    public TokenRevocationService(RevokedTokenMapper mapper, Identity identity, CurrentUser currentUser) {
        this.mapper = mapper;
        this.identity = identity;
        this.currentUser = currentUser;
    }

    /**
     * 吊销当前请求所携带的 token（幂等）。
     *
     * <p>jti / userId 只来自已验签的 {@code SecurityContext}，不读任何请求参数；
     * {@code expires_at} 直接取该 token 的 {@code exp}，不自己算 TTL
     * （否则配置变更后会出现"记录早于/晚于 token 实际过期"的偏差）。
     *
     * @param reason 吊销原因，写入 {@code revoked_token.reason}
     * @throws BizException {@link ErrorCode#UNAUTHORIZED} 无有效身份；
     *                      {@link ErrorCode#TOKEN_INVALID} 凭证缺 jti 或 exp；
     *                      {@link ErrorCode#INTERNAL_ERROR} 写入失败
     */
    public void revokeCurrentToken(String reason) {
        String normalized = normalizeReason(reason);
        String jti = identity.jti();
        long userId = identity.id();

        Instant expiresAt = currentUser.rawJwt().getExpiresAt();
        if (expiresAt == null) {
            // 验签阶段已强制 exp 存在；这里只是防御，避免写入非法记录
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }

        RevokedTokenMapper.RevokedTokenRow row = new RevokedTokenMapper.RevokedTokenRow();
        row.setJti(jti);
        row.setUserId(userId);
        row.setExpiresAt(LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()));
        row.setReason(normalized);
        row.setRevokedBy(null);

        try {
            int affected = mapper.insert(row);
            // affected=1 首次吊销；0 命中重复（幂等）。两种情况都算成功。
            log.info("JWT 吊销已登记 userId={} jti={} reason={} 结果={}",
                    userId, jti, normalized, affected == 1 ? "new" : "duplicate");
        } catch (RuntimeException e) {
            log.error("JWT 吊销写入失败 userId={} reason={} 异常={}", userId, normalized, e.getClass().getSimpleName());
            throw new BizException(ErrorCode.INTERNAL_ERROR);
        }
    }

    private static String normalizeReason(String reason) {
        String value = reason == null ? "" : reason.trim();
        if (value.isEmpty()) {
            return REASON_LOGOUT;
        }
        if (value.length() > REASON_MAX_LEN) {
            // 不静默截断：截断后的原因会变成另一个含义，宁可报参数错误
            throw BizException.invalidParam("吊销原因过长（上限 " + REASON_MAX_LEN + " 字符）");
        }
        return value;
    }
}
