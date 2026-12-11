package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.learning.dto.ClassMomentCreateRequest;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.security.LoginUser;

import java.util.List;

/** 课堂瞬间（V21） */
public interface ClassMomentService {

    /** 教师发布瞬间（client_token 幂等；成功后回填图片 file_asset 归属） */
    ClassMoment create(ClassMomentCreateRequest request, LoginUser user);

    /** 教师/管理端分页查询（教师只看自己发布的） */
    Page<ClassMoment> pageForTeacher(LoginUser user, Long classId, Long lessonId, int pageNum, int pageSize);

    /** 隐藏瞬间（仅发布教师或管理端） */
    void hide(Long id, LoginUser user);

    /** 家长端：学员当前在读班级的已发布瞬间（status=1） */
    List<ClassMoment> listForParentStudent(Long studentId);

    /** 家长端分页：学员当前在读班级的已发布瞬间，按发布时间倒序 */
    Page<ClassMoment> pageForParentStudent(Long studentId, int pageNum, int pageSize);
}
