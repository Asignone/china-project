package com.zhichi.zhichibackend.module.admin.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.admin.mapper.AdminCategoryMapper;
import com.zhichi.zhichibackend.module.admin.service.AdminCategoryService;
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
 * 平台后台 · 商品类目字典。
 *
 * <pre>
 * GET    /api/v1/admin/categories            全量字典（一次返回，前端本地按 type 分组）
 * POST   /api/v1/admin/categories            新增
 * PATCH  /api/v1/admin/categories/{id}       字段级更新（name/sort_no/enabled/description/icon）
 * POST   /api/v1/admin/categories/{id}/enabled  {enabled: true|false}
 * DELETE /api/v1/admin/categories/{id}       删除（有子类目/被引用 → 409 + 指引）
 * </pre>
 *
 * <p>不做分页：类目是字典数据（当前 67 行，长期也就百级），一次返回比翻页更省事，
 * 也让"父类目下拉"不需要额外接口。上限由类目本身的语义约束，不由接口约束。
 */
@RestController
@RequestMapping("/api/v1/admin/categories")
public class AdminCategoryController {

    private final AdminCategoryService service;

    public AdminCategoryController(AdminCategoryService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<AdminCategoryMapper.Row>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping
    public ApiResponse<AdminCategoryMapper.Row> create(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.create(body));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AdminCategoryMapper.Row> update(@PathVariable long id,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(service.update(id, body));
    }

    @PostMapping("/{id}/enabled")
    public ApiResponse<AdminCategoryMapper.Row> setEnabled(@PathVariable long id,
                                                           @RequestBody(required = false) Map<String, Object> body) {
        boolean enabled = body != null && Boolean.TRUE.equals(body.get("enabled"));
        return ApiResponse.ok(service.setEnabled(id, enabled));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Boolean> delete(@PathVariable long id) {
        service.delete(id);
        return ApiResponse.ok(true);
    }
}
