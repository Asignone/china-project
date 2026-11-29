package com.zhichi.zhichibackend.module.auth.service;

import com.zhichi.zhichibackend.module.auth.mapper.UserNoSeqMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户编号生成（技术方案 V2.1.1 §4.1）。
 *
 * <p>唯一来源：{@code user_no_seq} 的 AUTO_INCREMENT，输出 {@code T + 序列值}。
 * 独立事务（REQUIRES_NEW）：外层建号回滚时不会"退号"，因此编号允许空洞。
 */
@Service
public class UserNoGenerator {

    private final UserNoSeqMapper seqMapper;

    public UserNoGenerator(UserNoSeqMapper seqMapper) {
        this.seqMapper = seqMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String next() {
        seqMapper.insertEmpty();
        long id = seqMapper.lastInsertId();
        if (id <= 0) {
            throw new IllegalStateException("用户编号序列取值异常：" + id);
        }
        return "T" + id;
    }
}
