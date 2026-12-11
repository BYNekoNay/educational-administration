package com.pzhu.eduadmin.modules.user.service;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.user.dto.ParentTeacherProfileVO;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 家长端教师公开档案读取。
 * <p>可见性规则：role=TEACHER、账号启用、未到离职日、且教师本人开启对外展示。
 * 返回对象只包含公开字段，禁止携带手机号/账号/薪资等内部信息。
 */
@Service
@RequiredArgsConstructor
public class TeacherPublicProfileService {

    public static final String ROLE_TEACHER = "TEACHER";

    private final UserMapper userMapper;
    private final UserService userService;

    /** 教师是否在家长端可见（在职 + 开启对外展示） */
    public boolean isPublic(User teacher) {
        if (teacher == null || !ROLE_TEACHER.equals(teacher.getRoleCode())) {
            return false;
        }
        if (!Integer.valueOf(1).equals(teacher.getStatus())) {
            return false;
        }
        if (!Integer.valueOf(1).equals(teacher.getTeacherPublic())) {
            return false;
        }
        LocalDate leaveDate = teacher.getLeaveDate();
        return leaveDate == null || leaveDate.isAfter(LocalDate.now());
    }

    /** 家长端读取教师介绍；不可见时返回 404，避免暴露教师是否存在 */
    public ParentTeacherProfileVO getPublicProfile(Long teacherId) {
        if (teacherId == null) {
            throw new BusinessException(404, "教师不存在");
        }
        User teacher = userMapper.selectById(teacherId);
        if (!isPublic(teacher)) {
            throw new BusinessException(404, "教师不存在");
        }
        return toPublicProfile(teacher);
    }

    /** 将教师实体转换为公开 VO（调用方需自行确认可见性） */
    public ParentTeacherProfileVO toPublicProfile(User teacher) {
        ParentTeacherProfileVO vo = new ParentTeacherProfileVO();
        vo.setId(teacher.getId());
        vo.setRealName(teacher.getRealName());
        vo.setAvatarUrl(teacher.getTeacherAvatarUrl());
        vo.setTeachingYears(teacher.getTeacherYears());
        vo.setEducation(teacher.getTeacherEducation());
        vo.setQualification(teacher.getTeacherQualification());
        vo.setTeachingStyle(teacher.getTeacherStyle());
        vo.setHonors(teacher.getTeacherHonors());
        vo.setBio(teacher.getTeacherBio());

        userService.fillTeachersSpecialties(List.of(teacher));
        if (teacher.getSpecialties() != null) {
            vo.setSpecialties(teacher.getSpecialties().stream()
                    .map(Course::getName)
                    .filter(Objects::nonNull)
                    .toList());
        }
        return vo;
    }
}
