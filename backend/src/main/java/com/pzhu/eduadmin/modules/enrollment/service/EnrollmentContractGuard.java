package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 报名合同强约束（P2）。
 *
 * <p>由系统参数 {@code enrollment.contract_required} 控制，<b>默认关闭</b>；
 * 开启后：班级存在未签署合同的活跃学员时禁止排课（开班），未签署合同的学员禁止记到课考勤（上课）。</p>
 */
@Component
@RequiredArgsConstructor
public class EnrollmentContractGuard {

    private final SysConfigService sysConfigService;
    private final ClassStudentMapper classStudentMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final EnrollmentContractMapper contractMapper;
    private final StudentMapper studentMapper;

    /** 合同强约束是否开启（默认关闭）。 */
    public boolean required() {
        return sysConfigService.getBoolean("enrollment.contract_required", false);
    }

    /**
     * 排课/开班前校验：班级当前活跃学员必须都有已签署(2)/已归档(3)的报名合同。
     * 未找到报名记录的学员视为历史脏数据，跳过（不因数据缺失阻断排课）。
     */
    public void assertClassSigned(Long classId, Long courseId) {
        if (!required() || classId == null || courseId == null) {
            return;
        }
        List<ClassStudent> active = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classId)
                .eq(ClassStudent::getStatus, 1));
        Set<Long> studentIds = active.stream().map(ClassStudent::getStudentId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (studentIds.isEmpty()) {
            return;
        }
        Map<Long, Long> studentEnrollment = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                        .in(Enrollment::getStudentId, studentIds)
                        .eq(Enrollment::getCourseId, courseId)
                        .orderByDesc(Enrollment::getId))
                .stream().collect(Collectors.toMap(Enrollment::getStudentId, Enrollment::getId, (a, b) -> a));
        if (studentEnrollment.isEmpty()) {
            return;
        }
        Set<Long> signedEnrollments = signedEnrollmentIds(studentEnrollment.values());
        List<Long> unsignedStudentIds = studentEnrollment.entrySet().stream()
                .filter(e -> !signedEnrollments.contains(e.getValue()))
                .map(Map.Entry::getKey).collect(Collectors.toList());
        if (unsignedStudentIds.isEmpty()) {
            return;
        }
        Map<Long, String> names = studentMapper.selectBatchIds(unsignedStudentIds).stream()
                .collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
        String list = unsignedStudentIds.stream()
                .map(id -> names.getOrDefault(id, "学员" + id))
                .collect(Collectors.joining("、"));
        throw new BusinessException(409, "以下学员未签署报名合同，无法开班/排课：" + list);
    }

    /** 上课（考勤）前校验：该学员该课程必须有已签署(2)/已归档(3)的报名合同。 */
    public void assertStudentSigned(Long studentId, Long courseId) {
        if (!required() || studentId == null || courseId == null) {
            return;
        }
        List<Enrollment> enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, studentId)
                .eq(Enrollment::getCourseId, courseId));
        if (enrollments.isEmpty()) {
            return;
        }
        Set<Long> enrollmentIds = enrollments.stream().map(Enrollment::getId).collect(Collectors.toSet());
        if (signedEnrollmentIds(enrollmentIds).isEmpty()) {
            throw new BusinessException(409, "该学员尚未签署报名合同，无法记到课/上课，请先归档合同");
        }
    }

    private Set<Long> signedEnrollmentIds(java.util.Collection<Long> enrollmentIds) {
        if (enrollmentIds == null || enrollmentIds.isEmpty()) {
            return Collections.emptySet();
        }
        return contractMapper.selectList(new LambdaQueryWrapper<EnrollmentContract>()
                        .in(EnrollmentContract::getEnrollmentId, new ArrayList<>(enrollmentIds))
                        .in(EnrollmentContract::getStatus, List.of(2, 3)))
                .stream().map(EnrollmentContract::getEnrollmentId).collect(Collectors.toSet());
    }
}
