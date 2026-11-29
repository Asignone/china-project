package com.zhichi.zhichibackend.module.auth.store;

/**
 * 验证码存储（技术方案 V2.1.1 §7）。P1 只有内存实现，接口为后续 Redis 预留。
 *
 * <p>实现必须保证四件事：有效期、一次性、错误次数锁定、申请频率限制。
 * key 一律使用手机号 HMAC（{@code PhoneHasher} 的结果），<b>不存明文号码</b>。
 */
public interface VerificationCodeStore {

    /** 场景：登录。 */
    String SCENE_LOGIN = "login";
    /** 场景：管理员 step-up（T0-6）。与登录码隔离，互不消费。 */
    String SCENE_ADMIN_STEP_UP = "admin_step_up";

    /**
     * 签发验证码（默认场景 login，行为与改造前完全一致）。
     */
    default void issue(String phoneHash, String clientIp, String plainCode) {
        issue(SCENE_LOGIN, phoneHash, clientIp, plainCode);
    }

    /**
     * 校验并消费验证码（默认场景 login）。
     */
    default void verify(String phoneHash, String plainCode) {
        verify(SCENE_LOGIN, phoneHash, plainCode);
    }

    /**
     * 按场景签发验证码（T0-6）。key 为 {@code scene + ':' + phoneHash}，
     * 使 admin_step_up 与 login 的验证码互不覆盖、互不消费。
     *
     * @param scene     场景名（{@link #SCENE_LOGIN} / {@link #SCENE_ADMIN_STEP_UP}）
     * @param phoneHash 手机号 HMAC
     * @param clientIp  请求方 IP
     * @param plainCode 6 位验证码
     */
    void issue(String scene, String phoneHash, String clientIp, String plainCode);

    /**
     * 按场景校验并消费验证码（T0-6）。
     */
    void verify(String scene, String phoneHash, String plainCode);

    /**
     * 作废某场景下尚未使用的验证码（W5 Stage 1）。
     *
     * <p>用于"码已写入但短信没发出去"的场景：用户手里没有码，若不作废，
     * 他既不能登录、又被冷却期挡在门外，只能空等 60 秒。
     *
     * <p><b>只删 challenge，不动频控计数</b>：失败尝试必须计入配额，
     * 否则服务商故障期间的重试会无上限打出去。
     *
     * <p>默认空实现是为了让后续 Redis 实现可以显式选择是否支持作废；
     * 内存实现已覆写。作废本身幂等，不存在"作废失败"的业务分支。
     */
    default void discard(String scene, String phoneHash) {
        // 默认不处理：新增实现若支持作废需覆写
    }
}
