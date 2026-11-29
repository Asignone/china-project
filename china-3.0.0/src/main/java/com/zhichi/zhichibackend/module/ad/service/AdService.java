package com.zhichi.zhichibackend.module.ad.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.module.ad.mapper.AdMapper;
import com.zhichi.zhichibackend.module.ad.vo.AdVO;
import com.zhichi.zhichibackend.module.media.service.MediaUrlResolver;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 广告位查询与事件上报。
 *
 * <p>库中没有投放计划时返回空数组——前端首页本来就有「后台无投放时用静态卡兜底」的逻辑，
 * 这里不返回假数据。
 */
@Service
public class AdService {

    /** 事件类型白名单，与 ad_event.event_type 注释一致 */
    private static final Set<String> EVENT_TYPES = Set.of("impression", "click", "conversion");

    private final AdMapper adMapper;
    private final MediaUrlResolver urlResolver;

    public AdService(AdMapper adMapper, MediaUrlResolver urlResolver) {
        this.adMapper = adMapper;
        this.urlResolver = urlResolver;
    }

    public List<AdVO> homeHero() {
        return liveAt("home_hero");
    }

    public List<AdVO> liveAt(String positionCode) {
        String code = (positionCode == null || positionCode.isBlank()) ? "home_rec" : positionCode.trim();
        List<AdMapper.AdRow> rows = adMapper.selectLive(code, 8);
        List<AdVO> result = new ArrayList<>(rows.size());
        for (AdMapper.AdRow row : rows) {
            AdVO vo = new AdVO();
            vo.setId(row.getId());
            vo.setCampaignNo(row.getCampaignNo());
            vo.setType(isVideo(row.getMediaKey()) ? "video" : "banner");
            vo.setTitle(row.getTitle() == null ? "" : row.getTitle());
            vo.setSub(row.getSubtitle() == null ? "" : row.getSubtitle());
            vo.setCta(ctaOf(row.getLinkType()));
            // media_key 可能是历史外链，也可能是后台上传的相对 key；统一走解析器
            vo.setImg(urlResolver.toUrl(row.getMediaKey()));
            vo.setBg("");
            vo.setLinkType(row.getLinkType());
            vo.setLinkId(row.getLinkId());
            vo.setPosition(row.getPositionCode());
            vo.setWeight(row.getWeight());
            vo.setStartsAt(Dates.minute(row.getStartsAt()));
            vo.setEndsAt(Dates.minute(row.getEndsAt()));
            result.add(vo);
        }
        return result;
    }

    /**
     * 曝光/点击上报。任何一条事件失败都不应阻塞前台浏览，异常由调用方兜底。
     */
    public void track(Long campaignId, String eventType, String requestId) {
        String type = eventType == null ? "" : eventType.trim();
        if (!EVENT_TYPES.contains(type)) {
            throw BizException.invalidParam("event_type 只能是 impression / click / conversion");
        }
        if (campaignId != null && adMapper.countCampaign(campaignId) == 0) {
            throw BizException.invalidParam("投放计划不存在：" + campaignId);
        }
        adMapper.insertEvent(campaignId, type, requestId);
    }

    private boolean isVideo(String mediaKey) {
        if (mediaKey == null) {
            return false;
        }
        String lower = mediaKey.toLowerCase();
        return lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m3u8");
    }

    private String ctaOf(String linkType) {
        if (linkType == null) {
            return "";
        }
        return switch (linkType) {
            case "work" -> "查看作品";
            case "shop" -> "进店看看";
            case "page" -> "去看看";
            default -> "";
        };
    }
}
