package com.pzhu.eduadmin.modules.attendance.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.dto.AdjustRequestVO;
import com.pzhu.eduadmin.modules.schedule.dto.AdjustSlotVO;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.service.MakeupService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/teacher")
@RequiredArgsConstructor
public class TeacherAttendanceController {

    private final AttendanceService attendanceService;
    private final ScheduleService scheduleService;
    private final LeaveRequestService leaveRequestService;
    private final ParentNotifyService parentNotifyService;
    private final MakeupService makeupService;
    private final LessonCompletionService lessonCompletionService;

    // 「我的课次」按登录人 id 作为 teacherId 查询：管理员调用只会命中自己的课次（恒空），
    // 属于误导性空结果，因此只放行教师本人。管理端课表使用 /api/edu/schedules。
    @GetMapping({"/lessons", "/schedules"})
    @RequireRole({"TEACHER"})
    public Result<PageResult> myLessons(PageQuery query,
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo) {
        Long teacherId = CurrentUserHolder.get().getUserId();
        return Result.success(PageResult.of(attendanceService.pageTeacherLessons(teacherId,
                (int) query.getPageNum(), (int) query.getPageSize(), dateFrom, dateTo)));
    }

    @GetMapping("/today-lessons")
    @RequireRole({"TEACHER"})
    public Result<List<ScheduleLesson>> todayLessons() {
        Long teacherId = CurrentUserHolder.get().getUserId();
        return Result.success(attendanceService.getTodayLessons(teacherId));
    }

    @GetMapping("/lessons/{lessonId}/students")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<ClassStudent>> lessonStudents(@PathVariable Long lessonId) {
        attendanceService.checkTeacherLessonOwnership(lessonId);
        return Result.success(attendanceService.getLessonStudents(lessonId));
    }

    @GetMapping("/lessons/{lessonId}/attendances")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<Attendance>> lessonAttendances(@PathVariable Long lessonId) {
        attendanceService.checkTeacherLessonOwnership(lessonId);
        return Result.success(attendanceService.getByLessonId(lessonId));
    }

    // ========== 插班补课名单 / 完成（V25） ==========

    /** 本节插班补课学员：待补课 + 已完成，供教师独立签到，不进入正常考勤名单 */
    @GetMapping("/lessons/{lessonId}/makeups")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<MakeupVO>> lessonMakeups(@PathVariable Long lessonId) {
        attendanceService.checkTeacherLessonOwnership(lessonId);
        return Result.success(makeupService.listByTargetSchedule(lessonId));
    }

    /** 教师完成插班补课：仅改 makeup_lesson 0→1，绝不触碰考勤/课时账户 */
    @PutMapping("/makeups/{id}/complete")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<MakeupVO> completeMakeup(@PathVariable Long id) {
        MakeupVO makeup = makeupService.getMakeup(id);
        if (makeup.getTargetScheduleId() == null) {
            throw new com.pzhu.eduadmin.common.BusinessException(409, "补课记录缺少目标课次，无法完成");
        }
        ScheduleLesson lesson = scheduleService.getLessonById(makeup.getTargetScheduleId());
        if (lesson == null) {
            throw new com.pzhu.eduadmin.common.BusinessException(404, "补课目标课次不存在");
        }
        LoginUser user = CurrentUserHolder.get();
        if ("TEACHER".equals(user.getRoleCode())
                && !java.util.Objects.equals(user.getUserId(), lesson.getTeacherId())) {
            throw new com.pzhu.eduadmin.common.BusinessException(403, "该补课课次不属于您，无法操作");
        }
        MakeupVO completed = makeupService.completeMakeup(id, user.getUserId());
        parentNotifyService.notifyMakeupCompleted(completed);
        return Result.success(completed);
    }

    @PostMapping("/lessons/{lessonId}/complete")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<ScheduleLesson> completeLesson(@PathVariable Long lessonId) {
        // 教师只能结自己授课的课次；管理员不受限
        attendanceService.checkTeacherLessonOwnership(lessonId);
        return Result.success(lessonCompletionService.confirmComplete(lessonId));
    }

