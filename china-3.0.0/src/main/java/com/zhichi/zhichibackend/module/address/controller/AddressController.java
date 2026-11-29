package com.zhichi.zhichibackend.module.address.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.module.address.dto.AddressInput;
import com.zhichi.zhichibackend.module.address.service.AddressService;
import com.zhichi.zhichibackend.module.address.vo.AddressVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 收货地址。路径对齐 {@code repositories/address.repository.js}：
 * <pre>
 * GET    /api/v1/addresses            我的地址列表
 * POST   /api/v1/addresses            新增
 * PATCH  /api/v1/addresses/{id}       编辑（支持部分字段）
 * DELETE /api/v1/addresses/{id}       删除
 * POST   /api/v1/addresses/{id}/default  设为默认
 * </pre>
 *
 * <p><b>安全边界</b>：
 * <ul>
 *   <li>归属只来自已验签的 {@link Identity}（JWT {@code sub}）。请求体里出现 {@code userId}
 *       会被 {@link AddressInput} 直接拒绝（400/40001），不是"忽略"；</li>
 *   <li>路径里的 {@code id} 与 {@code userId} 在 SQL 里同时作为条件（{@code WHERE id=? AND user_id=?}），
 *       因此别人的地址 id 只会得到 404，不会泄露"该 id 存在"这个信息；</li>
 *   <li>本前缀不在 {@code SecurityPaths} 的公开/可选名单内，由
 *       {@code anyRequest().authenticated()} 要求登录态——未改任何公共权限文件。</li>
 * </ul>
 *
 * <p>地址详情没有单独的 {@code GET /addresses/{id}}：列表已返回全量字段，
 * 前端也没有该调用（编辑用的是列表行数据）。新增接口会扩大契约面而无消费方，故不提供。
 */
@RestController
@RequestMapping("/api/v1/addresses")
public class AddressController {

    private final AddressService addressService;
    private final Identity identity;

    public AddressController(AddressService addressService, Identity identity) {
        this.addressService = addressService;
        this.identity = identity;
    }

    @GetMapping
    public ApiResponse<List<AddressVO>> list() {
        return ApiResponse.ok(addressService.list(identity.id()));
    }

    @PostMapping
    public ApiResponse<AddressVO> create(@RequestBody(required = false) Map<String, Object> body) {
        AddressInput input = AddressInput.from(body);
        return ApiResponse.ok(addressService.create(identity.id(), input));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AddressVO> update(@PathVariable String id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        AddressInput input = AddressInput.from(body);
        return ApiResponse.ok(addressService.update(identity.id(), parseId(id), input));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Boolean> remove(@PathVariable String id) {
        addressService.delete(identity.id(), parseId(id));
        return ApiResponse.ok(Boolean.TRUE);
    }

    @PostMapping("/{id}/default")
    public ApiResponse<Boolean> setDefault(@PathVariable String id) {
        addressService.setDefault(identity.id(), parseId(id));
        return ApiResponse.ok(Boolean.TRUE);
    }

    /**
     * 路径 id 解析：非数字按 404 处理，而不是 400。
     *
     * <p>理由：{@code /addresses/abc} 与 {@code /addresses/999999} 对调用方是同一件事——
     * "这个地址我操作不了"。用 404 统一语义，也避免用错误码差异探测 id 是否存在。
     */
    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw BizException.notFound("地址");
        }
    }
}
