package com.pzhu.eduadmin.modules.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.mapper.FileAssetMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 上传目录孤儿文件清理（INC-46）。
 *
 * <p>背景：上传接口先落盘再登记归属，业务侧还会「上传后放弃提交」，长期运行会在
 * {@code file.upload-dir} 里堆积没有任何 file_asset 记录的孤儿文件，占满磁盘且无人清理。</p>
 *
 * <p>策略：每天 03:30 扫描上传根目录，删除<b>既没有 file_asset 记录、且最后修改时间超过 7 天</b>
 * 的文件。7 天缓冲是为了不误删「正在填表、还没提交业务」的临时附件。</p>
 *
 * <p>INC-155 追加：曾被登记过、后来因业务删除被 {@code releaseBiz} 释放（{@code is_deleted=1}）的文件，
 * 除磁盘 mtime 外还要满足「释放同样超过保留期」才删——这类文件的 mtime 可能远早于释放时点，
 * 只看 mtime 会在释放当晚就删掉，而退班/退费驳回等反向流程还可能把业务记录恢复回来。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileOrphanCleaner {

    /** 孤儿文件保留期（天）：给"上传后未提交"的表单留出容错窗口。 */
    private static final long GRACE_DAYS = 7;

    private final FileStorageService fileStorageService;
    private final FileAssetMapper fileAssetMapper;

    @Scheduled(cron = "0 30 3 * * ?", zone = "Asia/Shanghai")
    public void cleanOrphanFiles() {
        Path root = fileStorageService.getUploadRoot();
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        Set<String> registered;
        java.util.Map<String, Instant> releasedAt;
        try {
            // INC-111：只把「仍有效的登记行」算作在用。FileAsset 没有配 @TableLogic，
            // 原先 selectList 会把已释放归属（is_deleted=1）的行也当成注册，
            // 于是业务对象删除后这些物理文件永远不会被清理，越积越多。
            registered = fileAssetMapper.selectList(new LambdaQueryWrapper<FileAsset>()
                            .select(FileAsset::getStoredName)
                            .and(w -> w.ne(FileAsset::getIsDeleted, 1).or().isNull(FileAsset::getIsDeleted)))
                    .stream().map(FileAsset::getStoredName).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            // INC-155：已释放归属的文件需要一个「释放后保留期」，不能只看磁盘 mtime。
            // 上传于 8 天前的合同附件，今天才因退班被 releaseBiz 释放，归属行被置 is_deleted=1，
            // 而 03:30 的清理只看 mtime（已超 7 天）就会当晚把它删掉；随后
            // restoreWithdrawIfFullyRejected（退费单被全部驳回）又把报名恢复回来，
            // 快照里指向的附件已经不存在——家长翻历史记录时合同打不开，且无法追回。
            // 因此以释放行的更新时间作为释放时点，释放未满保留期的文件不删。
            releasedAt = new java.util.HashMap<>();
            for (FileAsset released : fileAssetMapper.selectList(new LambdaQueryWrapper<FileAsset>()
                    .select(FileAsset::getStoredName, FileAsset::getUpdateTime)
                    .eq(FileAsset::getIsDeleted, 1))) {
                if (released.getStoredName() == null) {
                    continue;
                }
                Instant at = released.getUpdateTime() != null
                        ? released.getUpdateTime().atZone(java.time.ZoneId.systemDefault()).toInstant()
                        : Instant.now();
                releasedAt.merge(released.getStoredName(), at, (a, b) -> a.isAfter(b) ? a : b);
            }
        } catch (Exception e) {
            // 查不到登记表就不动手，宁可留着也不能误删在用附件
            log.warn("孤儿文件清理跳过：读取 file_asset 失败 {}", e.getMessage());
            return;
        }
        Instant threshold = Instant.now().minus(GRACE_DAYS, ChronoUnit.DAYS);
        int removed = 0;
        int keptInGrace = 0;
        try (Stream<Path> files = Files.list(root)) {
            for (Path path : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String name = path.getFileName().toString();
                if (registered.contains(name)) {
                    continue;
                }
                Instant released = releasedAt.get(name);
                if (released != null && released.isAfter(threshold)) {
                    keptInGrace++; // 刚释放，仍在保留期内
                    continue;
                }
                try {
                    if (Files.getLastModifiedTime(path).toInstant().isAfter(threshold)) {
                        continue;
                    }
                    Files.deleteIfExists(path);
                    removed++;
                } catch (IOException e) {
                    log.warn("删除孤儿文件失败: {} → {}", name, e.getMessage());
                }
            }
        } catch (IOException e) {
            log.warn("扫描上传目录失败: {}", e.getMessage());
            return;
        }
        if (removed > 0 || keptInGrace > 0) {
            log.info("孤儿文件清理完成：删除 {} 个未登记且超过 {} 天的文件，{} 个因处于释放保留期暂留",
                    removed, GRACE_DAYS, keptInGrace);
        }
    }
}