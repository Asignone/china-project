package com.zhichi.zhichibackend.module.address.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 收货地址（表 {@code user_address}）。
 *
 * <p><b>归属约束</b>：除 {@link #insert(AddressRow)} 外，每条语句都带 {@code user_id = #{userId}}，
 * 因此"拿到别人的 id"也只能得到 0 行影响 / null 结果，不可能读写他人地址。
 * 调用方不得把 {@code userId} 取自请求参数，只允许来自已验签身份。
 *
 * <p><b>默认地址</b>：表上没有"每用户最多一个默认"的唯一索引（MySQL 无法表达），
 * 由 {@code AddressService} 在事务内用"先清零、再置一"保证；本接口只提供原子语句。
 */
@Mapper
public interface AddressMapper {

    /** 我的地址列表：默认地址在最前，其余按创建时间倒序。 */
    List<AddressRow> selectByUser(@Param("userId") long userId);

    /** 按 id 取属于我的地址；不存在 / 已软删 / 不是我的 一律返回 null。 */
    AddressRow selectOwned(@Param("id") long id, @Param("userId") long userId);

    /** 我的地址数量（用于上限判定与"首个地址自动默认"）。 */
    int countByUser(@Param("userId") long userId);

    /** 我的最早一条地址（删除默认地址后按它补位，与前端本地实现一致）。 */
    AddressRow selectEarliest(@Param("userId") long userId);

    /** 新增；主键回填到 {@code row.id}。 */
    int insert(AddressRow row);

    /** 全字段更新（调用方已把补丁合并成完整行）；同样按 user_id 限定。 */
    int updateOwned(@Param("row") AddressRow row);

    /** 清掉我的默认标记；{@code exceptId} 非空时保留该行不动。 */
    int clearDefault(@Param("userId") long userId, @Param("exceptId") Long exceptId);

    /** 把我的一条地址置为默认。 */
    int markDefault(@Param("id") long id, @Param("userId") long userId);

    /** 软删除（保留历史，便于订单快照追溯）。 */
    int softDelete(@Param("id") long id, @Param("userId") long userId);

    /** 地址行（含密文手机号，只在服务层解密，不出现在任何 VO 中）。 */
    @Data
    class AddressRow {
        private Long id;
        private Long userId;
        private String receiverName;
        /** AES-GCM 密文，长度 40 字节；绝不以明文落库 */
        private byte[] phoneEncrypted;
        private String province;
        private String city;
        private String district;
        private String detail;
        private Boolean isDefault;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
