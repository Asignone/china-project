package com.zhichi.zhichibackend.common.auth;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.shop.mapper.ShopMemberMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 店铺归属守卫（T0-1）。
 *
 * <p><b>签名约束（评审项）</b>：所有 public 方法<b>不接受 userId / Identity 参数</b>，身份统一从
 * 注入的 {@link Identity} 取。带 userId 的签名等于允许调用方传他人 id，越权只需一行参数。
 *
 * <p><b>失败语义（写死）</b>：
 * <table border="1">
 *   <tr><th>方法</th><th>无关系 / 店铺不可用</th><th>0 店</th><th>≥2 店</th></tr>
 *   <tr><td>{@code requireMember}</td><td>404</td><td>—</td><td>—</td></tr>
 *   <tr><td>{@code requireMemberRole}</td><td>404</td><td>—</td><td>—</td></tr>
 *   <tr><td>{@code requireOwner}</td><td>404</td><td>—</td><td>—</td></tr>
 *   <tr><td>{@code myShopIds}</td><td>空集合</td><td>空集合</td><td>全部返回</td></tr>
 *   <tr><td>{@code requireProductOwner}</td><td>404</td><td>404</td><td>—</td></tr>
 * </table>
 *
 * <p><b>为什么归属失败是 404 而不是 403</b>：403 等于确认"这个资源存在、只是不给你看"，
 * 会把他人店铺/作品的 id 变成可枚举的存在性探针。404 不泄露存在性。
 *
 * <p><b>U-10 裁决后的多店语义（2026-11-13）</b>：一人多店是<b>合法</b>业务模型，
 * 不再视为数据异常。因此本类<b>不提供</b>"替我找出唯一那家店"的方法——
 * 多店时任何"自动取第一家"都会让同一账号两次请求落到不同店铺。
 * 需要某一家店时，调用方必须持显式 shopId 调 {@code requireMember/requireMemberRole}；
 * 需要全部店铺时用 {@code myShopIds()}。
 */
@Component
public class ShopGuard {

    private static final String ROLE_OWNER = "owner";
    private static final String STATUS_ACTIVE = "active";

    private final Identity identity;
    private final ShopMemberMapper mapper;

    public ShopGuard(Identity identity, ShopMemberMapper mapper) {
        this.identity = identity;
        this.mapper = mapper;
    }

    /** 任意有效成员（owner / staff / customer_service）。无关系、成员被移除、店铺非 active 或已软删 → 404。 */
    public void requireMember(long shopId) {
        if (!isActiveMember(shopId, identity.id())) {
            throw BizException.notFound("店铺");
        }
    }

    /**
     * 校验成员身份并返回成员角色（{@code owner / staff / customer_service}）。
     *
     * <p>供"管理端读自己的店"使用：既做归属校验，又顺带回前端要显示的"店主 / 员工"标识，
     * 避免调用方为了拿角色再查一次成员表（多一次往返就多一个漏判归属的机会）。
     */
    public String requireMemberRole(long shopId) {
        ShopMemberMapper.MemberRow row = mapper.selectMembership(shopId, identity.id());
        if (row == null
                || !STATUS_ACTIVE.equals(row.getMemberStatus())
                || !STATUS_ACTIVE.equals(row.getShopStatus())
                || row.getShopDeletedAt() != null) {
            throw BizException.notFound("店铺");
        }
        return row.getMemberRole();
    }

    /** 仅 owner。staff 调用同样按 404 处理（不暴露"你是员工但不是店主"）。 */
    public void requireOwner(long shopId) {
        ShopMemberMapper.MemberRow row = mapper.selectMembership(shopId, identity.id());
        if (row == null
                || !STATUS_ACTIVE.equals(row.getMemberStatus())
                || !ROLE_OWNER.equals(row.getMemberRole())
                || !STATUS_ACTIVE.equals(row.getShopStatus())
                || row.getShopDeletedAt() != null) {
            throw BizException.notFound("店铺");
        }
    }

    /** 当前用户全部有效店铺；无店返回空集合（未开店是合法状态，不抛）。 */
    public Set<Long> myShopIds() {
        List<Long> ids = mapper.selectShopIdsByUserId(identity.id());
        return ids == null ? Set.of() : new LinkedHashSet<>(ids);
    }

    /**
     * 校验作品归属并返回其 shopId：作品不存在 / 已软删 / 不属于自己 → 404。
     *
     * <p>调用方拿到 shopId 后可直接用于后续同店校验，不必再查一次。
     */
    public long requireProductOwner(long productId) {
        Long shopId = mapper.selectProductShopId(productId);
        if (shopId == null) {
            throw BizException.notFound("作品");
        }
        // 复用成员判定：既校验"这个作品属于我的店"，也校验店铺仍可用
        if (!isActiveMember(shopId, identity.id())) {
            throw BizException.notFound("作品");
        }
        return shopId;
    }

    private boolean isActiveMember(long shopId, long userId) {
        ShopMemberMapper.MemberRow row = mapper.selectMembership(shopId, userId);
        return row != null
                && STATUS_ACTIVE.equals(row.getMemberStatus())
                && STATUS_ACTIVE.equals(row.getShopStatus())
                && row.getShopDeletedAt() == null;
    }
}
