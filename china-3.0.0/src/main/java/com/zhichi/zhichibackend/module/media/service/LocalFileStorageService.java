package com.zhichi.zhichibackend.module.media.service;

import com.zhichi.zhichibackend.config.MediaProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * 本地磁盘存储实现（P1 唯一实现）。
 *
 * <p><b>目录约定</b>：根目录来自 {@code zhichi.media.local.base-dir}，<b>不硬编码</b>。
 * 容器部署时必须把该目录挂成持久化卷，否则容器重建即丢图——这是部署要求，不是代码能兜住的。
 *
 * <p><b>路径安全</b>：所有 key 先做规范化（{@code normalize()}），再断言仍位于根目录内。
 * {@link MediaKeyRules} 已在入口拒绝 {@code ..} / 反斜杠 / 冒号，这里做第二道防线：
 * 即使规则被绕过，也不会写到根目录之外。
 *
 * <p><b>失败语义</b>：磁盘不可写时 {@link #store} 抛 {@link IOException}，
 * 由 {@code MediaService} 转成显式 500，<b>绝不</b>返回一个不存在的 key 让前端以为成功。
 */
@Service
public class LocalFileStorageService implements FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorageService.class);

    private final Path root;
    private volatile boolean available;

    public LocalFileStorageService(MediaProperties properties) {
        String configured = properties.getLocal().getBaseDir();
        this.root = Paths.get(configured == null || configured.isBlank() ? "./var/uploads" : configured)
                .toAbsolutePath().normalize();
    }

    /**
     * 启动时建目录并探测可写。
     *
     * <p>为什么不直接拒绝启动：媒体不是全站前置能力，目录不可写时让"上传"显式失败，
     * 比让整个服务起不来更可控；但日志必须是 error，并在每次上传时再次显式失败。
     */
    @PostConstruct
    void prepare() {
        try {
            Files.createDirectories(root);
            Path probe = Files.createTempFile(root, ".probe-", ".tmp");
            Files.deleteIfExists(probe);
            available = true;
            log.info("媒体本地存储就绪 dir={}", root);
        } catch (IOException | RuntimeException e) {
            available = false;
            log.error("媒体本地存储不可用 dir={}（上传将显式失败，不会伪造成功）", root, e);
        }
    }

    @Override
    public String storageType() {
        return "local";
    }

    @Override
    public void store(String objectKey, InputStream in, long sizeBytes) throws IOException {
        Path target = resolve(objectKey);
        Files.createDirectories(target.getParent());
        // 先写临时文件再原子移动：避免半截文件被读到（并发/中断场景）
        Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".part");
        try {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    @Override
    public StoredFile load(String objectKey) throws IOException {
        Path target = resolve(objectKey);
        if (!Files.isRegularFile(target)) {
            return null;
        }
        return new StoredFile(Files.newInputStream(target), Files.size(target));
    }

    @Override
    public boolean delete(String objectKey) throws IOException {
        return Files.deleteIfExists(resolve(objectKey));
    }

    @Override
    public boolean available() {
        return available;
    }

    /**
     * key → 绝对路径，并断言不越界。
     *
     * @throws IOException key 非法（等同于"不存在"，调用方按 404 处理）
     */
    private Path resolve(String objectKey) throws IOException {
        if (!MediaKeyRules.isSafeRelativeKey(objectKey)) {
            throw new IOException("非法媒体 key");
        }
        Path target = root.resolve(objectKey).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("媒体 key 越界");
        }
        return target;
    }
}
