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

    /** 仍有效的报名状态：1待审核 / 2待缴费 / 3已完成（4已拒绝 / 5已失效 / 6已退费 视为作废）。 */
    private static final List<Integer> ACTIVE_ENROLLMENT_STATUS = List.of(1, 2, 3);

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
        // INC-28：同一学员同一课程可能有多条报名（续费/重报/已退费），原实现只取最新一条，
        // 一旦最新那条是「已退费/已失效」的旧单，就会拿它去比对合同 → 换班级后误判未签署，
        // 或者反过来用已废报名上的合同放行。这里只认仍有效的报名（1待审核/2待缴费/3已完成）。
        List<Enrollment> activeEnrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                .in(Enrollment::getStudentId, studentIds)
                .eq(Enrollment::getCourseId, courseId)
                .in(Enrollment::getStatus, ACTIVE_ENROLLMENT_STATUS));
        Map<Long, List<Long>> studentEnrollmentIds = activeEnrollments.stream()
                .filter(e -> e.getStudentId() != null)
                .collect(Collectors.groupingBy(Enrollment::getStudentId,
                        Collectors.mapping(Enrollment::getId, Collectors.toList())));
        if (studentEnrollmentIds.isEmpty()) {
            return;
        }
        Set<Long> signedEnrollments = signedEnrollmentIds(
                studentEnrollmentIds.values().stream().flatMap(List::stream).collect(Collectors.toList()));
        // 学员任一条有效报名已签署即视为已签署（同一课程多单共享课时，合同只需要一份）
        List<Long> unsignedStudentIds = studentEnrollmentIds.entrySet().stream()
                .filter(e -> e.getValue().stream().noneMatch(signedEnrollments::contains))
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
        // INC-28：只看仍有效的报名，避免用已退费/已失效旧单上的合同蒙混过关
        List<Enrollment> enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, studentId)
                .eq(Enrollment::getCourseId, courseId)
                .in(Enrollment::getStatus, ACTIVE_ENROLLMENT_STATUS));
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
