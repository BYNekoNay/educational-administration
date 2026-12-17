package com.pzhu.eduadmin.modules.student.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.common.excel.ImportResult;
import com.pzhu.eduadmin.modules.student.dto.ParentBindingVO;
import com.pzhu.eduadmin.modules.student.dto.ResumeRequest;
import com.pzhu.eduadmin.modules.student.dto.SuspendRequest;
import com.pzhu.eduadmin.modules.student.dto.TransferRequest;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.entity.StudentStatusLog;
import com.pzhu.eduadmin.modules.student.service.StudentImportService;
import com.pzhu.eduadmin.modules.student.service.StudentPortraitService;
import com.pzhu.eduadmin.modules.student.service.StudentService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/edu/students")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
@RequirePermission({"menu:student"})
public class StudentController {

    private final StudentService studentService;
    private final StudentPortraitService studentPortraitService;
    private final StudentImportService studentImportService;
    private final ParentNotifyService parentNotifyService;
    private final com.pzhu.eduadmin.modules.attendance.service.AttendanceService attendanceService;

    @GetMapping
    public Result<PageResult<Student>> list(PageQuery query,
                                            @RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) Long classId,
                                            @RequestParam(required = false) Long teacherId) {
        return Result.success(PageResult.of(studentService.pageStudents((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), status, classId, teacherId, query.getSortField(), query.getSortOrder())));
    }

    @GetMapping("/{id}")
    public Result<Student> get(@PathVariable Long id) {
        Student student = studentService.getStudentById(id);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        return Result.success(student);
    }

    @PostMapping
    public Result<Student> create(@Valid @RequestBody Student student) {
        // Mass assignment protection: strip server-controlled fields
        student.setId(null);
        student.setStatus(null);
        // 停课时间只属于 status=2 的既有学员，新增时必须清空，避免前端残留字段落库
        student.setSuspendedAt(null);
        student.setIsDeleted(null);
        student.setCreateTime(null);
        student.setUpdateTime(null);
        return Result.success(studentService.createStudent(student));
    }

    @PutMapping("/{id}")
    public Result<Student> update(@PathVariable Long id, @RequestBody Student student) {
        student.setId(id);
        // Mass assignment protection: strip server-controlled fields
        student.setIsDeleted(null);
        student.setCreateTime(null);
        student.setUpdateTime(null);
        return Result.success(studentService.updateStudent(student));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        studentService.deleteStudent(id);
        return Result.success();
    }

    @GetMapping("/parent-options")
    public Result<List<User>> parentOptions() {
        return Result.success(studentService.listParentOptions());
    }

    @PostMapping("/bind-parent")
    public Result<Void> bindParent(@RequestBody ParentStudent parentStudent) {
        // Mass assignment protection: strip server-controlled fields
        parentStudent.setId(null);
        parentStudent.setCreateTime(null);
        studentService.bindParent(parentStudent);
        return Result.success();
    }

    /** 学员 360° 画像：基本信息 + 家长 + 在读班级 + 报名/课时/考勤/请假/补课/考级/异动 */
    @GetMapping("/{id}/portrait")
    public Result<java.util.Map<String, Object>> portrait(@PathVariable Long id) {
        return Result.success(studentPortraitService.loadPortrait(id));
    }

    /** 学员出勤趋势（按月聚合 attendance + schedule_lesson），权限同本控制器 menu:student */
    @GetMapping("/{id}/attendance-trend")
    public Result<List<java.util.Map<String, Object>>> attendanceTrend(
            @PathVariable Long id,
            @RequestParam(defaultValue = "6") int months) {
        if (studentService.getStudentById(id) == null) {
            throw new BusinessException(404, "学员不存在");
        }
        return Result.success(attendanceService.listStudentAttendanceTrend(id, months));
    }

    @GetMapping("/{id}/parents")
    public Result<List<ParentBindingVO>> boundParents(@PathVariable Long id) {
        return Result.success(studentService.listBoundParents(id));
    }

    @DeleteMapping("/{id}/parents/{parentUserId}")
    public Result<Void> unbindParent(@PathVariable Long id, @PathVariable Long parentUserId) {
        studentService.unbindParent(id, parentUserId);
        return Result.success();
    }

    @PostMapping("/{id}/transfer")
    public Result<java.util.Map<String, Object>> transfer(@PathVariable Long id,
                                                           @RequestParam Long targetClassId,
                                                           @RequestParam(required = false) Long fromClassId) {
        return Result.success(studentService.transferStudent(id, targetClassId, fromClassId));
    }

    @PostMapping("/{id}/withdraw")
    public Result<java.util.Map<String, Object>> withdraw(@PathVariable Long id) {
        java.util.Map<String, Object> result = studentService.withdrawStudent(id);
        // A4：退班为事务内服务（返回即提交），通知学员绑定家长；失败仅记日志
        Object detail = result != null ? result.get("message") : null;
        parentNotifyService.notifyStudentWithdrawn(id, detail != null ? detail.toString() : null);
        return Result.success(result);
    }

    // ==================== 学员生命周期（V18） ====================

    /** 停课：仅在读学员；写异动日志；事务提交后通知家长 */
    @PostMapping("/{id}/suspend")
    public Result<StudentStatusLog> suspend(@PathVariable Long id, @Valid @RequestBody SuspendRequest request) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        StudentStatusLog log = studentService.suspendStudent(id, request, operatorId);
        parentNotifyService.notifyStudentLifecycle(log);
        return Result.success(log);
    }

    /** 复课：仅停课学员；顺延课时有效期；写异动日志；事务提交后通知家长 */
    @PostMapping("/{id}/resume")
    public Result<StudentStatusLog> resume(@PathVariable Long id, @Valid @RequestBody ResumeRequest request) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        StudentStatusLog log = studentService.resumeStudent(id, request, operatorId);
        parentNotifyService.notifyStudentLifecycle(log);
        return Result.success(log);
    }

    /** 同课程转班：复用既有转班校验 + 学员级排课冲突检测；写异动日志；事务提交后通知家长 */
    @PostMapping("/{id}/transfer-class")
    public Result<StudentStatusLog> transferClass(@PathVariable Long id, @Valid @RequestBody TransferRequest request) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        StudentStatusLog log = studentService.transferClass(id, request, operatorId);
        parentNotifyService.notifyStudentLifecycle(log);
        return Result.success(log);
    }

    /** 异动记录（管理端） */
    @GetMapping("/{id}/status-logs")
    public Result<List<StudentStatusLog>> statusLogs(@PathVariable Long id) {
        return Result.success(studentService.getStatusLogs(id));
    }

    // ---- Excel 批量导入（V3 收官批次）----

    /** 学员导入模板下载（标准 .xlsx，含表头与示例行） */
    @GetMapping("/import-template")
    public void importTemplate(HttpServletResponse response) throws IOException {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        String fileName = URLEncoder.encode("学员导入模板.xlsx", StandardCharsets.UTF_8);
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + fileName);
        response.getOutputStream().write(studentImportService.generateTemplate());
    }

    /** 学员批量导入：合法行落库，非法行返回行号与原因 */
    @PostMapping("/import")
    public Result<ImportResult> importStudents(@RequestParam("file") MultipartFile file) {
        return Result.success(studentImportService.importStudents(file));
    }
}
