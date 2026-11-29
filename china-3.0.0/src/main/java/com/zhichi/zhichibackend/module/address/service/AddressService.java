package com.zhichi.zhichibackend.module.address.service;

import com.zhichi.zhichibackend.common.exception.BizException;
import com.zhichi.zhichibackend.common.exception.ErrorCode;
import com.zhichi.zhichibackend.common.security.PhoneCipher;
import com.zhichi.zhichibackend.common.util.Dates;
import com.zhichi.zhichibackend.module.address.dto.AddressInput;
import com.zhichi.zhichibackend.module.address.mapper.AddressMapper;
import com.zhichi.zhichibackend.module.address.vo.AddressVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 收货地址服务。
 *
 * <p><b>归属</b>：{@code userId} 只允许由 Controller 从已验签身份取出后传入；
 * 本类不读任何请求参数里的 userId，所有 SQL 也再带一次 {@code user_id}（双重校验）。
 *
 * <p><b>默认地址不变量</b>：同一用户「有地址就恰好一个默认」。表结构无法用唯一索引表达
 * （{@code is_default} 的 1 只能有一行，MySQL 的普通唯一索引表达不了条件唯一），
 * 因此在事务内用「先 {@code clearDefault}、再 {@code markDefault}」保证：
 * <ol>
 *   <li>新增：首个地址强制默认；显式 {@code isDefault=true} 时先清旧默认；</li>
 *   <li>编辑：{@code isDefault=true} 走「清旧默认 + 置本行为默认」；
 *       {@code isDefault=false} **不会**取消当前默认地址的默认身份
 *       （要换默认请对另一条调用设默认接口），因此不会出现"零默认"；</li>
 *   <li>删除：删掉的若是默认地址，按创建时间最早的剩余地址补位；</li>
 *   <li>兜底：任何写操作结束后若发现"有地址但没有默认"，把最早的一条置为默认。</li>
 * </ol>
 * 单机 + 事务（默认隔离级别 REPEATABLE READ，写操作持行锁）下不会产生两个默认。
 *
 * <p><b>手机号</b>：落库走 {@link PhoneCipher}（AES-GCM，密文 40 字节），
 * 只在返回本人的 VO 时解密；日志里不出现号码。
 */
@Service
public class AddressService {

    private static final Logger log = LoggerFactory.getLogger(AddressService.class);

    /** 单用户地址上限：仅防御性约束，超过说明是脚本在刷数据。 */
    private static final int MAX_ADDRESSES = 20;

    private final AddressMapper addressMapper;
    private final PhoneCipher phoneCipher;

    public AddressService(AddressMapper addressMapper, PhoneCipher phoneCipher) {
        this.addressMapper = addressMapper;
        this.phoneCipher = phoneCipher;
    }

    /* ============================================================
     * 读
     * ============================================================ */

    public List<AddressVO> list(long userId) {
        List<AddressMapper.AddressRow> rows = addressMapper.selectByUser(userId);
        List<AddressVO> result = new ArrayList<>(rows.size());
        for (AddressMapper.AddressRow row : rows) {
            result.add(toVO(row));
        }
        return result;
    }

    /* ============================================================
     * 写
     * ============================================================ */

