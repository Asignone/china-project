package com.zhichi.zhichibackend.common.auth;

import java.util.List;

/**
 * 身份只读视图（T0-1）。
 *
 * <p>存在的唯一理由：把"当前登录人是谁"从实现细节里抽出来，避免每个 Controller 各写一份
 * {@code SecurityContextHolder} 取值逻辑（历史上 {@code MeController} 与 {@code AuthController}
 * 已各写一份，语义会漂移）。
 *
 * <p>三条约束：
 * <ol>
 *   <li><b>只读</b>：本接口没有任何 setter，也不暴露 token 原文；</li>
 *   <li><b>不含请求参数</b>：实现方不得从 Query / Body / Header 读取身份，违者等于把归属判定交给客户端；</li>
 *   <li><b>fail-closed</b>：取不到合法身份时抛异常，绝不返回 {@code 0} / {@code null} / 空字符串冒充。</li>
 * </ol>
 *
 * <p>{@link CurrentUser} 是唯一生产实现；单测用匿名实现即可，无需 Mockito。
 */
public interface Identity {

    /** 内部主键（JWT {@code sub}）。 */
    long id();

    /** 对外用户编号（JWT {@code uno}），缺失时返回空串而不是 null。 */
    String userNo();

    /** 角色码列表（JWT {@code rol}），值为 {@code customer / artisan / admin}，不做大小写改写。 */
    List<String> roles();

    /** 是否具备某角色；入参大小写不敏感，空值一律 false。 */
    boolean hasRole(String role);

    /** 当前凭证标识（JWT {@code jti}）；缺失视为凭证非法，抛 {@code TOKEN_INVALID}。 */
    String jti();
}