    @PostMapping("/lessons/{lessonId}/attendances")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<Attendance>> batchSubmit(@PathVariable Long lessonId,
                                                 @RequestBody List<Attendance> list) {
        // 教师课次归属校验 + 批量大小限制
        attendanceService.checkTeacherLessonOwnership(lessonId);
        if (list == null || list.isEmpty()) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "考勤列表不能为空");
        }
        if (list.size() > 100) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "单次批量考勤不能超过100条");
        }
        if (list.stream().anyMatch(java.util.Objects::isNull)) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "考勤列表不能包含空记录");
        }
        // Mass assignment protection: 剥离服务端控制字段（与 AdminAttendanceController.submit 一致）
        for (com.pzhu.eduadmin.modules.attendance.entity.Attendance a : list) {
            a.setId(null);
            a.setCreateTime(null);
            a.setUpdateTime(null);
        }
        List<Attendance> results = attendanceService.batchSubmit(lessonId, list);
        // batchSubmit 事务已提交（返回即 commit），逐条对扣课时场景通知家长；失败仅记日志
        for (Attendance a : results) {
            parentNotifyService.notifyAttendance(a);
        }
        return Result.success(results);
    }

    @GetMapping("/adjust-requests")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<AdjustRequestVO>> myAdjustRequests(PageQuery query) {
        Long teacherId = CurrentUserHolder.get().getUserId();
        return Result.success(PageResult.of(scheduleService.pageTeacherAdjustRequests(teacherId,
                (int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PostMapping({"/schedules/{lessonId}/adjust-requests", "/lessons/{lessonId}/adjust-requests"})
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<ScheduleAdjustRequest> createMyAdjustRequest(@PathVariable Long lessonId,
                                                                @Valid @RequestBody ScheduleAdjustRequest request) {
        // 校验课次归属，防止教师对非自己授课的课次提交调课申请
        attendanceService.checkTeacherLessonOwnership(lessonId);
        // Mass assignment protection: strip server-controlled fields
        request.setId(null);
        request.setAuditorId(null);
        request.setAuditRemark(null);
        request.setCreateTime(null);
        request.setUpdateTime(null);
        request.setIsDeleted(null);
        request.setLessonId(lessonId);
        request.setApplicantId(CurrentUserHolder.get().getUserId());
        request.setStatus(1);
        // leave_id 仅由教师请假批量代课服务写入，禁止客户端伪造来源
        request.setLeaveId(null);
        return Result.success(scheduleService.createAdjustRequest(request));
    }

    /**
     * 调课可选时段：只返回真正可调的时段（教师、原教室、本班、学员、教室预约均无冲突），
     * 教师端不再自行猜测「空闲」，从源头上避免提交一条审批必拒的申请。
     */
    @GetMapping("/lessons/{lessonId}/adjust-slots")
    @RequireRole({"TEACHER"})
    public Result<List<AdjustSlotVO>> adjustSlots(@PathVariable Long lessonId,
                                                   @RequestParam
                                                   @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
                                                   java.time.LocalDate date) {
        attendanceService.checkTeacherLessonOwnership(lessonId);
        return Result.success(scheduleService.listAdjustSlots(lessonId, date));
    }

    // ========== 请假审批 ==========

    @GetMapping("/leave-requests")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<LeaveRequest>> myLeaveRequests(PageQuery query) {
        Long teacherId = CurrentUserHolder.get().getUserId();
        return Result.success(PageResult.of(leaveRequestService.pageByTeacher(teacherId,
                (int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PutMapping("/leave-requests/{id}/revoke")
    @RequireRole({"TEACHER"})
    public Result<LeaveRequest> revokeLeaveRequest(@PathVariable Long id,
                                                  @RequestBody(required = false) Map<String, Object> body) {
        Object reasonObj = body != null ? body.get("reason") : null;
        String reason = reasonObj != null ? reasonObj.toString().trim() : null;
        if (reason == null || reason.isEmpty()) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能为空");
        }
        if (reason.length() > 200) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能超过200字");
        }
        return Result.success(leaveRequestService.revokeApprovalByTeacher(id,
                CurrentUserHolder.get().getUserId(), reason));
    }

    @PutMapping("/leave-requests/{id}/audit")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<LeaveRequest> auditLeaveRequest(@PathVariable Long id,
                                                   @RequestBody Map<String, Object> body) {
        // 安全类型转换，防止客户端传入字符串类型导致 ClassCastException
        Object statusObj = body.get("status");
        Integer status = null;
        if (statusObj instanceof Number) {
            status = ((Number) statusObj).intValue();
        } else if (statusObj instanceof String) {
            try { status = Integer.parseInt((String) statusObj); } catch (NumberFormatException ignored) {}
        }
        if (status == null || (status != 2 && status != 3)) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "审核状态只能为 2(通过) 或 3(驳回)");
        }
        Object remarkObj = body.get("remark");
        String remark = remarkObj != null ? String.valueOf(remarkObj) : "";
        LeaveRequest audited = leaveRequestService.auditByTeacher(id, status,
                CurrentUserHolder.get().getUserId(), remark);
        // 审核事务已提交，通知提交请假的家长；失败仅记日志
        parentNotifyService.notifyLeaveAudit(audited);
        return Result.success(audited);
    }
}
