package com.zhichi.zhichibackend.module.history.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.common.auth.Identity;
import com.zhichi.zhichibackend.module.history.service.HistoryService;
import com.zhichi.zhichibackend.module.history.vo.HistoryVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 浏览足迹（读写全部实装）。
 *
 * <pre>
 * GET    /api/v1/history?limit=60   本人足迹列表（作品信息实时联查）
 * POST   /api/v1/history            {product_id}   记录一次浏览（同作品只留最新时间）
 * DELETE /api/v1/history/{id}                      删除本人一条（他人 → 404；id 为足迹行 id）
 * DELETE /api/v1/history                           清空本人足迹（幂等）
 * </pre>
 *
 * <p><b>归属</b>：只认已验签身份（{@link Identity}），请求体里出现 {@code user_id}
 * 会被服务层按"不支持的字段"拒绝（400），而不是忽略。
 *
 * <p><b>读接口的 id 语义</b>：返回的 {@code id} 是足迹行 id（删除用），
 * {@code productId} 才是作品 id（跳详情用）。两者分开，避免"删错行 / 跳错页"。
 */
@RestController
@RequestMapping("/api/v1/history")
public class HistoryController {

    private final HistoryService historyService;
    private final Identity identity;

    public HistoryController(HistoryService historyService, Identity identity) {
        this.historyService = historyService;
        this.identity = identity;
    }

    @GetMapping
    public ApiResponse<List<HistoryVO>> list(@RequestParam(required = false) String limit) {
        return ApiResponse.ok(historyService.list(identity.id(), parseLimit(limit)));
    }

    /** 只接受正整数；非法值按默认条数处理（读接口不因参数瑕疵报错）。 */
    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @PostMapping
    public ApiResponse<Boolean> add(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(historyService.record(identity.id(), body));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Boolean> remove(@PathVariable String id) {
        historyService.remove(identity.id(), id);
        return ApiResponse.ok(Boolean.TRUE);
    }

    @DeleteMapping
    public ApiResponse<Boolean> clear() {
        historyService.clear(identity.id());
        return ApiResponse.ok(Boolean.TRUE);
    }
}
