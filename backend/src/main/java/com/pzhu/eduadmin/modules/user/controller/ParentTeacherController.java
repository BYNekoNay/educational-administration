package com.pzhu.eduadmin.modules.user.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.user.dto.ParentTeacherProfileVO;
import com.pzhu.eduadmin.modules.user.service.TeacherPublicProfileService;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 家长端教师公开档案（只读）。
 * <p>需要家长登录；仅返回公开字段，教师未开启对外展示或已离职时返回 404。
 */
@RestController
@RequestMapping("/api/parent/teachers")
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentTeacherController {

    private final TeacherPublicProfileService teacherPublicProfileService;

    @GetMapping("/{id}")
    public Result<ParentTeacherProfileVO> getProfile(@PathVariable Long id) {
        return Result.success(teacherPublicProfileService.getPublicProfile(id));
    }
}
