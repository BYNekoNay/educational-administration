package com.pzhu.eduadmin.modules.evaluation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluableLessonVO;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluationCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.dto.TeacherEvaluationSummaryVO;
import com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation;
import com.pzhu.eduadmin.modules.evaluation.mapper.LessonEvaluationMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 家长评价与教师评价汇总。 */
@Service
@RequiredArgsConstructor
public class LessonEvaluationService {

    private final LessonEvaluationMapper evaluationMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentMapper studentMapper;
    private final CourseMapper courseMapper;
    private final UserMapper userMapper;
    private final OperationLogService operationLogService;

    /** 考勤校验依赖（缺勤/请假不可评价）；可选以兼容既有单测构造。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceMapper attendanceMapper;

    /** 家长评价列表。 */
    public List<LessonEvaluation> listMine(Long parentUserId, Long studentId) {
        if (studentId != null) {
            assertBinding(parentUserId, studentId);
        }
        List<LessonEvaluation> list = evaluationMapper.selectList(
                new LambdaQueryWrapper<LessonEvaluation>()
                        .eq(LessonEvaluation::getParentUserId, parentUserId)
                        .eq(studentId != null, LessonEvaluation::getStudentId, studentId)
                        .orderByDesc(LessonEvaluation::getId));
        fillDisplay(list);
        return list;
    }

