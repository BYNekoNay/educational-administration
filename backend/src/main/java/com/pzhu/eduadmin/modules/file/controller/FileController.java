package com.pzhu.eduadmin.modules.file.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@RestController
@RequiredArgsConstructor
public class FileController {

    private final FileStorageService fileStorageService;
    private final FileAssetService fileAssetService;

    @PostMapping("/api/files/upload")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "TEACHER", "PARENT"})
    public Result<Map<String, String>> upload(@RequestParam("file") MultipartFile file) {
        // PARENT：作业提交附件与家长端场景需要（10MB 上限 + 类型/魔数白名单由 FileStorageService 强制）
        LoginUser user = CurrentUserHolder.get();
        // INC-46：先校验配额再落盘，避免超额文件已写进磁盘才被拒
        if (user != null) {
            fileAssetService.assertQuota(user.getUserId(), file == null ? 0 : file.getSize());
        }
        String url = fileStorageService.store(file);
        // E2：登记归属（owner=当前登录用户），供下载时做行级鉴权
        String storedName = FileAssetService.storedNameOf(url);
        if (storedName != null && user != null) {
            fileAssetService.register(storedName,
                    file.getOriginalFilename(), file.getContentType(), file.getSize(), user.getUserId());
        }
        return Result.success(Map.of(
                "url", url,
                "originalName", file.getOriginalFilename() == null ? "" : file.getOriginalFilename()));
    }

    /**
     * 受保护文件下载。
     *
     * <p>鉴权失败必须写真实 HTTP 403（不能抛 BusinessException：GlobalExceptionHandler
     * 会包装成 HTTP 200 + code=403，浏览器/验收脚本无法据此判断失败）。</p>
     */
    @GetMapping("/api/files/{fileName:.+}")
    public ResponseEntity<Resource> download(@PathVariable String fileName,
                                             HttpServletResponse response) throws IOException {
        LoginUser user = CurrentUserHolder.get();
        if (!fileAssetService.canRead(fileName, user)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":403,\"message\":\"无权访问该文件\",\"data\":null}");
            return null;
        }
        Path path = fileStorageService.resolveForRead(fileName);
        String contentType = Files.probeContentType(path);
        MediaType mediaType = contentType == null
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(contentType);
        com.pzhu.eduadmin.modules.file.entity.FileAsset asset = fileAssetService.findByStoredName(fileName);
        String disposition = resolveContentDisposition(fileName, contentType, asset);
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(path));
    }

    /**
     * 图片等可安全内联预览的类型返回 inline；Word（doc/docx）与用户上传的 PDF
     * 强制 attachment，避免浏览器插件/脚本上下文直接渲染不可信文档。
     */
    private String resolveContentDisposition(String storedName,
                                             String contentType,
                                             com.pzhu.eduadmin.modules.file.entity.FileAsset asset) {
        String lowerType = contentType == null ? "" : contentType.toLowerCase();
        String originalName = asset != null && asset.getOriginalName() != null
                ? asset.getOriginalName().toLowerCase() : "";
        String lowerStored = storedName == null ? "" : storedName.toLowerCase();
        boolean word = lowerType.contains("msword")
                || lowerType.contains("wordprocessingml")
                || originalName.endsWith(".doc") || originalName.endsWith(".docx")
                || lowerStored.endsWith(".doc") || lowerStored.endsWith(".docx");
        boolean uploadedPdf = (lowerType.contains("application/pdf")
                || originalName.endsWith(".pdf") || lowerStored.endsWith(".pdf"))
                && asset != null && asset.getOwnerUserId() != null;
        if (!word && !uploadedPdf) {
            return "inline";
        }
        String disposition = "attachment";
        if (asset != null && asset.getOriginalName() != null && !asset.getOriginalName().isBlank()) {
            String encoded = java.net.URLEncoder.encode(asset.getOriginalName(),
                    java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
            disposition += "; filename*=UTF-8''" + encoded;
        }
        return disposition;
    }
}
