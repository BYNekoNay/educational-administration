package com.pzhu.eduadmin.modules.learning.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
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

import java.util.List;
import java.util.Map;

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

    @GetMapping("/parent/students/{studentId}/growth-reports")
    @RequireRole("PARENT")
    public Result<List<StudentGrowthReport>> childReports(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
        return Result.success(growthReportService.listByStudent(studentId, true));
    }

    /** 教师只能操作自己授课班级的学员；管理端放行 */
    private void requireTeacherAccess(LoginUser user, Long studentId) {
        if (user != null && "TEACHER".equals(user.getRoleCode())) {
            learningService.verifyTeacherStudentAccess(user.getUserId(), studentId);
        }
    }
}
