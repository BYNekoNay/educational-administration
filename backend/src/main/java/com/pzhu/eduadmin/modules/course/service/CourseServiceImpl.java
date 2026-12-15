package com.pzhu.eduadmin.modules.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleConflictService;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CourseServiceImpl implements CourseService {

    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final UserMapper userMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final ScheduleConflictService scheduleConflictService;
    private final EnrollmentMapper enrollmentMapper;
    private final RefundRecordMapper refundRecordMapper;

    private static final Map<String, SFunction<Course, ?>> COURSE_SORT_MAP = Map.of(
            "id", Course::getId,
            "name", Course::getName,
            "price", Course::getPrice,
            "totalLessons", Course::getTotalLessons
    );

    @Override
    public Page<Course> pageCourses(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        LambdaQueryWrapper<Course> wrapper = new LambdaQueryWrapper<>();
        QueryHelper.applyKeyword(wrapper, keyword, Course::getName);
        QueryHelper.applySort(wrapper, sortField, sortOrder, COURSE_SORT_MAP, () -> wrapper.orderByDesc(Course::getId));
        return courseMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public Course getCourseById(Long id) {
        return courseMapper.selectById(id);
    }

    @Override
    public Course createCourse(Course course) {
        if (course.getName() == null || course.getName().isBlank()) {
            throw new BusinessException(400, "课程名称不能为空");
        }
        if (course.getPrice() == null || course.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课程价格必须大于0");
        }
        if (course.getTotalLessons() == null || course.getTotalLessons() <= 0) {
            throw new BusinessException(400, "课时总数必须大于0");
        }
        courseMapper.insert(course);
        return course;
    }

    @Override
    public Course updateCourse(Course course) {
        Course existing = courseMapper.selectById(course.getId());
        if (existing == null) {
            throw new BusinessException(404, "课程不存在");
        }
        // 有缴费记录时禁止修改价格和课时数
        Long paymentCount = paymentRecordMapper.selectCount(
                new LambdaQueryWrapper<PaymentRecord>().eq(PaymentRecord::getCourseId, course.getId()));
        if (paymentCount > 0) {
            if (course.getPrice() != null && course.getPrice().compareTo(existing.getPrice()) != 0) {
                throw new BusinessException(409, "该课程已有缴费记录，不可修改价格");
            }
            if (course.getTotalLessons() != null && !course.getTotalLessons().equals(existing.getTotalLessons())) {
                throw new BusinessException(409, "该课程已有缴费记录，不可修改课时数");
            }
        }
        // 白名单更新：仅允许修改 name、price、totalLessons、status
        // INC-13：无缴费记录时也必须拦住 0/负数，否则可把价格改 0 后低价报名、把课时改负数
        if (course.getPrice() != null && course.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课程价格必须大于0");
        }
        if (course.getTotalLessons() != null && course.getTotalLessons() <= 0) {
            throw new BusinessException(400, "课时总数必须大于0");
        }
        if (course.getName() != null && course.getName().isBlank()) {
            throw new BusinessException(400, "课程名称不能为空");
        }
        if (course.getName() != null) existing.setName(course.getName());
        if (course.getCategory() != null) existing.setCategory(course.getCategory());
        if (course.getPrice() != null) existing.setPrice(course.getPrice());
        if (course.getTotalLessons() != null) existing.setTotalLessons(course.getTotalLessons());
        if (course.getStatus() != null) existing.setStatus(course.getStatus());
        courseMapper.updateById(existing);
        return courseMapper.selectById(course.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteCourse(Long id) {
        Long classCount = classGroupMapper.selectCount(new LambdaQueryWrapper<ClassGroup>()
                .eq(ClassGroup::getCourseId, id)
                // status<>0 在 SQL 中不匹配 NULL，NULL 状态班级会漏检 → 视为活跃一并拦截
                .and(w -> w.ne(ClassGroup::getStatus, 0).or().isNull(ClassGroup::getStatus)));
        if (classCount > 0) {
            throw new BusinessException(409, "该课程下存在活跃班级，无法删除");
        }
        // 检查是否有未来的排课（ScheduleLesson 只有 classId，需先取课程下的班级ID）
        Set<Long> courseClassIds = classGroupMapper.selectList(
                        new LambdaQueryWrapper<ClassGroup>().eq(ClassGroup::getCourseId, id))
                .stream().map(ClassGroup::getId).collect(Collectors.toSet());
        if (!courseClassIds.isEmpty()) {
            Long futureLessonCount = scheduleLessonMapper.selectCount(
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getClassId, courseClassIds)
                            .ge(ScheduleLesson::getLessonDate, LocalDate.now())
                            .in(ScheduleLesson::getStatus, 1, 2));
            if (futureLessonCount > 0) {
                throw new BusinessException(409, "该课程存在未来的排课记录，无法删除");
            }
        }
        Course course = courseMapper.selectById(id);
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        operationLogService.log("课程管理", "删除课程（课程=" + course.getName() + "）");
        return courseMapper.deleteById(id) > 0;
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword, Long teacherId) {
        return pageClassGroups(pageNum, pageSize, keyword, null, teacherId, null);
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword,
                                            Long courseId, Long teacherId, Integer status) {
        return pageClassGroups(pageNum, pageSize, keyword, courseId, teacherId, status, null, null);
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword,
                                            Long courseId, Long teacherId, Integer status,
                                            String sortField, String sortOrder) {
        LambdaQueryWrapper<ClassGroup> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(ClassGroup::getClassName, keyword.trim());
        }
        if (courseId != null) {
            wrapper.eq(ClassGroup::getCourseId, courseId);
        }
        if (teacherId != null) {
            wrapper.eq(ClassGroup::getTeacherId, teacherId);
        }
        if (status != null) {
            wrapper.eq(ClassGroup::getStatus, status);
        }
        // INC-59：班级列表支持白名单排序（此前 sortField 被丢弃，表头排序箭头是假的）
        boolean asc = "asc".equalsIgnoreCase(sortOrder);
        String field = sortField == null ? "" : sortField;
        switch (field) {
            case "className" -> wrapper.orderBy(true, asc, ClassGroup::getClassName);
            case "maxStudentCount" -> wrapper.orderBy(true, asc, ClassGroup::getMaxStudentCount);
            case "startDate" -> wrapper.orderBy(true, asc, ClassGroup::getStartDate);
            case "status" -> wrapper.orderBy(true, asc, ClassGroup::getStatus);
            case "createTime" -> wrapper.orderBy(true, asc, ClassGroup::getCreateTime);
            // id 及未知字段：老行为，按 id 倒序（新建的班在前）
            default -> wrapper.orderByDesc(ClassGroup::getId);
        }

        Page<ClassGroup> page = classGroupMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        enrichClassGroupNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int transferTeacher(Long classId, Long teacherId) {
        ClassGroup group = classGroupMapper.selectById(classId);
        if (group == null) {
            throw new BusinessException(404, "班级不存在");
        }
        if (!Integer.valueOf(1).equals(group.getStatus())) {
            throw new BusinessException(409, "该班级未开放，无法变更任课教师");
        }

        com.pzhu.eduadmin.modules.user.entity.User teacher = userMapper.selectById(teacherId);
        if (teacher == null) {
            throw new BusinessException(404, "教师不存在");
        }
        if (!"TEACHER".equals(teacher.getRoleCode())) {
            throw new BusinessException(400, "目标用户不是教师");
        }
        if (!Integer.valueOf(1).equals(teacher.getStatus())) {
            throw new BusinessException(400, "该教师已离职或已停用，无法接任");
        }

        if (teacherId.equals(group.getTeacherId())) {
            return 0;
        }

        // 只更新 teacher_id，避免 updateById 全量覆盖其他字段
        ClassGroup patch = new ClassGroup();
        patch.setId(classId);
        patch.setTeacherId(teacherId);
        classGroupMapper.updateById(patch);

        // 只改「未完成且未来」的课次。status=2（已完成）绝不能动：
        // 薪资按 teacher_id + status=2 聚合，改了会静默重写历史账目。
        List<ScheduleLesson> futureLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, classId)
                        .eq(ScheduleLesson::getStatus, 1)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now()));

        // 批量改派前逐节预检：新教师可能在这些时段已有课，不能等批量更新后再发现
        List<String> conflicts = new ArrayList<>();
        for (ScheduleLesson lesson : futureLessons) {
            lesson.setTeacherId(teacherId);
            conflicts.addAll(scheduleConflictService.checkConflict(lesson));
        }
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "变更任课教师存在排课冲突：" + String.join("；", conflicts));
        }

        int updated = 0;
        if (!futureLessons.isEmpty()) {
            List<Long> lessonIds = futureLessons.stream()
                    .map(ScheduleLesson::getId)
                    .collect(Collectors.toList());
            ScheduleLesson lessonPatch = new ScheduleLesson();
            lessonPatch.setTeacherId(teacherId);
            updated = scheduleLessonMapper.update(lessonPatch,
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getId, lessonIds)
                            .eq(ScheduleLesson::getStatus, 1));
        }

        operationLogService.log("班级管理",
                "变更任课教师（班级=" + group.getClassName() + "，新教师=" + teacher.getRealName()
                        + "，改派课次=" + updated + "）");
        return updated;
    }

    private void enrichClassGroupNames(List<ClassGroup> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        // 查询课程名称（绕过 @TableLogic，包含已软删课程）
        Set<Long> courseIds = records.stream().map(ClassGroup::getCourseId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> courseNameMap;
        if (!courseIds.isEmpty()) {
            List<Map<String, Object>> rawCourses = courseMapper.selectNamesByIdsIncludeDeleted(courseIds);
            courseNameMap = rawCourses.stream().collect(Collectors.toMap(
                    m -> ((Number) m.get("id")).longValue(),
                    m -> (String) m.get("name") != null ? (String) m.get("name") : "未知课程",
                    (a, b) -> a));
        } else {
            courseNameMap = Collections.emptyMap();
        }
        // 查询教师姓名（绕过 @TableLogic，包含已软删教师）
        Set<Long> teacherIds = records.stream().map(ClassGroup::getTeacherId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> teacherNameMap;
        if (!teacherIds.isEmpty()) {
            List<Map<String, Object>> rawUsers = userMapper.selectNamesByIdsIncludeDeleted(teacherIds);
            teacherNameMap = rawUsers.stream().collect(Collectors.toMap(
                    m -> ((Number) m.get("id")).longValue(),
                    m -> {
                        String realName = (String) m.get("real_name");
                        String username = (String) m.get("username");
                        return realName != null && !realName.isBlank() ? realName : username;
                    },
                    (a, b) -> a));
        } else {
            teacherNameMap = Collections.emptyMap();
        }
        // 查询在班人数（status=1）
        Set<Long> classIds = records.stream().map(ClassGroup::getId).filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, Integer> studentCountMap = new HashMap<>();
        if (!classIds.isEmpty()) {
            List<Map<String, Object>> rawCounts = classStudentMapper.countActiveStudentsByClassIds(classIds);
            for (Map<String, Object> row : rawCounts) {
                Object classIdObj = row.get("classId");
                Object cntObj = row.get("cnt");
                if (classIdObj != null && cntObj != null) {
                    studentCountMap.put(((Number) classIdObj).longValue(),
                                        ((Number) cntObj).intValue());
                }
            }
        }
        // 回填
        records.forEach(c -> {
            c.setCourseName(courseNameMap.getOrDefault(c.getCourseId(), "未知课程"));
            c.setTeacherName(teacherNameMap.getOrDefault(c.getTeacherId(), "未知教师"));
            c.setCurrentStudentCount(studentCountMap.getOrDefault(c.getId(), 0));
        });
    }

    @Override
    public ClassGroup getClassGroupById(Long id) {
        return classGroupMapper.selectById(id);
    }

    @Override
    public ClassGroup createClassGroup(ClassGroup classGroup) {
        if (classGroup.getClassName() == null || classGroup.getClassName().isBlank()) {
            throw new BusinessException(400, "班级名称不能为空");
        }
        // 校验 courseId 指向存在的课程，防止创建孤立班级（破坏课程→班级导航与统计）
        if (classGroup.getCourseId() == null || courseMapper.selectById(classGroup.getCourseId()) == null) {
            throw new BusinessException(404, "所选课程不存在");
        }
        int classType = classGroup.getClassType() != null ? classGroup.getClassType() : 2;
        if (classType < 1 || classType > 3) {
            throw new BusinessException(400, "班型仅支持 1-1对1、2-小班、3-大班");
        }
        classGroup.setClassType(classType);
        if (classType == 1) {
            // 1对1 班型有效容量恒为 1
            classGroup.setMaxStudentCount(1);
        } else if (classGroup.getMaxStudentCount() != null && classGroup.getMaxStudentCount() <= 0) {
            throw new BusinessException(400, "班级容量必须大于0");
        }
        classGroupMapper.insert(classGroup);
        return classGroup;
    }

    @Override
    public ClassGroup updateClassGroup(ClassGroup classGroup) {
        if (classGroup.getMaxStudentCount() != null && classGroup.getMaxStudentCount() <= 0) {
            throw new BusinessException(400, "班级容量必须大于0");
        }
        // 校验班级存在
        ClassGroup existing = classGroupMapper.selectById(classGroup.getId());
        if (existing == null) {
            throw new BusinessException(404, "班级不存在");
        }
        int classType = classGroup.getClassType() != null ? classGroup.getClassType() : existing.getClassType();
        if (classType < 1 || classType > 3) {
            throw new BusinessException(400, "班型仅支持 1-1对1、2-小班、3-大班");
        }
        if (classType == 1) {
            Long activeCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getClassId, classGroup.getId())
                    .eq(ClassStudent::getStatus, 1));
            if (activeCount != null && activeCount > 1) {
                throw new BusinessException(409, "1对1班型仅允许1名在班学员，当前已有 " + activeCount + " 名");
            }
            existing.setMaxStudentCount(1);
        } else if (classGroup.getMaxStudentCount() != null) {
            existing.setMaxStudentCount(classGroup.getMaxStudentCount());
        }
        existing.setClassType(classType);
        // 删除在读学员的班级、或把容量改到低于在班人数，都会产生“容量 5 人、实际 8 人”的矛盾数据
        Long activeCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classGroup.getId())
                .eq(ClassStudent::getStatus, 1));
        if (classGroup.getMaxStudentCount() != null && activeCount != null
                && classGroup.getMaxStudentCount() < activeCount) {
            throw new BusinessException(409, "班级容量不能小于当前在班人数（" + activeCount + " 人）");
        }
        if (classGroup.getStatus() != null && Integer.valueOf(0).equals(classGroup.getStatus())
                && activeCount != null && activeCount > 0) {
            throw new BusinessException(409, "班级仍有 " + activeCount + " 名在读学员，不能关闭；请先转班或退班");
        }
        // 白名单字段拷贝，禁止 mass assignment。courseId 创建后不可变更（否则破坏与既有报名的引用完整性），
        // createTime/updateTime 等服务端字段一律不接收客户端值。
        if (classGroup.getClassName() != null) existing.setClassName(classGroup.getClassName());
        // 教师变更只能走 transferTeacher：这里直接写会只改班级、不改未来课次，导致班级与课表分叉
        if (classGroup.getStartDate() != null) existing.setStartDate(classGroup.getStartDate());
        if (classGroup.getStatus() != null) existing.setStatus(classGroup.getStatus());
        classGroupMapper.updateById(existing);
        return classGroupMapper.selectById(classGroup.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean deleteClassGroup(Long id) {
        Long studentCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, id)
                .eq(ClassStudent::getStatus, 1));
        if (studentCount > 0) {
            throw new BusinessException(409, "该班级中存在学员，无法删除");
        }
        // 检查是否有未来的排课
        Long futureLessonCount = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, id)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now())
                        .in(ScheduleLesson::getStatus, 1, 2));
        if (futureLessonCount > 0) {
            throw new BusinessException(409, "该班级存在未来的排课记录，无法删除");
        }
        // INC-38：只查在班学员和未来课次不够——
        // ① 历史课次一旦失去班级引用，考勤/课消/统计页的班级维度会全部变空；
        // ② enrollment.class_id 仍指向该班的有效报名会变成悬空引用，缴费/改班/退费都会 404。
        Long anyLessonCount = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>().eq(ScheduleLesson::getClassId, id));
        if (anyLessonCount > 0) {
            throw new BusinessException(409, "该班级存在历史课次记录（" + anyLessonCount
                    + " 节），为保留考勤与课消台账，请改为「结班」而不是删除");
        }
        Long activeEnrollmentCount = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getClassId, id)
                .in(Enrollment::getStatus, 1, 2, 3));
        if (activeEnrollmentCount > 0) {
            throw new BusinessException(409, "该班级仍有 " + activeEnrollmentCount
                    + " 条报名记录指向它，请先处理报名（退班/改班）再删除");
        }
        ClassGroup classGroup = classGroupMapper.selectById(id);
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        operationLogService.log("班级管理", "删除班级（班级=" + classGroup.getClassName() + "）");
        return classGroupMapper.deleteById(id) > 0;
    }

    @Override
    public Page<ClassStudent> pageClassStudents(Long classId, int pageNum, int pageSize) {
        Page<ClassStudent> page = classStudentMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classId)
                        .eq(ClassStudent::getStatus, 1));
        enrichClassStudentNames(page.getRecords());
        return page;
    }

    private void enrichClassStudentNames(List<ClassStudent> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> studentIds = records.stream().map(ClassStudent::getStudentId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> nameMap;
        if (!studentIds.isEmpty()) {
            // 绕过 @TableLogic 查询学员姓名（含已软删学员，避免历史在班记录的学员名显示为空）
            List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
            nameMap = raw.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> (String) m.get("name"),
                            (a, b) -> a));
        } else {
            nameMap = Collections.emptyMap();
        }
        records.forEach(s -> s.setStudentName(nameMap.getOrDefault(s.getStudentId(), "学员" + s.getStudentId())));
    }

    /** 班型有效容量：1对1 恒为 1，小班/大班按 max_student_count。 */
    private int effectiveCapacity(ClassGroup classGroup) {
        if (Integer.valueOf(1).equals(classGroup.getClassType())) {
            return 1;
        }
        return classGroup.getMaxStudentCount() != null ? classGroup.getMaxStudentCount() : 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean addStudentToClass(ClassStudent classStudent) {
        // 校验班级是否存在
        // 行锁覆盖后续容量统计与插入，避免并发抢最后一个名额
        ClassGroup classGroup = classGroupMapper.selectByIdForUpdate(classStudent.getClassId());
        // 单测/内存库下无行锁语义时回退普通查询；生产 MySQL 仍走 FOR UPDATE
        if (classGroup == null) {
            classGroup = classGroupMapper.selectById(classStudent.getClassId());
        }
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        // INC-04：只能往「开班中」的班级加人。已结课/已关闭班级在班记录会污染统计与考勤。
        if (classGroup.getStatus() != null && classGroup.getStatus() != 1) {
            throw new BusinessException(409, "该班级非开班状态（可能已结课或已关闭），无法加入学员");
        }
        // 校验学员存在，防止插入引用不存在学员的孤立 ClassStudent 记录
        if (classStudent.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        if (studentMapper.selectById(classStudent.getStudentId()) == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 必须存在该课程已缴费报名，否则会造出“在班但无报名/无课时账户”的空壳学员
        Long paidEnrollments = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, classStudent.getStudentId())
                .eq(Enrollment::getCourseId, classGroup.getCourseId())
                .eq(Enrollment::getStatus, 3));
        if (paidEnrollments == null || paidEnrollments == 0) {
            throw new BusinessException(409, "该学员在此课程没有已缴费报名，请先走报名缴费后再入班");
        }
        // 重复检查：该学员是否已在班级中（活跃状态）
        Long existCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classStudent.getClassId())
                .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                .eq(ClassStudent::getStatus, 1));
        if (existCount > 0) {
            throw new BusinessException(409, "该学员已在此班级中");
        }
        // INC-04：禁止同一课程同时在读两个班（会重复点名、课时双扣、到课率分母翻倍）。
        // 转班请走 StudentService.transferStudent，移除请走 removeStudentFromClass。
        List<Long> sameCourseClassIds = classGroupMapper.selectList(
                        new LambdaQueryWrapper<ClassGroup>()
                                .eq(ClassGroup::getCourseId, classGroup.getCourseId()))
                .stream().map(ClassGroup::getId).toList();
        if (!sameCourseClassIds.isEmpty()) {
            Long otherActive = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                    .in(ClassStudent::getClassId, sameCourseClassIds)
                    .eq(ClassStudent::getStatus, 1));
            if (otherActive != null && otherActive > 0) {
                throw new BusinessException(409, "该学员已在本课程的其他班级在读，请先转班或退出后再加入");
            }
        }
        // INC-04：加入前做学员课表冲突预检（目标班未来课次 vs 学员其他在读班级课次）。
        // 原实现只校验容量与报名，学员可在同一时段被塞进两个班。
        List<ScheduleLesson> targetUpcoming = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, classStudent.getClassId())
                        .eq(ScheduleLesson::getStatus, 1)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now()));
        if (!targetUpcoming.isEmpty()) {
            List<Long> otherClassIds = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                            .eq(ClassStudent::getStatus, 1))
                    .stream().map(ClassStudent::getClassId)
                    .filter(id -> !id.equals(classStudent.getClassId()))
                    .toList();
            if (!otherClassIds.isEmpty()) {
                for (ScheduleLesson candidate : targetUpcoming) {
                    if (candidate.getStartTime() == null || candidate.getEndTime() == null) {
                        continue;
                    }
                    Long clash = scheduleLessonMapper.selectCount(new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getClassId, otherClassIds)
                            .eq(ScheduleLesson::getLessonDate, candidate.getLessonDate())
                            .eq(ScheduleLesson::getStatus, 1)
                            .lt(ScheduleLesson::getStartTime, candidate.getEndTime())
                            .gt(ScheduleLesson::getEndTime, candidate.getStartTime()));
                    if (clash != null && clash > 0) {
                        throw new BusinessException(409, String.format(
                                "该学员 %s %s-%s 在其他班级已有课次，无法加入本班",
                                candidate.getLessonDate(), candidate.getStartTime(), candidate.getEndTime()));
                    }
                }
            }
        }
        // 校验班级容量上限（仅统计活跃学员）
        Long currentCount = classStudentMapper.selectCount(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classStudent.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        int maxCount = effectiveCapacity(classGroup);
        if (maxCount > 0 && currentCount >= maxCount) {
            throw new BusinessException(409, Integer.valueOf(1).equals(classGroup.getClassType())
                    ? "1对1班型仅允许1名在班学员，班级已满"
                    : "班级已满（容量" + maxCount + "），无法加入更多学员");
        }
        // class_student 唯一键 uk_class_student(class_id, student_id) 不含 status，
        // 学员被移除（status=3）或转出（status=2）后旧行仍物理存在，直接 insert 会触发 DuplicateKeyException
        // （全局异常处理转成误导性 409），导致学员永远无法重新加入。与 transferStudent 一致：
        // 优先复用已有行重新激活，无历史行才 insert 并 catch DKE 兜底软删除占用唯一键的边界。
        ClassStudent existingRow = classStudentMapper.selectOne(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classStudent.getClassId())
                .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                .last("LIMIT 1"));
        boolean inserted;
        if (existingRow != null) {
            existingRow.setStatus(1);
            existingRow.setJoinTime(LocalDateTime.now());
            // 重新入班必须清空离班时间，否则会留下 leaveTime < joinTime 的脏区间
            existingRow.setLeaveTime(null);
            inserted = classStudentMapper.updateById(existingRow) > 0;
        } else {
            classStudent.setStatus(1);
            classStudent.setJoinTime(LocalDateTime.now());
            try {
                inserted = classStudentMapper.insert(classStudent) > 0;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                throw new BusinessException(409, "该学员在此班级存在历史记录，无法重复添加");
            }
        }
        // 插入后二次校验容量（防止并发 TOCTOU 超员），超出则回滚
        if (inserted && maxCount > 0) {
            Long postCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getClassId, classStudent.getClassId())
                            .eq(ClassStudent::getStatus, 1));
            if (postCount > maxCount) {
                throw new BusinessException(409, Integer.valueOf(1).equals(classGroup.getClassType())
                        ? "1对1班型仅允许1名在班学员，班级已满"
                        : "班级已满（容量" + maxCount + "），无法加入更多学员");
            }
        }
        // INC-17：加人口径与移出口径对齐。移除时按 enrollment.class_id 精确匹配报名，
        // 而历史上手工加人不会回写 enrollment.class_id（仍为 null），退出后报名会一直挂在"已缴费"。
        // 入班成功后把该学员本课程尚未绑定班级的已缴费报名归位到本班。
        if (inserted) {
            // 用字符串列名的 UpdateWrapper（不用 lambda）：本方法在大量单测里以纯 Mock 运行，
            // 那些用例未初始化 Enrollment/Student 的 TableInfo，lambda 列解析会直接抛异常。
            enrollmentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<Enrollment>()
                    .eq("student_id", classStudent.getStudentId())
                    .eq("course_id", classGroup.getCourseId())
                    .eq("status", 3)
                    .isNull("class_id")
                    .set("class_id", classStudent.getClassId()));
            // INC-42：退班后再入班，学员状态必须回到在读，否则列表与统计里仍是"已退班"
            studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<
                    com.pzhu.eduadmin.modules.student.entity.Student>()
                    .eq("id", classStudent.getStudentId())
                    .eq("status", 4)
                    .set("status", 1));
        }
        return inserted;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean removeStudentFromClass(Long classId, Long studentId) {
        List<ClassStudent> records = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classId)
                .eq(ClassStudent::getStudentId, studentId)
                .eq(ClassStudent::getStatus, 1));
        if (records.isEmpty()) {
            throw new BusinessException(404, "该学员不在此班级中");
        }
        ClassStudent record = records.get(0);
        // 原实现用 deleteById（逻辑删除）会隐藏记录，导致流失统计（统计 status=3）永远为 0。
        // 改为置 status=3（已退出），保留记录用于统计。
        record.setStatus(3);
        // 记录离班时点：用于还原「该课次发生时此人是否在班」，也便于追溯转出/退出的时间线
        record.setLeaveTime(LocalDateTime.now());
        boolean updated = classStudentMapper.updateById(record) > 0;
        if (updated) {
            // 单班移除也要走退班语义：报名置 6、有效缴费生成退费、必要时更新学员状态
            List<Enrollment> enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                    .eq(Enrollment::getStudentId, studentId)
                    .eq(Enrollment::getClassId, classId)
                    .eq(Enrollment::getStatus, 3));
            // INC-17 兜底：报名未回写 class_id（历史手工加人）时按「学员 + 本班所属课程」兜底匹配，
            // 否则退出后报名永远停留在已缴费，退费/统计都会失真。
            if (enrollments.isEmpty()) {
                ClassGroup removingClass = classGroupMapper.selectById(classId);
                if (removingClass != null && removingClass.getCourseId() != null) {
                    enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                            .eq(Enrollment::getStudentId, studentId)
                            .eq(Enrollment::getCourseId, removingClass.getCourseId())
                            .eq(Enrollment::getStatus, 3)
                            .and(w -> w.isNull(Enrollment::getClassId)
                                    .or().eq(Enrollment::getClassId, classId)));
                }
            }
            List<Long> enrollmentIds = enrollments.stream().map(Enrollment::getId).toList();
            if (!enrollmentIds.isEmpty()) {
                enrollmentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Enrollment>()
                        .in(Enrollment::getId, enrollmentIds)
                        .eq(Enrollment::getStatus, 3)
                        .set(Enrollment::getStatus, 6));
                LoginUser operator = CurrentUserHolder.get();
                for (Enrollment enrollment : enrollments) {
                    Long activeRefund = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                            .eq(RefundRecord::getEnrollmentId, enrollment.getId())
                            .in(RefundRecord::getStatus, 1, 2));
                    if (activeRefund != null && activeRefund > 0) continue;
                    List<PaymentRecord> validPayments = paymentRecordMapper.selectList(
                            new LambdaQueryWrapper<PaymentRecord>()
                                    .eq(PaymentRecord::getEnrollmentId, enrollment.getId())
                                    .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
                    if (validPayments.isEmpty()) continue;
                    RefundRecord refund = new RefundRecord();
                    refund.setStudentId(studentId);
                    refund.setEnrollmentId(enrollment.getId());
                    refund.setPaymentRecordId(validPayments.get(validPayments.size() - 1).getId());
                    refund.setApplicantId(operator != null ? operator.getUserId() : 0L);
                    refund.setApplicantRole(operator != null ? operator.getRoleCode() : "SYSTEM");
                    refund.setStatus(1);
                    refund.setAmount(BigDecimal.ZERO);
                    refund.setLessonCount(BigDecimal.ZERO);
                    try {
                        refundRecordMapper.insert(refund);
                    } catch (org.springframework.dao.DuplicateKeyException ignored) {
                        // 并发下已有待审退费，唯一索引兜底
                    }
                }
            }
            Long otherActive = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getStudentId, studentId)
                    .eq(ClassStudent::getStatus, 1));
            if (otherActive == null || otherActive == 0) {
                com.pzhu.eduadmin.modules.student.entity.Student student = studentMapper.selectById(studentId);
                if (student != null) {
                    student.setStatus(4);
                    studentMapper.updateById(student);
                }
            }
            operationLogService.log("班级学员管理", "移除班级学员（班级=" + nameResolver.getClassName(classId)
                    + "，学员=" + nameResolver.getStudentName(studentId) + "）");
        }
        return updated;
    }

}
