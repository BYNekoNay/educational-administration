package com.pzhu.eduadmin.modules.exam.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.service.ExamService;
import com.pzhu.eduadmin.modules.file.service.FileStorageService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 家长端「考级与证书」查询。
 *
 * <p>越权防护：</p>
 * <ul>
 *   <li>列表/详情均校验家长-学员绑定；</li>
 *   <li>证书文件下载独立成端点并校验「该报名记录属于该学员」，避免拼 URL 越权下载他人证书；
 *       文件名经 {@link FileStorageService#resolveForRead} 白名单校验（32位hex+受信扩展名）。</li>
 * </ul>
 */
@RestController
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentExamController {

    private final ExamService examService;
    private final ParentStudentMapper parentStudentMapper;
    private final FileStorageService fileStorageService;

    /** 孩子的考级报名列表：项目名、成绩、证书编号、发证状态与时间 */
    @GetMapping("/api/parent/students/{studentId}/exams")
    public Result<List<ExamSignup>> childExams(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        return Result.success(examService.listByStudent(studentId));
    }

    /**
     * 在线预览/下载孩子的电子证书（inline 输出，图片直接显示、PDF 内嵌预览）。
     * 三重校验：家长绑定 → 报名属于该学员 → 文件名白名单。
     */
    @GetMapping("/api/parent/students/{studentId}/exams/{signupId}/certificate")
    public ResponseEntity<Resource> childExamCertificate(@PathVariable Long studentId,
                                                         @PathVariable Long signupId) throws IOException {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        ExamSignup signup = examService.listByStudent(studentId).stream()
                .filter(s -> s.getId().equals(signupId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(403, "该考级报名不属于该学员"));
        // INC-140：撤销发证等于证书作废。必须在读取文件之前判定撤销态并返回 410，
        // 否则（配合 revokeCertificate 已清空文件地址）家长只会看到一个语义模糊的 404。
        if (Integer.valueOf(2).equals(signup.getCertificateStatus())) {
            throw new BusinessException(410, "该证书已被撤销，不再有效");
        }
        String url = signup.getCertificateFileUrl();
        if (url == null || url.isBlank()) {
            throw new BusinessException(404, "该考级尚未颁发证书");
        }
        if (!url.startsWith("/api/files/")) {
            throw new BusinessException(400, "证书文件路径非法");
        }
        Path path = fileStorageService.resolveForRead(url.substring("/api/files/".length()));
        String contentType = Files.probeContentType(path);
        MediaType mediaType = contentType == null
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(contentType);
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(path));
    }

    private void checkParentBinding(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
    }
}
