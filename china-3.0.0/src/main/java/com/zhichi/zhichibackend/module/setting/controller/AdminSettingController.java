package com.zhichi.zhichibackend.module.setting.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.setting.dto.SettingUpdateRequest;
import com.zhichi.zhichibackend.module.setting.service.PlatformSettingService;
import com.zhichi.zhichibackend.module.setting.vo.SettingAuditVO;
import com.zhichi.zhichibackend.module.setting.vo.SettingSnapshotVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 平台后台 · 平台设置（P6）。
 *
 * <p>路径落在 {@code /api/v1/admin/**}，因此自动获得两道门，无需改 {@code SecurityPaths}：
 * <ol>
 *   <li>{@code SecurityConfig} 的 {@code hasRole("ADMIN")} → 顾客/匠人 403/40301；</li>
 *   <li>{@code AdminStepUpInterceptor} → 管理员未验证 403/40302。</li>
 * </ol>
 *
 * <p>接口清单：
 * <pre>
 *   GET   /admin/settings                      读取全部参数（含未落库键的默认值，source=default）
 *   PATCH /admin/settings                      批量保存 {updates:{key:value}}，原子、白名单
 *   POST  /admin/settings/reset                恢复出厂默认
 *   GET   /admin/settings/{key}/audit?limit=20 单键变更历史
 * </pre>
 *
 * <p>没有"新增/删除参数"接口：参数键是代码里的白名单，新增一个键必须改
 * {@code SettingSchema} 并经过代码评审，不允许通过接口凭空造语义。
 */
@RestController
@RequestMapping("/api/v1/admin/settings")
public class AdminSettingController {

    private final PlatformSettingService service;

    public AdminSettingController(PlatformSettingService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<SettingSnapshotVO> snapshot() {
        return ApiResponse.ok(service.snapshot());
    }

    @PatchMapping
    public ApiResponse<SettingSnapshotVO> update(@RequestBody(required = false) SettingUpdateRequest req) {
        return ApiResponse.ok(service.update(req == null ? null : req.getUpdates()));
    }

    @PostMapping("/reset")
    public ApiResponse<SettingSnapshotVO> reset() {
        return ApiResponse.ok(service.resetToDefaults());
    }

    @GetMapping("/{key}/audit")
    public ApiResponse<List<SettingAuditVO>> audit(@PathVariable("key") String key,
                                                   @RequestParam(value = "limit", defaultValue = "20") int limit) {
        return ApiResponse.ok(service.audit(key, limit));
    }
}
