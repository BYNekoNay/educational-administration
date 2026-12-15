package com.pzhu.eduadmin.common;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;

/**
 * 「学员是否在班」归属校验公共件（增量审计 A5）。
 *
 * <p>考勤、作业提交/批改、补课、班级管理等入口都需要判断
 * {@code class_student(status=1)} 是否存在，原实现各写一份 count 查询，
 * 报文与状态口径容易漂移（例如某入口漏掉 status=1 判断，已退班学员仍可就提交）。
 * 统一到这里，只保留文案差异。</p>
 *
 * <p>刻意做成静态工具 + 传入 Mapper 的形式：不改任何 Service 的构造器，
 * 既有手工 new 的单测零改动即可编译。</p>
 */
public final class ClassMembership {

    private ClassMembership() {
    }

    /** 学员是否在该班在读（class_student.status=1）。 */
    public static boolean isInClass(ClassStudentMapper classStudentMapper, Long studentId, Long classId) {
        if (classStudentMapper == null || studentId == null || classId == null) {
            return false;
        }
        Long enrolled = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getStudentId, studentId)
                .eq(ClassStudent::getClassId, classId)
                .eq(ClassStudent::getStatus, 1));
        return enrolled != null && enrolled > 0;
    }

    /** 不在班则抛 403，message 由调用方给出（各入口文案不同，避免改变既有接口契约）。 */
    public static void assertInClass(ClassStudentMapper classStudentMapper,
                                     Long studentId, Long classId, String message) {
        if (!isInClass(classStudentMapper, studentId, classId)) {
            throw new BusinessException(403, message);
        }
    }
}