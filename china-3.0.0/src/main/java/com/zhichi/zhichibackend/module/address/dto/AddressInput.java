package com.zhichi.zhichibackend.module.address.dto;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneNormalizer;

import java.util.Map;
import java.util.Set;

/**
 * 收货地址的写入参数（{@code POST /addresses} 与 {@code PATCH /addresses/{id}} 共用）。
 *
 * <p>为什么直接解析原始 {@code Map}（与 {@code ProfilePatchRequest} 同一套做法）：
 * <ol>
 *   <li>PATCH 必须区分「字段未传」与「显式传空」——未传保持原值；</li>
 *   <li>必须**显式拒绝** {@code userId}、{@code id}、{@code isDefault} 之外的越权键。
 *       尤其是 {@code userId}：数据归属只认已验签身份，请求体里出现它一律 400，
 *       而不是"忽略"——忽略会让攻击者以为生效，日志里也看不出来。</li>
 * </ol>
 *
 * <p>七个允许字段：{@code name, phone, province, city, district, detail, isDefault}。
 */
public final class AddressInput {

    /** 白名单：只有这七个键能被接受。 */
    private static final Set<String> ALLOWED_KEYS = Set.of(
            "name", "phone", "province", "city", "district", "detail", "isDefault");

    /** 与 user_address 列宽一致。 */
    private static final int NAME_MAX = 32;
    private static final int REGION_PART_MAX = 32;
    private static final int DETAIL_MAX = 255;

    private boolean namePresent;
    private String name;

    private boolean phonePresent;
    /** 已规范化为 11 位；非法时构造阶段即抛错，因此这里不会出现 null 以外的问题 */
    private String phone;

    private boolean provincePresent;
    private String province;

    private boolean cityPresent;
    private String city;

    private boolean districtPresent;
    private String district;

    private boolean detailPresent;
    private String detail;

    private boolean isDefaultPresent;
    private Boolean isDefault;

    private AddressInput() {
    }

    /** 解析并校验；任何非法键 / 非法值都抛 400/40001，不产生部分写入。 */
    public static AddressInput from(Map<String, Object> body) {
        AddressInput in = new AddressInput();
        if (body == null || body.isEmpty()) {
            return in;
        }
        for (String key : body.keySet()) {
            if (!ALLOWED_KEYS.contains(key)) {
                throw BizException.invalidParam("不支持的字段：" + key);
            }
        }

        if (body.containsKey("name")) {
            in.namePresent = true;
            in.name = requireText(body.get("name"), "收货人", NAME_MAX);
        }
        if (body.containsKey("phone")) {
            in.phonePresent = true;
            String raw = requireText(body.get("phone"), "手机号", 32);
            String normalized = PhoneNormalizer.normalize(raw);
            if (normalized == null) {
                throw BizException.invalidParam("请填写正确的手机号");
            }
            in.phone = normalized;
        }
        if (body.containsKey("province")) {
            in.provincePresent = true;
            in.province = regionPart(body.get("province"), "省份");
        }
        if (body.containsKey("city")) {
            in.cityPresent = true;
            in.city = regionPart(body.get("city"), "城市");
        }
        if (body.containsKey("district")) {
            in.districtPresent = true;
            in.district = regionPart(body.get("district"), "区县");
        }
        if (body.containsKey("detail")) {
            in.detailPresent = true;
            in.detail = requireText(body.get("detail"), "详细地址", DETAIL_MAX);
        }
        if (body.containsKey("isDefault")) {
            in.isDefaultPresent = true;
            Object v = body.get("isDefault");
            if (!(v instanceof Boolean b)) {
                throw BizException.invalidParam("isDefault 必须为布尔值");
            }
            in.isDefault = b;
        }
        return in;
    }

    /** 新增时的完整性要求：收货人、手机号、省份、详细地址必填（与页面表单校验一致）。 */
    public void requireComplete() {
        if (!namePresent || name.isEmpty()) {
            throw BizException.invalidParam("请填写收货人");
        }
        if (!phonePresent) {
            throw BizException.invalidParam("请填写手机号");
        }
        if (!provincePresent || province.isEmpty()) {
            throw BizException.invalidParam("请选择所在地区");
        }
        if (!detailPresent || detail.isEmpty()) {
            throw BizException.invalidParam("请填写详细地址");
        }
    }

    private static String requireText(Object value, String label, int max) {
        if (value == null) {
            throw BizException.invalidParam("请填写" + label);
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            throw BizException.invalidParam("请填写" + label);
        }
        if (text.length() > max) {
            throw new BizException(ErrorCode.INVALID_PARAM, label + "不能超过 " + max + " 个字符");
        }
        return text;
    }

    private static String regionPart(Object value, String label) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value).trim();
        if (text.length() > REGION_PART_MAX) {
            throw new BizException(ErrorCode.INVALID_PARAM, label + "不能超过 " + REGION_PART_MAX + " 个字符");
        }
        return text;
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

    public boolean isDefaultPresent() {
        return isDefaultPresent;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }
}
