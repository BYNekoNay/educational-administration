package com.pzhu.eduadmin.modules.course.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.service.CourseService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
public class CourseController {

    private final CourseService courseService;

    // ========== 课程 ==========

    @GetMapping("/courses")
    public Result<PageResult<Course>> listCourses(PageQuery query) {
        return Result.success(PageResult.of(courseService.pageCourses((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), query.getSortField(), query.getSortOrder())));
    }

    @GetMapping("/courses/{id}")
    public Result<Course> getCourse(@PathVariable Long id) {
        Course course = courseService.getCourseById(id);
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        return Result.success(course);
    }

    @PostMapping("/courses")
    @RequirePermission({"menu:course"})
    public Result<Course> createCourse(@Valid @RequestBody Course course) {
        // Mass assignment protection: strip server-controlled fields
        course.setId(null);
        course.setCreateTime(null);
        course.setUpdateTime(null);
        return Result.success(courseService.createCourse(course));
    }

    @PutMapping("/courses/{id}")
    @RequirePermission({"menu:course"})
    public Result<Course> updateCourse(@PathVariable Long id, @Valid @RequestBody Course course) {
        course.setId(id);
        return Result.success(courseService.updateCourse(course));
    }

    @DeleteMapping("/courses/{id}")
    @RequirePermission({"menu:course"})
    public Result<Void> deleteCourse(@PathVariable Long id) {
        courseService.deleteCourse(id);
        return Result.success();
    }

    // ========== 班级 ==========

    @GetMapping("/classes")
    public Result<PageResult<ClassGroup>> listClassGroups(
            PageQuery query,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long courseId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long teacherId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Integer status) {
        return Result.success(PageResult.of(courseService.pageClassGroups(
                (int) query.getPageNum(), (int) query.getPageSize(), query.getKeyword(),
                courseId, teacherId, status, query.getSortField(), query.getSortOrder())));
    }

    @GetMapping("/classes/{id}")
    public Result<ClassGroup> getClassGroup(@PathVariable Long id) {
        ClassGroup classGroup = courseService.getClassGroupById(id);
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        return Result.success(classGroup);
    }

    @PostMapping("/classes")
    @RequirePermission({"menu:class"})
    public Result<ClassGroup> createClassGroup(@Valid @RequestBody ClassGroup classGroup) {
        // Mass assignment protection: strip server-controlled fields
        classGroup.setId(null);
        classGroup.setCreateTime(null);
        classGroup.setUpdateTime(null);
        return Result.success(courseService.createClassGroup(classGroup));
    }

    @PutMapping("/classes/{id}")
    @RequirePermission({"menu:class"})
    public Result<ClassGroup> updateClassGroup(@PathVariable Long id, @RequestBody ClassGroup classGroup) {
        classGroup.setId(id);
        return Result.success(courseService.updateClassGroup(classGroup));
    }

    @DeleteMapping("/classes/{id}")
    @RequirePermission({"menu:class"})
    public Result<Void> deleteClassGroup(@PathVariable Long id) {
        courseService.deleteClassGroup(id);
        return Result.success();
    }

    /**
     * 换任课教师：只改班级与「未完成且未来」的课次，已完成课次与薪资历史不动。
     *
     * @return 被改派的未来课次数
     */
    @PutMapping("/classes/{id}/teacher")
    @RequirePermission({"menu:class"})
    public Result<Integer> transferTeacher(@PathVariable Long id,
                                           @RequestBody java.util.Map<String, Long> body) {
        Long teacherId = body == null ? null : body.get("teacherId");
        if (teacherId == null) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "teacherId 不能为空");
        }
        return Result.success(courseService.transferTeacher(id, teacherId));
    }

    // ========== 班级学员 ==========

    @GetMapping("/classes/{id}/students")
    public Result<PageResult<ClassStudent>> listClassStudents(@PathVariable Long id, PageQuery query) {
        return Result.success(PageResult.of(courseService.pageClassStudents(id, (int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PostMapping("/classes/{id}/students")
    @RequirePermission({"menu:class"})
    public Result<Void> addStudentToClass(@PathVariable Long id, @RequestBody ClassStudent classStudent) {
        // Mass assignment protection: strip server-controlled fields
        classStudent.setId(null);
        classStudent.setCreateTime(null);
        classStudent.setUpdateTime(null);
        classStudent.setStatus(1);
        classStudent.setClassId(id);
        courseService.addStudentToClass(classStudent);
        return Result.success();
    }

    @DeleteMapping("/classes/{id}/students/{studentId}")
    @RequirePermission({"menu:class"})
    public Result<Void> removeStudentFromClass(@PathVariable Long id, @PathVariable Long studentId) {
        courseService.removeStudentFromClass(id, studentId);
        return Result.success();
    }
}
