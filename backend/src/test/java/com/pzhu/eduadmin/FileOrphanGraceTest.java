package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.file.entity.FileAsset;
import com.pzhu.eduadmin.modules.file.mapper.FileAssetMapper;
import com.pzhu.eduadmin.modules.file.service.FileOrphanCleaner;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * INC-155：孤儿文件清理的「释放保留期」。
 *
 * <p>INC-111 让已释放归属（{@code is_deleted=1}）的文件进入清理范围，这是对的；
 * 但清理判据只有磁盘 mtime。合同附件往往是「八天前上传、今天才因退班释放」，
 * 当晚 03:30 就会被删掉，而退费单被全部驳回时报名又会恢复回来，快照里指向的附件已经没了。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("孤儿文件释放保留期")
class FileOrphanGraceTest {

    @TempDir
    Path uploadRoot;

    @Mock private FileStorageService fileStorageService;
    @Mock private FileAssetMapper fileAssetMapper;

    @BeforeAll
    static void initLambdaCache() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), FileAsset.class);
    }

    private FileOrphanCleaner cleaner() {
        return new FileOrphanCleaner(fileStorageService, fileAssetMapper);
    }

    /** 造一个「磁盘上已经放了 10 天」的文件。 */
    private Path tenDaysOldFile(String name) throws IOException {
        Path file = uploadRoot.resolve(name);
        Files.write(file, "x".getBytes());
        Files.setLastModifiedTime(file,
                FileTime.from(Instant.now().minus(10, ChronoUnit.DAYS)));
        return file;
    }

    private FileAsset releasedAsset(String storedName, LocalDateTime releaseTime) {
        FileAsset asset = new FileAsset();
        asset.setStoredName(storedName);
        asset.setIsDeleted(1);
        asset.setUpdateTime(releaseTime);
        return asset;
    }

    @Test
    @DisplayName("刚释放（未满 7 天）的附件即使 mtime 很旧也暂不删除")
    void releasedWithinGrace_kept() throws IOException {
        Path file = tenDaysOldFile("contract_scan.pdf");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        // 第一次查询：仍有效的登记（不含该文件）；第二次查询：已释放归属，释放时间=现在
        when(fileAssetMapper.selectList(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(releasedAsset("contract_scan.pdf", LocalDateTime.now())));

        cleaner().cleanOrphanFiles();

        assertThat(Files.exists(file)).isTrue();
    }

    @Test
    @DisplayName("释放也已超过 7 天的孤儿文件才真正删除")
    void releasedBeyondGrace_deleted() throws IOException {
        Path file = tenDaysOldFile("contract_old.pdf");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        when(fileAssetMapper.selectList(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(releasedAsset("contract_old.pdf", LocalDateTime.now().minusDays(10))));

        cleaner().cleanOrphanFiles();

        assertThat(Files.exists(file)).isFalse();
    }

    @Test
    @DisplayName("从未登记过的真孤儿文件按 mtime 判定，超期即删（不回归）")
    void neverRegistered_oldFileDeleted() throws IOException {
        Path file = tenDaysOldFile("stray_tmp.png");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        when(fileAssetMapper.selectList(any())).thenReturn(List.of());

        cleaner().cleanOrphanFiles();

        assertThat(Files.exists(file)).isFalse();
    }

    @Test
    @DisplayName("V50：超期未绑定业务的上传登记标软删并进入释放保留期")
    void expiredUnboundUpload_softDeletedAndGraceKept() throws IOException {
        Path file = tenDaysOldFile("abandoned_form.png");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        FileAsset unbound = new FileAsset();
        unbound.setId(99L);
        unbound.setStoredName("abandoned_form.png");
        unbound.setBizType(null);
        unbound.setCreateTime(LocalDateTime.now().minusDays(10));
        unbound.setIsDeleted(0);
        when(fileAssetMapper.selectList(any()))
                .thenReturn(List.of(unbound))
                .thenReturn(List.of());
        when(fileAssetMapper.update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class)))
                .thenReturn(1);

        cleaner().cleanOrphanFiles();

        org.mockito.Mockito.verify(fileAssetMapper)
                .update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
        // 先软删释放配额，磁盘文件按释放后保留期暂留
        assertThat(Files.exists(file)).isTrue();
    }

    @Test
    @DisplayName("仍在宽限期内的未绑定上传不软删、不删除")
    void unboundWithinGrace_kept() throws IOException {
        Path file = tenDaysOldFile("fresh_form.png");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        FileAsset unbound = new FileAsset();
        unbound.setId(100L);
        unbound.setStoredName("fresh_form.png");
        unbound.setBizType(null);
        unbound.setCreateTime(LocalDateTime.now().minusDays(2));
        unbound.setIsDeleted(0);
        when(fileAssetMapper.selectList(any()))
                .thenReturn(List.of(unbound))
                .thenReturn(List.of());

        cleaner().cleanOrphanFiles();

        org.mockito.Mockito.verify(fileAssetMapper, org.mockito.Mockito.never())
                .update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
        assertThat(Files.exists(file)).isTrue();
    }

    @Test
    @DisplayName("仍在有效期内的登记文件不动（mtime 再旧也保留）")
    void stillRegistered_kept() throws IOException {
        Path file = tenDaysOldFile("homework_photo.jpg");
        when(fileStorageService.getUploadRoot()).thenReturn(uploadRoot);
        FileAsset active = new FileAsset();
        active.setStoredName("homework_photo.jpg");
        active.setBizType(com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK);
        active.setCreateTime(LocalDateTime.now().minusDays(10));
        active.setIsDeleted(0);
        when(fileAssetMapper.selectList(any()))
                .thenReturn(List.of(active))
                .thenReturn(List.of());

        cleaner().cleanOrphanFiles();

        assertThat(Files.exists(file)).isTrue();
    }
}
