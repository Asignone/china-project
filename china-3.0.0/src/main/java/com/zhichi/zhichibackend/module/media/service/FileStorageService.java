package com.zhichi.zhichibackend.module.media.service;

import java.io.IOException;
import java.io.InputStream;

/**
 * 文件存储抽象（P1，本地实现优先；预留 OSS 替换）。
 *
 * <p><b>为什么要有接口</b>：P1 授权要求"统一存储接口预留未来 OSS 替换能力"，
 * 但<b>不</b>要求现在就写 OSS 适配层、SDK、Bucket、签名直传或 CDN。因此接口只保留
 * 三个与存储介质真正相关的能力（存 / 取 / 删），不出现任何 Provider 特有概念
 * （没有 bucket、endpoint、signature、acl），换 OSS 时只需新增一个实现类。
 *
 * <p><b>不做的抽象</b>：不做 {@code StorageFactory} 注册表、不做多实现路由、
 * 不做配置驱动的实现选择——当前只有一个实现，多一层只为未来买单。
 */
public interface FileStorageService {

    /** 存储介质标识，写入 {@code media_object.storage}（当前恒为 {@code local}）。 */
    String storageType();

    /**
     * 写入文件（覆盖同 key）。
     *
     * @param objectKey 相对 key（已通过 {@link MediaKeyRules#isSafeRelativeKey(String)}）
     * @param in        内容流（调用方负责关闭）
     * @param sizeBytes 字节数（用于提前拒绝超限，实际写入以流为准）
     * @throws IOException 磁盘不可写 / 空间不足等，调用方必须显式失败，不得降级为"假成功"
     */
    void store(String objectKey, InputStream in, long sizeBytes) throws IOException;

    /**
     * 读取文件。
     *
     * @return 文件内容；不存在返回 {@code null}
     */
    StoredFile load(String objectKey) throws IOException;

    /**
     * 删除文件；不存在视为成功（幂等）。
     *
     * @return 是否真的删掉了文件
     */
    boolean delete(String objectKey) throws IOException;

    /** 存储目录是否可用（启动时探测；不可用时上传必须显式报错）。 */
    boolean available();

    /**
     * 读取结果。{@code size}/{@code contentType} 由存储层给不回业务语义，
     * 这里只回内容流与实测长度，MIME 以 {@code media_object.content_type} 为准。
     */
    record StoredFile(InputStream stream, long sizeBytes) {
    }
}
