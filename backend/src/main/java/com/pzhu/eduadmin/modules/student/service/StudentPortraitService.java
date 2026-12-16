package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.learning.service.GrowthReportService;
import com.pzhu.eduadmin.modules.learning.service.LearningService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 学员 360° 画像聚合读服务（只读）。
 *
 * <p>管理端学员详情页一次拉全量、按 Tab 懒渲染，避免为每个 Tab 新增一套
 * 「按学员过滤」的分页接口。单学员的记录量有界（报名/账户/最近 50 条流水等），
 * 因此不做分页，全部按 id 倒序截断。</p>
 */
@Service
@RequiredArgsConstructor
public class StudentPortraitService {

    private static final int RECENT_LIMIT = 50;

    private final StudentService studentService;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final LessonFlowMapper lessonFlowMapper;
    private final AttendanceMapper attendanceMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final MakeupLessonMapper makeupLessonMapper;
    private final ExamSignupMapper examSignupMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final LearningService learningService;
    private final GrowthReportService growthReportService;

    public Map<String, Object> loadPortrait(Long studentId) {
        Student student = studentService.getStudentById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }

        // 在读班级（class_student.status=1）
        List<ClassStudent> memberships = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1));
        Set<Long> classIds = memberships.stream().map(ClassStudent::getClassId).collect(Collectors.toSet());
        Map<Long, ClassGroup> classMap = classIds.isEmpty() ? Collections.emptyMap()
                : classGroupMapper.selectBatchIds(classIds).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));

        List<Enrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getStudentId, studentId)
                        .orderByDesc(Enrollment::getId)
                        .last("LIMIT " + RECENT_LIMIT));
        List<LessonAccount> accounts = lessonAccountMapper.selectList(
                new LambdaQueryWrapper<LessonAccount>().eq(LessonAccount::getStudentId, studentId));
        List<LessonFlow> flows = lessonFlowMapper.selectList(
                new LambdaQueryWrapper<LessonFlow>()
                        .eq(LessonFlow::getStudentId, studentId)
                        .orderByDesc(LessonFlow::getId)
                        .last("LIMIT " + RECENT_LIMIT));
        List<Attendance> attendances = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>()
                        .eq(Attendance::getStudentId, studentId)
                        .orderByDesc(Attendance::getId)
                        .last("LIMIT " + RECENT_LIMIT));
        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new LambdaQueryWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getStudentId, studentId)
                        .orderByDesc(LeaveRequest::getId)
                        .last("LIMIT " + RECENT_LIMIT));
        List<MakeupLesson> makeups = makeupLessonMapper.selectList(
                new LambdaQueryWrapper<MakeupLesson>()
                        .eq(MakeupLesson::getStudentId, studentId)
                        .orderByDesc(MakeupLesson::getId)
                        .last("LIMIT " + RECENT_LIMIT));
        List<ExamSignup> exams = examSignupMapper.selectList(
                new LambdaQueryWrapper<ExamSignup>()
                        .eq(ExamSignup::getStudentId, studentId)
                        .orderByDesc(ExamSignup::getId));

        // 课程名映射（班级、报名、课时账户共用；绕过 @TableLogic 兼容已软删课程）
        Set<Long> courseIds = new java.util.HashSet<>();
        classMap.values().forEach(c -> courseIds.add(c.getCourseId()));
        enrollments.forEach(e -> courseIds.add(e.getCourseId()));
        accounts.forEach(a -> courseIds.add(a.getCourseId()));
        courseIds.remove(null);
        Map<Long, String> courseNames = courseIds.isEmpty() ? Collections.emptyMap()
                : courseMapper.selectNamesByIdsIncludeDeleted(courseIds).stream()
                        .collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(),
                                m -> (String) m.get("name"), (a, b) -> a));

        // 报名可能关联非在读/已软删班级，单独查班级名，避免历史报名 className 为空
        Set<Long> enrollmentClassIds = enrollments.stream().map(Enrollment::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> classNames = new HashMap<>();
        classMap.forEach((id, cg) -> classNames.put(id, cg.getClassName()));
        if (!enrollmentClassIds.isEmpty()) {
            for (Map<String, Object> row : classGroupMapper.selectClassNamesByIdsIncludeDeleted(enrollmentClassIds)) {
                classNames.put(((Number) row.get("id")).longValue(), (String) row.get("class_name"));
            }
        }

        // 考勤关联课次信息（日期/时段/班级/课程）
        Set<Long> lessonIds = attendances.stream().map(Attendance::getLessonId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Map<String, Object>> lessonInfo = new HashMap<>();
        if (!lessonIds.isEmpty()) {
            // 绕过 @TableLogic 查询已软删课次，并用同口径班级/课程名补齐补课、软删课程的考勤展示
            List<ScheduleLesson> lessons = scheduleLessonMapper.selectByIdsIncludeDeleted(lessonIds);
            Set<Long> lessonClassIds = lessons.stream().map(ScheduleLesson::getClassId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, String> lessonClassNames = new HashMap<>();
            Map<Long, String> lessonCourseNames = new HashMap<>();
            if (!lessonClassIds.isEmpty()) {
                for (Map<String, Object> row : classGroupMapper.selectClassNamesByIdsIncludeDeleted(lessonClassIds)) {
                    lessonClassNames.put(((Number) row.get("id")).longValue(), (String) row.get("class_name"));
                }
                for (Map<String, Object> row : classGroupMapper.selectCourseNamesByIdsIncludeDeleted(lessonClassIds)) {
                    lessonCourseNames.put(((Number) row.get("id")).longValue(), (String) row.get("name"));
                }
            }
            for (ScheduleLesson l : lessons) {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("lessonDate", l.getLessonDate());
                info.put("startTime", l.getStartTime());
                info.put("endTime", l.getEndTime());
                info.put("className", lessonClassNames.getOrDefault(l.getClassId(), ""));
                info.put("courseName", lessonCourseNames.getOrDefault(l.getClassId(), ""));
                lessonInfo.put(l.getId(), info);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("student", student);
        result.put("parents", studentService.listBoundParents(studentId));
        result.put("classes", buildClassRows(memberships, classMap, courseNames));
        result.put("enrollments", buildEnrollmentRows(enrollments, classNames, courseNames));
        result.put("lessonAccounts", buildAccountRows(accounts, courseNames));
        result.put("lessonFlows", flows);
        result.put("attendances", attendances);
        result.put("lessonInfo", lessonInfo);
        result.put("leaves", leaves);
        result.put("makeups", makeups);
        result.put("exams", exams);
        result.put("homeworks", learningService.getHomeworksByStudentId(studentId));
        result.put("learningRecords", learningService.getRecordsByStudentId(studentId));
        result.put("growthReports", growthReportService.listForPortrait(studentId));
        result.put("statusLogs", studentService.getStatusLogs(studentId));
        return result;
    }

    private List<Map<String, Object>> buildClassRows(List<ClassStudent> memberships,
                                                     Map<Long, ClassGroup> classMap,
                                                     Map<Long, String> courseNames) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ClassStudent cs : memberships) {
            ClassGroup cg = classMap.get(cs.getClassId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("classId", cs.getClassId());
            row.put("className", cg != null ? cg.getClassName() : "");
            row.put("courseName", cg != null ? courseNames.getOrDefault(cg.getCourseId(), "") : "");
            row.put("joinTime", cs.getJoinTime());
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> buildEnrollmentRows(List<Enrollment> enrollments,
                                                          Map<Long, String> classNames,
                                                          Map<Long, String> courseNames) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Enrollment e : enrollments) {
            String className = e.getClassId() != null ? classNames.getOrDefault(e.getClassId(), "") : "";
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", e.getId());
            row.put("courseName", courseNames.getOrDefault(e.getCourseId(), ""));
            row.put("className", className);
            row.put("status", e.getStatus());
            row.put("auditRemark", e.getAuditRemark());
            row.put("holdExpireTime", e.getHoldExpireTime());
            row.put("createTime", e.getCreateTime());
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> buildAccountRows(List<LessonAccount> accounts, Map<Long, String> courseNames) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LessonAccount a : accounts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("courseName", courseNames.getOrDefault(a.getCourseId(), ""));
            row.put("totalLessons", a.getTotalLessons());
            row.put("remainingLessons", a.getRemainingLessons());
            row.put("expireDate", a.getExpireDate());
            rows.add(row);
        }
        return rows;
    }
}
