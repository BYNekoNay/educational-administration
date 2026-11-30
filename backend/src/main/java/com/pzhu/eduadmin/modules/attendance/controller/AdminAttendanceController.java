package com.pzhu.eduadmin.modules.attendance.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu")
@RequiredArgsConstructor
@RequirePermission({"menu:attendance"})
public class AdminAttendanceController {

    private final AttendanceService attendanceService;
    private final ParentNotifyService parentNotifyService;

    @GetMapping("/attendances")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<Attendance>> list(PageQuery query,
            @RequestParam(required = false) Long lessonId) {
        return Result.success(PageResult.of(attendanceService.page((int) query.getPageNum(), (int) query.getPageSize(),
                query.getSortField(), query.getSortOrder(), lessonId)));
    }

    @GetMapping("/attendances/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Attendance> get(@PathVariable Long id) {
        Attendance attendance = attendanceService.getById(id);
        if (attendance == null) {
            throw new BusinessException(404, "考勤记录不存在");
        }
        return Result.success(attendance);
    }

    @PostMapping("/attendances")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Attendance> submit(@Valid @RequestBody Attendance attendance) {
        // 防止客户端传入已有id/时间戳（mass assignment保护）
        attendance.setId(null);
        attendance.setCreateTime(null);
        attendance.setUpdateTime(null);
        Attendance saved = attendanceService.submit(attendance);
        // submit 事务已提交（返回即 commit），扣课时场景通知家长；失败仅记日志
        parentNotifyService.notifyAttendance(saved);
        return Result.success(saved);
    }

    /**
     * 显式声明不支持删除（审计留痕口径，见 docs/09-接口规范.md §8.2）。
     * 考勤联动课时流水，事后更正一律走「人工调整课时」（source_type=5 流水留痕）。
     * 无此方法时 Spring 返回 405「请使用 [GET]」，业务语义不清；显式 400 提示让接口自解释。
     */
    @DeleteMapping("/attendances/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Void> delete(@PathVariable Long id) {
        throw new BusinessException(400, "考勤不支持删除，事后更正请使用人工调整课时功能");
    }
}
