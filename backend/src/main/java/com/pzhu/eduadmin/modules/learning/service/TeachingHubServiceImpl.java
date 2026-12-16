package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.learning.dto.TeachingHomeworkVO;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.mapper.StudentGrowthReportMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 教学成果中心（V26）：管理端全校作业巡检、课堂瞬间监管、成长报告监管。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeachingHubServiceImpl implements TeachingHubService {

    private final HomeworkMapper homeworkMapper;
    private final HomeworkSubmissionMapper submissionMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final CourseMapper courseMapper;
    private final UserMapper userMapper;
    private final ClassMomentMapper classMomentMapper;
    private final StudentGrowthReportMapper growthReportMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService operationLogService;

    @Override
    public Page<TeachingHomeworkVO> pageHomeworks(int pageNum, int pageSize, Long classId, Long courseId,
                                                  Long teacherId, String keyword) {
        Set<Long> lessonIds = resolveLessonIds(classId, courseId);
        if (lessonIds != null && lessonIds.isEmpty()) {
            return emptyPage(pageNum, pageSize);
        }

        LambdaQueryWrapper<Homework> wrapper = new LambdaQueryWrapper<>();
        if (teacherId != null) {
            wrapper.eq(Homework::getTeacherId, teacherId);
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(Homework::getContent, keyword.trim());
        }
        if (lessonIds != null) {
            wrapper.in(Homework::getLessonId, lessonIds);
        }
        wrapper.orderByDesc(Homework::getCreateTime).orderByDesc(Homework::getId);
        Page<Homework> page = homeworkMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        if (page.getRecords().isEmpty()) {
            return new Page<TeachingHomeworkVO>(page.getCurrent(), page.getSize(), page.getTotal())
                    .setRecords(Collections.emptyList());
        }

        Set<Long> recordLessonIds = page.getRecords().stream()
                .map(Homework::getLessonId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ScheduleLesson> lessons = recordLessonIds.isEmpty() ? Map.of()
                : scheduleLessonMapper.selectBatchIds(recordLessonIds).stream()
                .collect(Collectors.toMap(ScheduleLesson::getId, Function.identity(), (a, b) -> a));
        Set<Long> classIds = lessons.values().stream().map(ScheduleLesson::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> classes = classIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, Function.identity(), (a, b) -> a));
        Set<Long> courseIds = classes.values().stream().map(ClassGroup::getCourseId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> courseNames = courseIds.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
        Set<Long> teacherIds = page.getRecords().stream().map(Homework::getTeacherId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        Map<Long, Long> classStudentCounts = classIds.isEmpty() ? Map.of()
                : classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .in(ClassStudent::getClassId, classIds)
                        .eq(ClassStudent::getStatus, 1))
                .stream().collect(Collectors.groupingBy(ClassStudent::getClassId, Collectors.counting()));

        Set<Long> homeworkIds = page.getRecords().stream().map(Homework::getId).collect(Collectors.toSet());
        List<HomeworkSubmission> submissions = homeworkIds.isEmpty() ? List.of()
                : submissionMapper.selectList(new LambdaQueryWrapper<HomeworkSubmission>()
                        .in(HomeworkSubmission::getHomeworkId, homeworkIds));
        Map<Long, List<HomeworkSubmission>> submissionsByHomework = submissions.stream()
                .collect(Collectors.groupingBy(HomeworkSubmission::getHomeworkId));

        List<TeachingHomeworkVO> rows = new ArrayList<>(page.getRecords().size());
        for (Homework homework : page.getRecords()) {
            TeachingHomeworkVO vo = new TeachingHomeworkVO();
            vo.setId(homework.getId());
            vo.setLessonId(homework.getLessonId());
            vo.setTeacherId(homework.getTeacherId());
            vo.setTeacherName(homework.getTeacherId() != null
                    ? teacherNames.getOrDefault(homework.getTeacherId(), "") : "");
            vo.setContent(homework.getContent());
            vo.setAttachmentUrl(homework.getAttachmentUrl());
            vo.setDeadline(homework.getDeadline());
            vo.setCreateTime(homework.getCreateTime());
            ScheduleLesson lesson = homework.getLessonId() != null
                    ? lessons.get(homework.getLessonId()) : null;
            if (lesson != null) {
                vo.setClassId(lesson.getClassId());
                ClassGroup group = classes.get(lesson.getClassId());
                if (group != null) {
                    vo.setClassName(group.getClassName());
                    vo.setCourseId(group.getCourseId());
                    vo.setCourseName(courseNames.getOrDefault(group.getCourseId(), ""));
                }
                vo.setExpectedCount(classStudentCounts.getOrDefault(lesson.getClassId(), 0L).intValue());
            }
            List<HomeworkSubmission> list = submissionsByHomework.getOrDefault(homework.getId(), List.of());
            int submitted = list.size();
            int pending = (int) list.stream().filter(s -> Integer.valueOf(1).equals(s.getStatus())).count();
            int reviewed = (int) list.stream().filter(s -> Integer.valueOf(2).equals(s.getStatus())).count();
            vo.setSubmittedCount(submitted);
            vo.setPendingReviewCount(pending);
            vo.setReviewedCount(reviewed);
            vo.setSubmitRate(round1(vo.getExpectedCount() > 0
                    ? Math.min(100.0, submitted * 100.0 / vo.getExpectedCount()) : 0.0));
            rows.add(vo);
        }
        Page<TeachingHomeworkVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(rows);
        return result;
    }

    @Override
    public Page<ClassMoment> pageMoments(int pageNum, int pageSize, Long classId, Long teacherId, Integer status) {
        LambdaQueryWrapper<ClassMoment> wrapper = new LambdaQueryWrapper<>();
        if (classId != null) wrapper.eq(ClassMoment::getClassId, classId);
        if (teacherId != null) wrapper.eq(ClassMoment::getTeacherId, teacherId);
        if (status != null) wrapper.eq(ClassMoment::getStatus, status);
        wrapper.orderByDesc(ClassMoment::getCreateTime).orderByDesc(ClassMoment::getId);
        Page<ClassMoment> page = classMomentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillMomentNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void hideMoment(Long id, Long operatorId) {
        ClassMoment moment = classMomentMapper.selectById(id);
        if (moment == null) {
            throw new BusinessException(404, "课堂瞬间不存在");
        }
        moment.setStatus(2);
        classMomentMapper.updateById(moment);
        try {
            operationLogService.log("教学成果中心", "下架课堂瞬间（id=" + id + "）", "CLASS_MOMENT", id);
        } catch (Exception e) {
            log.warn("课堂瞬间下架操作日志写入失败: {}", e.getMessage());
        }
    }

    @Override
    public Page<StudentGrowthReport> pageGrowthReports(int pageNum, int pageSize, Integer status,
                                                       Integer periodType, Long studentId, String keyword) {
        LambdaQueryWrapper<StudentGrowthReport> wrapper = new LambdaQueryWrapper<>();
        if (status != null) wrapper.eq(StudentGrowthReport::getStatus, status);
        if (periodType != null) wrapper.eq(StudentGrowthReport::getPeriodType, periodType);
        if (studentId != null) wrapper.eq(StudentGrowthReport::getStudentId, studentId);
        if (keyword != null && !keyword.isBlank()) {
            List<Long> studentIds = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                            .like(Student::getName, keyword.trim()))
                    .stream().map(Student::getId).collect(Collectors.toList());
            if (studentIds.isEmpty()) {
                return emptyGrowthPage(pageNum, pageSize);
            }
            wrapper.in(StudentGrowthReport::getStudentId, studentIds);
        }
        wrapper.orderByDesc(StudentGrowthReport::getPeriodStart).orderByDesc(StudentGrowthReport::getId);
        Page<StudentGrowthReport> page = growthReportMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillStudentNames(page.getRecords());
        return page;
    }

    /** classId/courseId 过滤转换为 lessonId 集合；null 表示不限制。 */
    private Set<Long> resolveLessonIds(Long classId, Long courseId) {
        Set<Long> allowedClassIds = null;
        if (courseId != null) {
            allowedClassIds = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                            .eq(ClassGroup::getCourseId, courseId))
                    .stream().map(ClassGroup::getId).collect(Collectors.toCollection(HashSet::new));
        }
        if (classId != null) {
            if (allowedClassIds != null && !allowedClassIds.contains(classId)) {
                return Set.of();
            }
            allowedClassIds = Set.of(classId);
        }
        if (allowedClassIds == null) {
            return null;
        }
        if (allowedClassIds.isEmpty()) {
            return Set.of();
        }
        return scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, allowedClassIds))
                .stream().map(ScheduleLesson::getId).collect(Collectors.toCollection(HashSet::new));
    }

    private void fillMomentNames(List<ClassMoment> moments) {
        if (moments == null || moments.isEmpty()) return;
        Set<Long> classIds = moments.stream().map(ClassMoment::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> classNames = classIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, ClassGroup::getClassName, (a, b) -> a));
        Set<Long> teacherIds = moments.stream().map(ClassMoment::getTeacherId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        for (ClassMoment m : moments) {
            m.setClassName(m.getClassId() != null ? classNames.getOrDefault(m.getClassId(), "") : "");
            m.setTeacherName(m.getTeacherId() != null ? teacherNames.getOrDefault(m.getTeacherId(), "") : "");
        }
    }

    private void fillStudentNames(List<StudentGrowthReport> reports) {
        if (reports == null || reports.isEmpty()) return;
        Set<Long> studentIds = reports.stream().map(StudentGrowthReport::getStudentId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = studentIds.isEmpty() ? Map.of()
                : studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
        for (StudentGrowthReport report : reports) {
            report.setStudentName(names.getOrDefault(report.getStudentId(), ""));
        }
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private Page<TeachingHomeworkVO> emptyPage(int pageNum, int pageSize) {
        return new Page<TeachingHomeworkVO>(pageNum, pageSize, 0).setRecords(Collections.emptyList());
    }

    private Page<StudentGrowthReport> emptyGrowthPage(int pageNum, int pageSize) {
        return new Page<StudentGrowthReport>(pageNum, pageSize, 0).setRecords(Collections.emptyList());
    }
}