    /** 家长可评价的已结课课次（近 90 天，且未评价）。 */
    public List<EvaluableLessonVO> evaluableLessons(Long parentUserId, Long studentId) {
        assertBinding(parentUserId, studentId);
        List<Long> classIds = classStudentMapper.selectList(
                        new LambdaQueryWrapper<ClassStudent>()
                                .eq(ClassStudent::getStudentId, studentId)
                                .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).filter(Objects::nonNull).distinct().toList();
        if (classIds.isEmpty()) {
            return List.of();
        }
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                        new LambdaQueryWrapper<ScheduleLesson>()
                                .in(ScheduleLesson::getClassId, classIds)
                                .eq(ScheduleLesson::getStatus, 2)
                                .ge(ScheduleLesson::getLessonDate, LocalDate.now().minusDays(90))
                                .le(ScheduleLesson::getLessonDate, LocalDate.now())
                                .orderByDesc(ScheduleLesson::getLessonDate));
        if (lessons.isEmpty()) {
            return List.of();
        }
        // 与 create() 的考勤守卫保持同口径：仅实际到课（到课/迟到）的学员可评价。
        Set<Long> attendedLessonIds = null;
        if (attendanceMapper != null) {
            attendedLessonIds = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                            .eq(Attendance::getStudentId, studentId)
                            .in(Attendance::getLessonId, lessons.stream().map(ScheduleLesson::getId).toList())
                            .in(Attendance::getStatus, 1, 2))
                    .stream().map(Attendance::getLessonId).filter(Objects::nonNull).collect(Collectors.toSet());
        }
        final Set<Long> attended = attendedLessonIds;
        Set<Long> evaluatedLessonIds = evaluationMapper.selectList(
                        new LambdaQueryWrapper<LessonEvaluation>()
                                .eq(LessonEvaluation::getParentUserId, parentUserId)
                                .eq(LessonEvaluation::getStudentId, studentId)
                                .eq(LessonEvaluation::getEvaluationType, 1)
                                .in(LessonEvaluation::getLessonId,
                                        lessons.stream().map(ScheduleLesson::getId).toList()))
                .stream().map(LessonEvaluation::getLessonId).collect(Collectors.toSet());

        Set<Long> lessonClassIds = lessons.stream().map(ScheduleLesson::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> classes = lessonClassIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(lessonClassIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, Function.identity(), (a, b) -> a));
        Set<Long> courseIds = classes.values().stream().map(ClassGroup::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> courseNames = courseIds.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
        Set<Long> teacherIds = lessons.stream().map(ScheduleLesson::getTeacherId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null ? u.getRealName() : u.getUsername(), (a, b) -> a));

        return lessons.stream()
                .filter(l -> attended == null || attended.contains(l.getId()))
                .filter(l -> !evaluatedLessonIds.contains(l.getId()))
                .map(l -> {
                    ClassGroup group = classes.get(l.getClassId());
                    EvaluableLessonVO vo = new EvaluableLessonVO();
                    vo.setLessonId(l.getId());
                    vo.setLessonDate(l.getLessonDate());
                    vo.setClassId(l.getClassId());
                    vo.setClassName(group != null ? group.getClassName() : "");
                    vo.setCourseId(group != null ? group.getCourseId() : null);
                    vo.setCourseName(group != null ? courseNames.getOrDefault(group.getCourseId(), "") : "");
                    vo.setTeacherId(l.getTeacherId());
                    vo.setTeacherName(teacherNames.getOrDefault(l.getTeacherId(), ""));
                    vo.setStartTime(l.getStartTime() != null ? l.getStartTime().toString() : "");
                    vo.setEndTime(l.getEndTime() != null ? l.getEndTime().toString() : "");
                    return vo;
                }).toList();
    }

    /** 家长可选「课程/教师」评价对象（来自学员在班班级）。 */
    public List<EvaluableLessonVO> courseOptions(Long parentUserId, Long studentId) {
        assertBinding(parentUserId, studentId);
        List<ClassStudent> rows = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<ClassGroup> groups = classGroupMapper.selectBatchIds(
                rows.stream().map(ClassStudent::getClassId).filter(Objects::nonNull).distinct().toList());
        Map<Long, String> courseNames = groups.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(groups.stream().map(ClassGroup::getCourseId)
                        .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
        Map<Long, String> teacherNames = groups.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(groups.stream().map(ClassGroup::getTeacherId)
                        .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null ? u.getRealName() : u.getUsername(), (a, b) -> a));
        Map<String, EvaluableLessonVO> distinct = new LinkedHashMap<>();
        for (ClassGroup group : groups) {
            String key = group.getCourseId() + "-" + group.getTeacherId();
            if (distinct.containsKey(key)) continue;
            EvaluableLessonVO vo = new EvaluableLessonVO();
            vo.setClassId(group.getId());
            vo.setClassName(group.getClassName());
            vo.setCourseId(group.getCourseId());
            vo.setCourseName(courseNames.getOrDefault(group.getCourseId(), ""));
            vo.setTeacherId(group.getTeacherId());
            vo.setTeacherName(teacherNames.getOrDefault(group.getTeacherId(), ""));
            distinct.put(key, vo);
        }
        return new ArrayList<>(distinct.values());
    }

    @Transactional(rollbackFor = Exception.class)
    public LessonEvaluation create(Long parentUserId, EvaluationCreateRequest request) {
        if (request == null || request.getRating() == null
                || request.getRating() < 1 || request.getRating() > 5) {
            throw new BusinessException(400, "评分必须为 1-5 星");
        }
        if (request.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        assertBinding(parentUserId, request.getStudentId());
        int type = request.getEvaluationType() != null ? request.getEvaluationType() : 1;
        if (type != 1 && type != 2) {
            throw new BusinessException(400, "评价类型仅支持 1-课次评价、2-课程/教师评价");
        }
        String content = request.getContent() != null ? request.getContent().trim() : null;
        if (content != null && content.length() > 500) {
            throw new BusinessException(400, "评价内容不能超过 500 字");
        }

        LessonEvaluation evaluation = new LessonEvaluation();
        evaluation.setEvaluationType(type);
        evaluation.setParentUserId(parentUserId);
        evaluation.setStudentId(request.getStudentId());
        evaluation.setRating(request.getRating());
        evaluation.setContent(content);
        evaluation.setStatus(1);

        if (type == 1) {
            ScheduleLesson lesson = request.getLessonId() != null
                    ? scheduleLessonMapper.selectById(request.getLessonId()) : null;
            if (lesson == null) {
                throw new BusinessException(404, "课次不存在");
            }
            if (!Integer.valueOf(2).equals(lesson.getStatus())) {
                throw new BusinessException(409, "仅已结课课次可评价");
            }
            assertStudentInLesson(request.getStudentId(), lesson);
            // 后端复核 90 天评价窗口：与 evaluableLessons 查询口径保持一致
            LocalDate lessonDate = lesson.getLessonDate();
            if (lessonDate == null
                    || lessonDate.isBefore(LocalDate.now().minusDays(90))
                    || lessonDate.isAfter(LocalDate.now())) {
                throw new BusinessException(409, "仅近 90 天内已结课课次可评价");
            }
            // 仅实际到课（1-到课 / 2-迟到）可评价；缺勤(4)、请假(3)、未考勤均拦截
            if (attendanceMapper != null) {
                Attendance attendance = attendanceMapper.selectOne(new LambdaQueryWrapper<Attendance>()
                        .eq(Attendance::getLessonId, lesson.getId())
                        .eq(Attendance::getStudentId, request.getStudentId())
                        .last("LIMIT 1"));
                if (attendance == null || attendance.getStatus() == null
                        || (attendance.getStatus() != 1 && attendance.getStatus() != 2)) {
                    throw new BusinessException(409, "仅实际到课（到课/迟到）的学员可评价该课次");
                }
            }
            Long dup = evaluationMapper.selectCount(new LambdaQueryWrapper<LessonEvaluation>()
                    .eq(LessonEvaluation::getParentUserId, parentUserId)
                    .eq(LessonEvaluation::getStudentId, request.getStudentId())
                    .eq(LessonEvaluation::getLessonId, lesson.getId()));
            if (dup != null && dup > 0) {
                throw new BusinessException(409, "该课次已评价，请勿重复提交");
            }
            ClassGroup group = lesson.getClassId() != null ? classGroupMapper.selectById(lesson.getClassId()) : null;
            evaluation.setLessonId(lesson.getId());
            evaluation.setCourseId(group != null ? group.getCourseId() : null);
            evaluation.setTeacherId(lesson.getTeacherId());
        } else {
            if (request.getCourseId() == null) {
                throw new BusinessException(400, "课程ID不能为空");
            }
            Course course = courseMapper.selectById(request.getCourseId());
            if (course == null) {
                throw new BusinessException(404, "课程不存在");
            }
            List<ClassGroup> groups = studentCourseClasses(request.getStudentId(), request.getCourseId());
            if (groups.isEmpty()) {
                throw new BusinessException(403, "该学员未报名此课程，无法评价");
            }
            Long teacherId = request.getTeacherId();
            if (teacherId == null) {
                teacherId = groups.get(0).getTeacherId();
            }
            final Long finalTeacherId = teacherId;
            if (teacherId == null || groups.stream().noneMatch(g -> Objects.equals(g.getTeacherId(), finalTeacherId))) {
                throw new BusinessException(400, "所选教师不是该学员此课程的任课教师");
            }
            Long dup = evaluationMapper.selectCount(new LambdaQueryWrapper<LessonEvaluation>()
                    .eq(LessonEvaluation::getParentUserId, parentUserId)
                    .eq(LessonEvaluation::getStudentId, request.getStudentId())
                    .eq(LessonEvaluation::getEvaluationType, 2)
                    .eq(LessonEvaluation::getCourseId, request.getCourseId())
                    .eq(LessonEvaluation::getTeacherId, teacherId));
            if (dup != null && dup > 0) {
                throw new BusinessException(409, "该课程/教师已评价，请勿重复提交");
            }
            evaluation.setCourseId(request.getCourseId());
            evaluation.setTeacherId(teacherId);
        }
        evaluationMapper.insert(evaluation);
        operationLogService.log("家长评价",
                "提交评价（类型=" + type + "，评分=" + request.getRating() + "，学员=" + request.getStudentId() + "）",
                "LESSON_EVALUATION", evaluation.getId());
        return getWithDisplay(evaluation.getId());
    }

    /**
     * 家长修改自己提交的评价（INC-58）。
     *
     * <p>允许范围：本人提交、且机构尚未回复（reply 为空）。已回复/已审核的评价不允许改动，
     * 否则机构基于旧内容做的回复会与展示内容不符。评分与内容校验口径与创建一致。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public LessonEvaluation updateMine(Long parentUserId, Long id, EvaluationCreateRequest request) {
        LessonEvaluation evaluation = evaluationMapper.selectById(id);
        if (evaluation == null) {
            throw new BusinessException(404, "评价不存在");
        }
        if (!Objects.equals(evaluation.getParentUserId(), parentUserId)) {
            throw new BusinessException(403, "无权修改他人评价");
        }
        if (Integer.valueOf(0).equals(evaluation.getStatus())) {
            throw new BusinessException(409, "该评价已被机构隐藏，不能修改");
        }
        if (StringUtils.hasText(evaluation.getReply())) {
            throw new BusinessException(409, "机构已回复该评价，不能再修改");
        }
        if (request == null) {
            throw new BusinessException(400, "请求内容不能为空");
        }
        if (request.getRating() == null || request.getRating() < 1 || request.getRating() > 5) {
            throw new BusinessException(400, "评分必须为 1-5 星");
        }
        String content = request.getContent() != null ? request.getContent().trim() : null;
        if (content != null && content.length() > 500) {
            throw new BusinessException(400, "评价内容不能超过 500 字");
        }
        evaluation.setRating(request.getRating());
        evaluation.setContent(content);
        evaluationMapper.updateById(evaluation);
        operationLogService.log("家长评价",
                "修改评价（评价id=" + id + "，评分=" + request.getRating() + "）",
                "LESSON_EVALUATION", id);
        return getWithDisplay(id);
    }

    public Page<LessonEvaluation> pageAdmin(int pageNum, int pageSize, Integer evaluationType,
                                            Integer rating, Long teacherId, Long courseId,
                                            Integer status, Boolean replied, String keyword) {
        LambdaQueryWrapper<LessonEvaluation> wrapper = new LambdaQueryWrapper<>();
        if (evaluationType != null) wrapper.eq(LessonEvaluation::getEvaluationType, evaluationType);
        if (rating != null) wrapper.eq(LessonEvaluation::getRating, rating);
        if (teacherId != null) wrapper.eq(LessonEvaluation::getTeacherId, teacherId);
        if (courseId != null) wrapper.eq(LessonEvaluation::getCourseId, courseId);
        if (status != null) wrapper.eq(LessonEvaluation::getStatus, status);
        if (Boolean.TRUE.equals(replied)) wrapper.isNotNull(LessonEvaluation::getReply);
        if (Boolean.FALSE.equals(replied)) wrapper.isNull(LessonEvaluation::getReply);
        if (StringUtils.hasText(keyword)) wrapper.like(LessonEvaluation::getContent, keyword.trim());
        wrapper.orderByDesc(LessonEvaluation::getId);
        Page<LessonEvaluation> page = evaluationMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillDisplay(page.getRecords());
        return page;
    }

    public LessonEvaluation reply(Long id, String reply, Long operatorId) {
        LessonEvaluation evaluation = evaluationMapper.selectById(id);
        if (evaluation == null) {
            throw new BusinessException(404, "评价不存在");
        }
        if (!StringUtils.hasText(reply)) {
            throw new BusinessException(400, "回复内容不能为空");
        }
        if (reply.length() > 500) {
            throw new BusinessException(400, "回复内容不能超过 500 字");
        }
        evaluation.setReply(reply.trim());
        evaluation.setReplyBy(operatorId);
        evaluation.setReplyTime(LocalDateTime.now());
        evaluationMapper.updateById(evaluation);
        operationLogService.log("家长评价", "回复评价（评价ID=" + id + "）", "LESSON_EVALUATION", id);
        return getWithDisplay(id);
    }

    public LessonEvaluation setStatus(Long id, Integer status) {
        LessonEvaluation evaluation = evaluationMapper.selectById(id);
        if (evaluation == null) {
            throw new BusinessException(404, "评价不存在");
        }
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(400, "评价状态仅支持 1-显示、0-隐藏");
        }
        evaluation.setStatus(status);
        evaluationMapper.updateById(evaluation);
        operationLogService.log("家长评价", (status == 1 ? "显示" : "隐藏") + "评价（评价ID=" + id + "）",
                "LESSON_EVALUATION", id);
        return getWithDisplay(id);
    }

    public TeacherEvaluationSummaryVO teacherSummary(Long teacherId) {
        List<LessonEvaluation> list = evaluationMapper.selectList(
                new LambdaQueryWrapper<LessonEvaluation>()
                        .eq(LessonEvaluation::getTeacherId, teacherId)
                        .eq(LessonEvaluation::getStatus, 1)
                        .orderByDesc(LessonEvaluation::getId));
        TeacherEvaluationSummaryVO vo = new TeacherEvaluationSummaryVO();
        vo.setTotal(list.size());
        double average = list.stream().mapToInt(LessonEvaluation::getRating).average().orElse(0);
        vo.setAverageRating(Math.round(average * 10.0) / 10.0);
        Map<Integer, Long> distribution = new LinkedHashMap<>();
        for (int i = 5; i >= 1; i--) {
            final int star = i;
            distribution.put(star, list.stream().filter(e -> Objects.equals(e.getRating(), star)).count());
        }
        vo.setDistribution(distribution);
        List<LessonEvaluation> latest = list.stream().limit(20).collect(Collectors.toList());
        fillDisplay(latest);
        vo.setLatest(latest);
        return vo;
    }

    private void assertBinding(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (count == null || count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
    }

    private void assertStudentInLesson(Long studentId, ScheduleLesson lesson) {
        if (lesson.getClassId() == null) {
            throw new BusinessException(409, "课次未关联班级，无法评价");
        }
        List<ClassStudent> rows = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, lesson.getClassId())
                .eq(ClassStudent::getStudentId, studentId));
        boolean matched = rows.stream().anyMatch(r -> {
            LocalDateTime join = r.getJoinTime();
            LocalDateTime leave = r.getLeaveTime();
            LocalDateTime lessonStart = LocalDateTime.of(lesson.getLessonDate(), LocalTime.MIN);
            LocalDateTime lessonEnd = LocalDateTime.of(lesson.getLessonDate(), LocalTime.MAX);
            boolean joined = join == null || !join.isAfter(lessonEnd);
            boolean notLeft = leave == null || !leave.isBefore(lessonStart);
            return joined && notLeft;
        });
        if (!matched) {
            throw new BusinessException(403, "该学员未参加此课次，无法评价");
        }
    }

    private List<ClassGroup> studentCourseClasses(Long studentId, Long courseId) {
        List<Long> classIds = classStudentMapper.selectList(
                        new LambdaQueryWrapper<ClassStudent>()
                                .eq(ClassStudent::getStudentId, studentId)
                                .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).filter(Objects::nonNull).distinct().toList();
        if (classIds.isEmpty()) {
            return List.of();
        }
        return classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                        .in(ClassGroup::getId, classIds)
                        .eq(ClassGroup::getCourseId, courseId)
                        .orderByDesc(ClassGroup::getId));
    }

    private LessonEvaluation getWithDisplay(Long id) {
        LessonEvaluation evaluation = evaluationMapper.selectById(id);
        if (evaluation == null) {
            throw new BusinessException(404, "评价不存在");
        }
        fillDisplay(List.of(evaluation));
        return evaluation;
    }

    private void fillDisplay(List<LessonEvaluation> list) {
        if (list == null || list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(LessonEvaluation::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = studentIds.isEmpty() ? Map.of()
                : studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
        Set<Long> courseIds = list.stream().map(LessonEvaluation::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> courseNames = courseIds.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
        Set<Long> teacherIds = list.stream().map(LessonEvaluation::getTeacherId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null ? u.getRealName() : u.getUsername(), (a, b) -> a));
        Set<Long> lessonIds = list.stream().map(LessonEvaluation::getLessonId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ScheduleLesson> lessons = lessonIds.isEmpty() ? Map.of()
                : scheduleLessonMapper.selectBatchIds(lessonIds).stream()
                .collect(Collectors.toMap(ScheduleLesson::getId, Function.identity(), (a, b) -> a));
        Set<Long> classIds = lessons.values().stream().map(ScheduleLesson::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> classNames = classIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, ClassGroup::getClassName, (a, b) -> a));
        for (LessonEvaluation e : list) {
            e.setStudentName(nameOf(studentNames, e.getStudentId()));
            e.setCourseName(nameOf(courseNames, e.getCourseId()));
            e.setTeacherName(nameOf(teacherNames, e.getTeacherId()));
            // 课程/教师级评价（evaluationType=2）没有 lessonId，Map.of() 对 null key 会抛 NPE，
            // 必须显式判空，否则家长提交课程评价直接 500。
            if (e.getLessonId() != null) {
                ScheduleLesson lesson = lessons.get(e.getLessonId());
                if (lesson != null) {
                    e.setLessonDate(lesson.getLessonDate());
                    e.setClassName(nameOf(classNames, lesson.getClassId()));
                }
            }
        }
    }

    /** 名称映射取值：key 为空或 Map 为不可变空 Map 时都安全，返回空串。 */
    private static String nameOf(Map<Long, String> map, Long key) {
        if (key == null || map == null || map.isEmpty()) return "";
        String value = map.get(key);
        return value == null ? "" : value;
    }
}
