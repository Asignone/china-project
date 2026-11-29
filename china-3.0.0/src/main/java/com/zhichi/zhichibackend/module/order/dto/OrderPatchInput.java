package com.zhichi.zhichibackend.module.order.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;

import java.util.Map;
import java.util.Set;

/**
 * 改单入参（W6-4，{@code PATCH /orders/{no}}）。
 *
 * <p><b>白名单只有两样东西</b>（F-06 §6.1）：买家留言 + 收货地址快照。
 * {@code status} / {@code payable_amount} / {@code paid_amount} / {@code client_request_id}
 * 一律 400——它们都不允许由客户端改写；其中 {@code status} 会给专门的文案，
 * 因为它是历史上最容易被前端误传的键。
 *
 * <p>PATCH 语义是"未传保持原值"，因此每个字段都有 presence 标记（与 {@code AddressInput} 同一做法）。
 */
public final class OrderPatchInput {

    private static final Set<String> ALLOWED_KEYS = Set.of(
            "buyer_note", "receiver_name", "receiver_phone",
            "receiver_province", "receiver_city", "receiver_district", "receiver_detail");

    private static final int NOTE_MAX = 255;
    private static final int NAME_MAX = 32;
    private static final int REGION_MAX = 32;
    private static final int DETAIL_MAX = 255;

    private boolean notePresent;
    private String note;

    private boolean namePresent;
    private String name;

    private boolean phonePresent;
    private String phone;

    private boolean provincePresent;
    private String province;

    private boolean cityPresent;
    private String city;

    private boolean districtPresent;
    private String district;

    private boolean detailPresent;
    private String detail;

    private OrderPatchInput() {
    }

    public static OrderPatchInput from(Map<String, Object> body) {
        OrderPatchInput in = new OrderPatchInput();
        if (body == null || body.isEmpty()) {
            throw BizException.invalidParam("请求体为空");
        }
        if (body.containsKey("status")) {
            throw BizException.invalidParam(
                    "改单不接受 status 字段：订单状态只能通过 /orders/{no}/status 变更");
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        if (body.containsKey("buyer_note")) {
            in.notePresent = true;
            in.note = text(body.get("buyer_note"), "买家留言", NOTE_MAX, true);
        }
        if (body.containsKey("receiver_name")) {
            in.namePresent = true;
            in.name = text(body.get("receiver_name"), "收货人", NAME_MAX, false);
        }
        if (body.containsKey("receiver_phone")) {
            in.phonePresent = true;
            String raw = text(body.get("receiver_phone"), "手机号", 32, false);
            String normalized = PhoneNormalizer.normalize(raw);
            if (normalized == null) {
                throw BizException.invalidParam("请填写正确的收货手机号");
            }
            in.phone = normalized;
        }
        if (body.containsKey("receiver_province")) {
            in.provincePresent = true;
            in.province = text(body.get("receiver_province"), "省份", REGION_MAX, true);
        }
        if (body.containsKey("receiver_city")) {
            in.cityPresent = true;
            in.city = text(body.get("receiver_city"), "城市", REGION_MAX, true);
        }
        if (body.containsKey("receiver_district")) {
            in.districtPresent = true;
            in.district = text(body.get("receiver_district"), "区县", REGION_MAX, true);
        }
        if (body.containsKey("receiver_detail")) {
            in.detailPresent = true;
            in.detail = text(body.get("receiver_detail"), "详细地址", DETAIL_MAX, false);
        }
        return in;
    }

    private static String text(Object value, String label, int max, boolean allowEmpty) {
        String s = value == null ? "" : String.valueOf(value).trim();
        if (!allowEmpty && s.isEmpty()) {
            throw BizException.invalidParam("请填写" + label);
        }
        if (s.length() > max) {
            throw new BizException(ErrorCode.INVALID_PARAM, label + "不能超过 " + max + " 个字符");
        }
        return s;
    }

    public boolean isNotePresent() {
        return notePresent;
    }

    public String getNote() {
        return note;
    }

    public boolean isNamePresent() {
        return namePresent;
    }

    public String getName() {
        return name;
    }

    public boolean isPhonePresent() {
        return phonePresent;
    }

    public String getPhone() {
        return phone;
    }

    public boolean isProvincePresent() {
        return provincePresent;
    }

    public String getProvince() {
        return province;
    }

    public boolean isCityPresent() {
        return cityPresent;
    }

    public String getCity() {
        return city;
    }

    public boolean isDistrictPresent() {
        return districtPresent;
    }

    public String getDistrict() {
        return district;
    }

    public boolean isDetailPresent() {
        return detailPresent;
    }

    public String getDetail() {
        return detail;
    }
}
