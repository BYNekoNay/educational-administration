package com.pzhu.eduadmin.modules.learning.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportBatchGenerateRequest;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentDraftVO;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentRequest;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportGenerateRequest;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportRegenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.service.GrowthReportService;
import com.pzhu.eduadmin.modules.learning.service.LearningService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 阶段成长报告（V21）。
 * <p>教师端（含教务/超管查询）挂在 /api/teacher/growth-reports；家长端仅可见已发布报告。
 * 教师角色逐学员做授课归属校验（LearningService.verifyTeacherStudentAccess）。</p>
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class GrowthReportController {

    private final GrowthReportService growthReportService;
    private final LearningService learningService;
    private final ParentNotifyService parentNotifyService;
    private final ParentStudentMapper parentStudentMapper;

    @PostMapping("/teacher/growth-reports")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> generate(@Valid @RequestBody GrowthReportGenerateRequest request) {
        LoginUser user = CurrentUserHolder.get();
        requireTeacherAccess(user, request.getStudentId());
        StudentGrowthReport report = growthReportService.generate(request,
                "TEACHER".equals(user.getRoleCode()) ? user.getUserId() : null);
        return Result.success(report);
    }

    /**
     * 批量生成成长报告：逐条复用单条生成逻辑，单条失败不影响其他记录。
     * 权限与单条生成一致（教师逐学员校验授课归属）；template 非空时写入报告总评（teacher_comment）。
     */
    @PostMapping("/teacher/growth-reports/batch-generate")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<BatchResult> batchGenerate(@Valid @RequestBody GrowthReportBatchGenerateRequest request) {
        if (request.getStudentIds() == null || request.getStudentIds().isEmpty()) {
            throw new BusinessException(400, "学员ID列表不能为空");
        }
        LoginUser user = CurrentUserHolder.get();
        Long teacherId = "TEACHER".equals(user.getRoleCode()) ? user.getUserId() : null;
        int periodType = request.getPeriodType() != null ? request.getPeriodType() : 1;
        BatchResult result = new BatchResult();
        Set<Long> studentIds = new LinkedHashSet<>(request.getStudentIds());
        // INC-135：批量生成前先数出「本周期报告已发布」的学员数。
        // 已发布行不再被静默重算覆盖，而是单独计数跳过，由前端拿这个数量做二次确认
        // （教师一次点 20 个学员，其中 5 个已发布时必须知道自己要动的是已发布内容）。
        List<Long> publishedStudents = new ArrayList<>();
        for (Long studentId : studentIds) {
            if (studentId == null) {
                continue;
            }
            // V51：先校验授课归属再查询报告状态，避免教师通过批量接口探测非本人学员是否已发布
            requireTeacherAccess(user, studentId);
            StudentGrowthReport existing = growthReportService.findReport(
                    studentId, periodType, request.getPeriodStart());
            if (existing != null && Integer.valueOf(2).equals(existing.getStatus())) {
                publishedStudents.add(studentId);
            }
        }
        result.setPublishedCount(publishedStudents.size());
        for (Long studentId : studentIds) {
            if (studentId == null) {
                result.fail(null, "学员ID不能为空");
                continue;
            }
            try {
                requireTeacherAccess(user, studentId);
                GrowthReportGenerateRequest generateRequest = new GrowthReportGenerateRequest();
                generateRequest.setStudentId(studentId);
                generateRequest.setPeriodType(periodType);
                generateRequest.setPeriodStart(request.getPeriodStart());
                generateRequest.setPeriodEnd(request.getPeriodEnd());
                StudentGrowthReport report = growthReportService.generate(generateRequest, teacherId);
                if (request.getTemplate() != null && !request.getTemplate().isBlank()) {
                    growthReportService.saveComment(report.getId(), request.getTemplate(), teacherId);
                }
                result.success();
            } catch (Exception e) {
                result.fail(studentId, e.getMessage() != null ? e.getMessage() : "生成失败");
            }
        }
        return Result.success(result);
    }

    @GetMapping("/teacher/growth-reports")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<StudentGrowthReport>> list(@RequestParam(required = false) Long studentId) {
        LoginUser user = CurrentUserHolder.get();
        boolean teacher = "TEACHER".equals(user.getRoleCode());
        if (studentId != null) {
            if (teacher) {
                learningService.verifyTeacherStudentAccess(user.getUserId(), studentId);
            }
            return Result.success(growthReportService.listByStudent(studentId, false));
        }
        return Result.success(growthReportService.listByTeacher(teacher ? user.getUserId() : null));
    }

    /** 教师端选学员：其授课班级的在读学员（生成报告时使用） */
    @GetMapping("/teacher/growth-reports/students")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<Map<String, Object>>> students() {
        LoginUser user = CurrentUserHolder.get();
        if ("TEACHER".equals(user.getRoleCode())) {
            return Result.success(growthReportService.listTeacherStudents(user.getUserId()));
        }
        return Result.success(List.of());
    }

    @GetMapping("/teacher/growth-reports/{id}")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> detail(@PathVariable Long id) {
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(CurrentUserHolder.get(), report.getStudentId());
        return Result.success(report);
    }

    @PostMapping("/teacher/growth-reports/{id}/regenerate")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> regenerate(@PathVariable Long id,
                                                  @Valid @RequestBody GrowthReportRegenerateRequest request) {
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(CurrentUserHolder.get(), report.getStudentId());
        return Result.success(growthReportService.regenerate(id, request.getVersion()));
    }

    @PutMapping("/teacher/growth-reports/{id}/comment")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> saveComment(@PathVariable Long id,
                                                   @Valid @RequestBody GrowthReportCommentRequest request) {
        LoginUser user = CurrentUserHolder.get();
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(user, report.getStudentId());
        return Result.success(growthReportService.saveComment(id, request.getComment(),
                "TEACHER".equals(user.getRoleCode()) ? user.getUserId() : null));
    }

    /** 按六维统计生成总评初稿（只读，不落库；返回初稿 + 命中规则） */
    @GetMapping("/teacher/growth-reports/{id}/comment-draft")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<GrowthReportCommentDraftVO> commentDraft(@PathVariable Long id) {
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(CurrentUserHolder.get(), report.getStudentId());
        return Result.success(growthReportService.generateCommentDraft(id));
    }

    @PutMapping("/teacher/growth-reports/{id}/publish")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> publish(@PathVariable Long id) {
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(CurrentUserHolder.get(), report.getStudentId());
        StudentGrowthReport published = growthReportService.publish(id);
        // 服务事务已提交；dedupeKey 含 reportId + version，重算后二次发布可再次提醒、同版本不重复
        parentNotifyService.notifyGrowthReportPublished(published);
        return Result.success(published);
    }

    /**
     * INC-135：显式撤回发布。已发布报告只能经此入口回到草稿态，
     * 生成/重算动作不再具备静默撤回能力（会直接 409 并引导到这里）。
     * 撤回会通知绑定家长，并写入含原因的严格审计日志。
     */
    @PutMapping("/teacher/growth-reports/{id}/revoke-publish")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<StudentGrowthReport> revokePublish(@PathVariable Long id,
                                                     @RequestBody(required = false) java.util.Map<String, String> body) {
        StudentGrowthReport report = growthReportService.getById(id);
        requireTeacherAccess(CurrentUserHolder.get(), report.getStudentId());
        String reason = body != null ? body.get("reason") : null;
        return Result.success(growthReportService.revokePublish(id, reason));
    }

    @GetMapping("/parent/students/{studentId}/growth-reports")
    @RequireRole("PARENT")
    public Result<com.pzhu.eduadmin.common.PageResult<StudentGrowthReport>> childReports(
            @PathVariable Long studentId, com.pzhu.eduadmin.common.PageQuery query) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
        return Result.success(com.pzhu.eduadmin.common.PageResult.of(growthReportService.pageByStudent(
                studentId, true, (int) query.getPageNum(), (int) query.getPageSize())));
    }

    /** 教师只能操作自己授课班级的学员；管理端放行 */
    private void requireTeacherAccess(LoginUser user, Long studentId) {
        if (user != null && "TEACHER".equals(user.getRoleCode())) {
            learningService.verifyTeacherStudentAccess(user.getUserId(), studentId);
        }
    }
}
