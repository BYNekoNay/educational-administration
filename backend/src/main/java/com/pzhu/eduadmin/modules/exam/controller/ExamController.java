package com.pzhu.eduadmin.modules.exam.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.exam.dto.ExamBatchCertificateRequest;
import com.pzhu.eduadmin.modules.exam.dto.ExamBatchScoreRequest;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.service.ExamService;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/edu/exams")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
public class ExamController {

    private final ExamService examService;
    private final NotificationService notificationService;
    private final ParentStudentMapper parentStudentMapper;
    private final ParentNotifyService parentNotifyService;

    @GetMapping("/levels")
    public Result<PageResult<ExamLevel>> listExamLevels(PageQuery query) {
        return Result.success(PageResult.of(examService.pageExamLevels((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), query.getSortField(), query.getSortOrder())));
    }

    @GetMapping("/levels/{id}")
    public Result<ExamLevel> getExamLevel(@PathVariable Long id) {
        ExamLevel examLevel = examService.getExamLevelById(id);
        if (examLevel == null) {
            throw new BusinessException(404, "考级不存在");
        }
        return Result.success(examLevel);
    }

    @PostMapping("/levels")
    @RequirePermission({"menu:exam"})
    public Result<ExamLevel> createExamLevel(@Valid @RequestBody ExamLevel examLevel) {
        // Mass assignment protection: strip server-controlled fields
        examLevel.setId(null);
        examLevel.setCreateTime(null);
        examLevel.setUpdateTime(null);
        if (examLevel.getFee() != null && examLevel.getFee().compareTo(java.math.BigDecimal.ZERO) < 0) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "考级费用不能为负数");
        }
        return Result.success(examService.createExamLevel(examLevel));
    }

    @PutMapping("/levels/{id}")
    @RequirePermission({"menu:exam"})
    public Result<ExamLevel> updateExamLevel(@PathVariable Long id, @RequestBody ExamLevel examLevel) {
        examLevel.setId(id);
        // 剥离服务端控制的审计字段，防止客户端覆盖 createTime/updateTime（与 create 保持一致）
        examLevel.setCreateTime(null);
        examLevel.setUpdateTime(null);
        // 与 create 对齐校验——费用不可为负；提供名称时不可为空白（updateById 会写空串）
        if (examLevel.getFee() != null && examLevel.getFee().compareTo(java.math.BigDecimal.ZERO) < 0) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "考级费用不能为负数");
        }
        if (examLevel.getName() != null && examLevel.getName().isBlank()) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "考级项目名称不能为空");
        }
        return Result.success(examService.updateExamLevel(examLevel));
    }

    @DeleteMapping("/levels/{id}")
    @RequirePermission({"menu:exam"})
    public Result<Void> deleteExamLevel(@PathVariable Long id) {
        examService.deleteExamLevel(id);
        return Result.success();
    }

    @GetMapping("/signups")
    public Result<PageResult<ExamSignup>> listExamSignups(PageQuery query,
                                                          @RequestParam(required = false) Long examId) {
        return Result.success(PageResult.of(examService.pageExamSignups((int) query.getPageNum(), (int) query.getPageSize(),
                examId, query.getSortField(), query.getSortOrder())));
    }

    @PostMapping("/signups")
    @RequirePermission({"menu:exam"})
    public Result<ExamSignup> createExamSignup(@Valid @RequestBody ExamSignup signup) {
        ExamSignup result = examService.createExamSignup(signup);
        notifyParents(result);
        return Result.success(result);
    }

    private void notifyParents(ExamSignup signup) {
        try {
            ExamLevel level = examService.getExamLevelById(signup.getExamId());
            String examName = level != null ? level.getName() : "考级";
            // 查学生的所有家长
            java.util.List<Long> parentUserIds = parentStudentMapper.selectList(
                    new LambdaQueryWrapper<ParentStudent>()
                            .eq(ParentStudent::getStudentId, signup.getStudentId()))
                    .stream().map(ParentStudent::getParentUserId).collect(Collectors.toList());
            if (!parentUserIds.isEmpty()) {
                Notification n = new Notification();
                n.setType("EXAM_NOTICE");
                n.setTitle("考级报名通知");
                // 项目名可能已含「考级」（如“中央音乐学院钢琴考级”），避免出现“考级考级”
                String examSuffix = examName.contains("考级") ? "" : "考级";
                n.setContent("学员已报名" + examName + examSuffix);
                n.setRelatedId(signup.getId());
                notificationService.sendToUsers(parentUserIds, n);
            }
        } catch (Exception e) {
            // 记录告警而非静默吞掉，否则通知持续失败（如 DB 异常）无任何可观测性
            log.warn("考级报名通知发送失败, signupId={}", signup.getId(), e);
        }
    }

    @PutMapping("/signups/{id}")
    @RequirePermission({"menu:exam"})
    public Result<ExamSignup> updateExamSignup(@PathVariable Long id, @RequestBody ExamSignup signup) {
        signup.setId(id);
        ExamSignup updated = examService.updateExamSignup(signup);
        // A4：携带成绩的编辑视为成绩录入，通知学员绑定家长（异常隔离，不影响保存）
        if (signup.getScore() != null) {
            try {
                parentNotifyService.notifyExamScore(updated);
            } catch (Exception ignored) {
                // 家长通知失败不影响成绩保存
            }
        }
        return Result.success(updated);
    }

    /**
     * 撤销考级报名（软删除）。已录入成绩或已发证会被 409 拦截并说明原因。
     */
    @DeleteMapping("/signups/{id}")
    @RequirePermission({"menu:exam"})
    public Result<Void> cancelExamSignup(@PathVariable Long id) {
        examService.cancelExamSignup(id);
        return Result.success();
    }

    /**
     * 批量录入成绩：逐条独立处理，单条失败不影响其他。
     * 复用单条编辑逻辑（仅允许 已报名(1)→已考试(2)，或已考试(2) 更新成绩）。
     */
    @PostMapping("/batch-score")
    @RequirePermission({"menu:exam"})
    public Result<BatchResult> batchScore(@RequestBody ExamBatchScoreRequest request) {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new BusinessException(400, "items不能为空");
        }
        BatchResult result = new BatchResult();
        for (ExamBatchScoreRequest.Item item : request.getItems()) {
            Long signupId = item != null ? item.getSignupId() : null;
            if (signupId == null) {
                result.fail(null, "报名ID不能为空");
                continue;
            }
            if (item.getScore() == null) {
                result.fail(signupId, "成绩不能为空");
                continue;
            }
            try {
                ExamSignup req = new ExamSignup();
                req.setId(signupId);
                req.setScore(item.getScore());
                req.setStatus(2);
                ExamSignup updated = examService.updateExamSignup(req);
                // A4：成绩录入后通知学员绑定家长（逐条异常隔离，与发证通知同口径）
                try {
                    parentNotifyService.notifyExamScore(updated);
                } catch (Exception ignored) {
                    // 家长通知失败不影响成绩录入结果
                }
                result.success();
            } catch (Exception e) {
                result.fail(signupId, e.getMessage() != null ? e.getMessage() : "录入成绩失败");
            }
        }
        return Result.success(result);
    }

    /**
     * 批量发证：仅已考试(status=2)的报名可发，逐条独立处理。
     * 复用单条发证逻辑；未填写证书编号时按 CERTyyyyMMdd-报名ID 自动生成。
     */
    @PostMapping("/batch-certificate")
    @RequirePermission({"menu:exam"})
    public Result<BatchResult> batchCertificate(@RequestBody ExamBatchCertificateRequest request) {
        if (request == null || request.getSignupIds() == null || request.getSignupIds().isEmpty()) {
            throw new BusinessException(400, "signupIds不能为空");
        }
        String datePart = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        BatchResult result = new BatchResult();
        for (Long signupId : new java.util.LinkedHashSet<>(request.getSignupIds())) {
            if (signupId == null) {
                result.fail(null, "报名ID不能为空");
                continue;
            }
            try {
                ExamSignup existing = examService.getSignupById(signupId);
                if (existing == null) {
                    result.fail(signupId, "报名记录不存在");
                    continue;
                }
                if (!Integer.valueOf(2).equals(existing.getStatus())) {
                    result.fail(signupId, "仅已考试(2)的报名可批量发证，请先录入成绩");
                    continue;
                }
                // V43：已被撤销的证书（certificateStatus=2）不可通过批量发证静默复活原证书编号
                if (Integer.valueOf(2).equals(existing.getCertificateStatus())) {
                    result.fail(signupId, "该证书已撤销作废，不能批量重新发证；如需重发请单独更换新证书编号");
                    continue;
                }
                String certificateNo = existing.getCertificateNo() != null
                        && !existing.getCertificateNo().isBlank()
                        ? existing.getCertificateNo() : "CERT" + datePart + "-" + signupId;
                ExamSignup issued = examService.issueCertificate(signupId, certificateNo,
                        // INC-143：批量入口支持传入统一的证书电子文件；不传则只发编号，
                        // 家长通知文案会相应用「电子文件待上传」，不再承诺可下载
                        request.getCertificateFileUrl());
                try {
                    parentNotifyService.notifyExamCertIssued(issued);
                } catch (Exception ignored) {
                    // 家长通知失败不影响发证结果
                }
                result.success();
            } catch (Exception e) {
                result.fail(signupId, e.getMessage() != null ? e.getMessage() : "发证失败");
            }
        }
        return Result.success(result);
    }

    /**
     * 颁发/更换电子证书：录入证书编号与证书文件（/api/files/ 上传路径，至少一项），
     * 状态置为 3-已发证并记录发证时间；随后通知学员绑定的家长（异常隔离）。
     * 请求体：{ certificateNo?, certificateFileUrl? }
     */
    @PutMapping("/signups/{id}/certificate")
    @RequirePermission({"menu:exam"})
    public Result<ExamSignup> issueCertificate(@PathVariable Long id,
                                               @RequestBody Map<String, String> body) {
        String certificateNo = body != null ? body.get("certificateNo") : null;
        String certificateFileUrl = body != null ? body.get("certificateFileUrl") : null;
        ExamSignup issued = examService.issueCertificate(id, certificateNo, certificateFileUrl);
        // issueCertificate 为 @Transactional，返回即 commit；通知失败仅记日志
        parentNotifyService.notifyExamCertIssued(issued);
        return Result.success(issued);
    }

    /**
     * 撤销发证：已发证 → 已考试，证书置为失效，公开校验接口同步无效。原因必填。
     * 请求体：{ reason }
     */
    @PostMapping("/signups/{id}/certificate/revoke")
    @RequirePermission({"menu:exam"})
    public Result<ExamSignup> revokeCertificate(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : null;
        if (reason == null || reason.trim().isEmpty()) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能为空");
        }
        if (reason.trim().length() > 200) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能超过200字");
        }
        ExamSignup revoked = examService.revokeCertificate(id, reason.trim());
        // INC-140：撤证等于证书作废（文件已清空、家长端下载 410），必须告知家长
        parentNotifyService.notifyExamCertRevoked(revoked, reason.trim());
        return Result.success(revoked);
    }
}