    @Transactional
    public AddressVO create(long userId, AddressInput in) {
        in.requireComplete();

        int count = addressMapper.countByUser(userId);
        if (count >= MAX_ADDRESSES) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "收货地址最多保存 " + MAX_ADDRESSES + " 条，请先删除不用的地址");
        }

        // 首个地址无论前端传什么都必须默认：否则会出现"有地址但结算页选不到地址"
        boolean asDefault = count == 0 || Boolean.TRUE.equals(in.getIsDefault());
        if (asDefault) {
            addressMapper.clearDefault(userId, null);
        }

        AddressMapper.AddressRow row = new AddressMapper.AddressRow();
        row.setUserId(userId);
        row.setReceiverName(in.getName());
        row.setPhoneEncrypted(phoneCipher.encrypt(in.getPhone()));
        row.setProvince(nullToEmpty(in.getProvince()));
        row.setCity(nullToEmpty(in.getCity()));
        row.setDistrict(nullToEmpty(in.getDistrict()));
        row.setDetail(in.getDetail());
        row.setIsDefault(asDefault);

        addressMapper.insert(row);
        log.info("地址新增 userId={} id={} default={}", userId, row.getId(), asDefault);
        return requireVO(userId, row.getId());
    }

    @Transactional
    public AddressVO update(long userId, long id, AddressInput in) {
        AddressMapper.AddressRow current = addressMapper.selectOwned(id, userId);
        if (current == null) {
            throw BizException.notFound("地址");
        }

        AddressMapper.AddressRow merged = new AddressMapper.AddressRow();
        merged.setId(current.getId());
        merged.setUserId(userId);
        merged.setReceiverName(in.isNamePresent() ? in.getName() : current.getReceiverName());
        merged.setPhoneEncrypted(in.isPhonePresent()
                ? phoneCipher.encrypt(in.getPhone())
                : current.getPhoneEncrypted());
        merged.setProvince(in.isProvincePresent() ? in.getProvince() : nullToEmpty(current.getProvince()));
        merged.setCity(in.isCityPresent() ? in.getCity() : nullToEmpty(current.getCity()));
        merged.setDistrict(in.isDistrictPresent() ? in.getDistrict() : nullToEmpty(current.getDistrict()));
        merged.setDetail(in.isDetailPresent() ? in.getDetail() : current.getDetail());

        if (merged.getReceiverName() == null || merged.getReceiverName().isBlank()
                || merged.getDetail() == null || merged.getDetail().isBlank()) {
            throw BizException.invalidParam("请填写收货人与详细地址");
        }

        boolean wasDefault = Boolean.TRUE.equals(current.getIsDefault());
        // isDefault=false 只在"本来就不是默认"时保持原样；当前默认地址不会被取消默认，
        // 否则会出现"零默认"（地址簿里没有任何地址可用于结算）
        boolean asDefault = wasDefault || Boolean.TRUE.equals(in.getIsDefault());
        if (asDefault && !wasDefault) {
            addressMapper.clearDefault(userId, id);
        }
        merged.setIsDefault(asDefault);

        addressMapper.updateOwned(merged);
        ensureSingleDefault(userId, id);
        log.info("地址更新 userId={} id={} default={}", userId, id, asDefault);
        return requireVO(userId, id);
    }

    @Transactional
    public void delete(long userId, long id) {
        AddressMapper.AddressRow current = addressMapper.selectOwned(id, userId);
        if (current == null) {
            throw BizException.notFound("地址");
        }
        boolean wasDefault = Boolean.TRUE.equals(current.getIsDefault());
        addressMapper.softDelete(id, userId);

        // 删除默认地址后补一个默认，保持"有地址就恰好一个默认"
        if (wasDefault) {
            AddressMapper.AddressRow earliest = addressMapper.selectEarliest(userId);
            if (earliest != null) {
                addressMapper.markDefault(earliest.getId(), userId);
            }
        } else {
            ensureSingleDefault(userId, null);
        }
        log.info("地址删除 userId={} id={} wasDefault={}", userId, id, wasDefault);
    }

    @Transactional
    public void setDefault(long userId, long id) {
        AddressMapper.AddressRow current = addressMapper.selectOwned(id, userId);
        if (current == null) {
            throw BizException.notFound("地址");
        }
        if (Boolean.TRUE.equals(current.getIsDefault())) {
            return;   // 已是默认：幂等返回，不重复写库
        }
        addressMapper.clearDefault(userId, id);
        addressMapper.markDefault(id, userId);
        log.info("地址设默认 userId={} id={}", userId, id);
    }

    /* ============================================================
     * 内部
     * ============================================================ */

    /**
     * 不变量兜底：有地址却没有任何默认时，把最早的一条置为默认。
     *
     * @param hintId 刚写过的那条（优先作为默认），可为 null
     */
    private void ensureSingleDefault(long userId, Long hintId) {
        List<AddressMapper.AddressRow> rows = addressMapper.selectByUser(userId);
        if (rows.isEmpty()) {
            return;
        }
        for (AddressMapper.AddressRow row : rows) {
            if (Boolean.TRUE.equals(row.getIsDefault())) {
                return;
            }
        }
        Long pick = hintId;
        if (pick == null) {
            AddressMapper.AddressRow earliest = addressMapper.selectEarliest(userId);
            pick = earliest == null ? rows.get(rows.size() - 1).getId() : earliest.getId();
        }
        addressMapper.markDefault(pick, userId);
    }

    private AddressVO requireVO(long userId, Long id) {
        AddressMapper.AddressRow row = addressMapper.selectOwned(id, userId);
        if (row == null) {
            // 并发删除后再读：按 404 返回，不返回半截对象
            throw BizException.notFound("地址");
        }
        return toVO(row);
    }

    private AddressVO toVO(AddressMapper.AddressRow row) {
        AddressVO vo = new AddressVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setName(nullToEmpty(row.getReceiverName()));
        vo.setPhone(phoneCipher.decrypt(row.getPhoneEncrypted()));
        vo.setProvince(nullToEmpty(row.getProvince()));
        vo.setCity(nullToEmpty(row.getCity()));
        vo.setDistrict(nullToEmpty(row.getDistrict()));
        vo.setDetail(nullToEmpty(row.getDetail()));
        vo.setIsDefault(Boolean.TRUE.equals(row.getIsDefault()));
        vo.setCreatedAt(Dates.minute(row.getCreatedAt()));
        return vo;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
