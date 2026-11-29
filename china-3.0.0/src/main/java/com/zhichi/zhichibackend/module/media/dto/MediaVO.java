package com.zhichi.zhichibackend.module.media.dto;

import com.zhichi.zhichibackend.module.media.mapper.MediaObjectMapper;
import lombok.Data;

/**
 * 上传结果（{@code POST /media/upload}）。
 *
 * <p>字段口径：
 * <ul>
 *   <li>{@code objectKey}：**相对 key**，入库只存它；前端保存店铺/作品时回传该值；</li>
 *   <li>{@code url}：服务端解析出的可访问地址（本地 key → {@code /api/v1/media/<key>}）；</li>
 *   <li>{@code contentType}/{@code sizeBytes}：服务端按文件头与实测字节给出，不取客户端声明。</li>
 * </ul>
 */
@Data
public class MediaVO {

    private String objectKey;
    private String url;
    private String contentType;
    private long sizeBytes;
    private String scope;
    private Long shopId;
    private String originalName;

    public static MediaVO from(MediaObjectMapper.MediaObjectRow row, String url) {
        MediaVO vo = new MediaVO();
        vo.setObjectKey(row.getObjectKey());
        vo.setUrl(url);
        vo.setContentType(row.getContentType());
        vo.setSizeBytes(row.getSizeBytes() == null ? 0 : row.getSizeBytes());
        vo.setScope(row.getScope());
        vo.setShopId(row.getShopId());
        vo.setOriginalName(row.getOriginalName());
        return vo;
    }
}
