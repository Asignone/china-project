package com.zhichi.zhichibackend.module.ad.controller;

import com.zhichi.zhichibackend.common.api.ApiResponse;
import com.zhichi.zhichibackend.module.ad.service.AdService;
import com.zhichi.zhichibackend.module.ad.vo.AdVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 广告位 / 推荐位。路径对齐 repositories/ad.repository.js。
 */
@RestController
@RequestMapping("/api/v1/ads")
public class AdController {

    private final AdService adService;

    public AdController(AdService adService) {
        this.adService = adService;
    }

    /** 首页 Hero（位置 home_hero），无投放返回空数组 */
    @GetMapping("/home/hero")
    public ApiResponse<List<AdVO>> homeHero() {
        return ApiResponse.ok(adService.homeHero());
    }

    /** 按位置取在投素材，默认 home_rec */
    @GetMapping("/live")
    public ApiResponse<List<AdVO>> live(@RequestParam(required = false) String position) {
        return ApiResponse.ok(adService.liveAt(position));
    }

    /** 曝光/点击上报，幂等键可选 */
    @PostMapping("/events")
    public ApiResponse<Boolean> track(@RequestBody Map<String, Object> body) {
        Long campaignId = null;
        Object raw = body.get("campaign_id");
        if (raw instanceof Number n) {
            campaignId = n.longValue();
        } else if (raw instanceof String s && s.matches("\\d+")) {
            campaignId = Long.valueOf(s);
        }
        Object type = body.get("event_type");
        Object requestId = body.get("request_id");
        adService.track(campaignId, type == null ? null : String.valueOf(type),
                requestId == null ? null : String.valueOf(requestId));
        return ApiResponse.ok(true);
    }
}
