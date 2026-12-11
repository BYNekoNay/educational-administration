package com.pzhu.eduadmin.modules.learning.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.learning.dto.ClassMomentCreateRequest;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.service.ClassMomentService;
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

/** 课堂瞬间（V21）：教师发布/查询/隐藏，家长按孩子所在班级查看。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ClassMomentController {

    private final ClassMomentService classMomentService;
    private final ParentNotifyService parentNotifyService;
    private final ParentStudentMapper parentStudentMapper;

    @PostMapping("/teacher/moments")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<ClassMoment> create(@Valid @RequestBody ClassMomentCreateRequest request) {
        LoginUser user = CurrentUserHolder.get();
        ClassMoment moment = classMomentService.create(request, user);
        // 服务事务已提交（返回即 commit）；sendOnce + dedupeKey 保证幂等重放不重复打扰
        parentNotifyService.notifyClassMoment(moment);
        return Result.success(moment);
    }

    @GetMapping("/teacher/moments")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<ClassMoment>> page(PageQuery query,
                                                @RequestParam(required = false) Long classId,
                                                @RequestParam(required = false) Long lessonId) {
        return Result.success(PageResult.of(classMomentService.pageForTeacher(
                CurrentUserHolder.get(), classId, lessonId,
                (int) query.getPageNum(), (int) query.getPageSize())));
    }

    @DeleteMapping("/teacher/moments/{id}")
    @RequireRole({"TEACHER", "SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Void> hide(@PathVariable Long id) {
        classMomentService.hide(id, CurrentUserHolder.get());
        return Result.success(null);
    }

    @GetMapping("/parent/students/{studentId}/moments")
    @RequireRole("PARENT")
    public Result<PageResult<ClassMoment>> childMoments(@PathVariable Long studentId, PageQuery query) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new com.pzhu.eduadmin.common.BusinessException(403, "无权访问该学员数据");
        }
        return Result.success(PageResult.of(classMomentService.pageForParentStudent(
                studentId, (int) query.getPageNum(), (int) query.getPageSize())));
    }
}
