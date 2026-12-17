package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.common.TimeRules;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.RoomBooking;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.Period;
import com.pzhu.eduadmin.modules.schedule.dto.AdjustRequestVO;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleRequest;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleResultVO;
import com.pzhu.eduadmin.modules.schedule.mapper.*;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.dto.QuickAdjustRequest;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleServiceImpl implements ScheduleService {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassroomMapper classroomMapper;
    private final RoomBookingMapper roomBookingMapper;
    private final ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    private final ScheduleConflictService scheduleConflictService;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final ClassGroupMapper classGroupMapper;
    private final UserMapper userMapper;
    private final CourseMapper courseMapper;
    private final NotificationService notificationService;
    private final AttendanceService attendanceService;
    private final PeriodMapper periodMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ParentStudentMapper parentStudentMapper;

    // 教室/预约 与 调课申请 的职责已拆出到独立服务（均注册为 Spring Bean，此处注入）；
    // 纯单元测试（Mockito @InjectMocks、无 Spring 上下文）下字段为 null，
    // 访问器回退到用本类已注入的 mapper 手工装配，保证既有用例零改动可运行。
    @Autowired
    private ClassroomService classroomService;
    @Autowired
    private AdjustRequestService adjustRequestService;
    @Autowired
    private SubstituteExecutor substituteExecutor;

    /** A4 家长通知聚合入口：纯单元测试（无 Spring 上下文）下为 null，调用处统一判空跳过。 */
    @Autowired(required = false)
    private ParentNotifyService parentNotifyService;

    /** 合同强约束（可选依赖，默认关闭；单测环境为 null 时跳过）。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractGuard contractGuard;

    /** INC-163：快速调课后失效该课次上的待审调课申请（复用结课侧同一套收尾，单测环境为 null 时跳过）。 */
    @Autowired(required = false)
    private LessonCompletionService lessonCompletionService;

    private ClassroomService classroomService() {
        if (classroomService == null) {
            classroomService = new ClassroomServiceImpl(
                    classroomMapper, roomBookingMapper, scheduleLessonMapper, operationLogService);
        }
        return classroomService;
    }

    private AdjustRequestService adjustRequestService() {
        if (adjustRequestService == null) {
            adjustRequestService = new AdjustRequestServiceImpl(
                    scheduleAdjustRequestMapper, scheduleLessonMapper, classGroupMapper, courseMapper,
                    periodMapper, userMapper, classroomMapper, attendanceService, operationLogService,
                    scheduleConflictService, classroomService(), substituteExecutor, parentNotifyService);
        }
        return adjustRequestService;
    }

    private static final Map<String, SFunction<ScheduleLesson, ?>> LESSON_SORT_MAP = Map.of(
            "id", ScheduleLesson::getId,
            "lessonDate", ScheduleLesson::getLessonDate,
            "startTime", ScheduleLesson::getStartTime,
            "status", ScheduleLesson::getStatus
    );

    @Override
    public Page<ScheduleLesson> pageScheduleLessons(int pageNum, int pageSize,
            String keyword, String sortField, String sortOrder,
            Long courseId, Long classId, Long teacherId, Long classroomId,
            Integer status, LocalDate dateFrom, LocalDate dateTo) {
        LambdaQueryWrapper<ScheduleLesson> wrapper = new LambdaQueryWrapper<>();
        // 过滤：课程（需通过 class_group 中转）
        if (courseId != null) {
            List<ClassGroup> classes = classGroupMapper.selectList(
                    new LambdaQueryWrapper<ClassGroup>().eq(ClassGroup::getCourseId, courseId));
            Set<Long> classIds = classes.stream().map(ClassGroup::getId).collect(Collectors.toSet());
            if (!classIds.isEmpty()) {
                wrapper.in(ScheduleLesson::getClassId, classIds);
            } else {
                wrapper.eq(ScheduleLesson::getId, -1L);
            }
        }
        if (classId != null)     wrapper.eq(ScheduleLesson::getClassId, classId);
        if (teacherId != null)   wrapper.eq(ScheduleLesson::getTeacherId, teacherId);
        if (classroomId != null) wrapper.eq(ScheduleLesson::getClassroomId, classroomId);
        if (status != null)      wrapper.eq(ScheduleLesson::getStatus, status);
        if (dateFrom != null)    wrapper.ge(ScheduleLesson::getLessonDate, dateFrom);
        if (dateTo != null)      wrapper.le(ScheduleLesson::getLessonDate, dateTo);

        // 关键字过滤下推到数据库查询，避免分页后内存过滤导致结果不正确
        if (keyword != null && !keyword.isBlank()) {
            // 转义 LIKE 元字符（与 QueryHelper.applyKeyword 一致），防止用户输入的 %/_ 被当作通配符
            String kw = keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            // 按教师姓名匹配
            List<Long> matchedTeacherIds = userMapper.selectList(
                    new LambdaQueryWrapper<User>().like(User::getRealName, kw))
                    .stream().map(User::getId).collect(Collectors.toList());
            // 按班级名称匹配
            List<Long> matchedClassIds = classGroupMapper.selectList(
                    new LambdaQueryWrapper<ClassGroup>().like(ClassGroup::getClassName, kw))
                    .stream().map(ClassGroup::getId).collect(Collectors.toList());
            // 按教室名称匹配
            List<Long> matchedRoomIds = classroomMapper.selectList(
                    new LambdaQueryWrapper<Classroom>().like(Classroom::getName, kw))
                    .stream().map(Classroom::getId).collect(Collectors.toList());
            // 按课程名称匹配（通过 class_group 中转）
            List<Long> matchedCourseIds = courseMapper.selectList(
                    new LambdaQueryWrapper<Course>().like(Course::getName, kw))
                    .stream().map(Course::getId).collect(Collectors.toList());
            if (!matchedCourseIds.isEmpty()) {
                List<Long> courseClassIds = classGroupMapper.selectList(
                        new LambdaQueryWrapper<ClassGroup>().in(ClassGroup::getCourseId, matchedCourseIds))
                        .stream().map(ClassGroup::getId).collect(Collectors.toList());
                matchedClassIds.addAll(courseClassIds);
            }

            // 所有维度均无匹配时直接返回空页
            if (matchedTeacherIds.isEmpty() && matchedClassIds.isEmpty() && matchedRoomIds.isEmpty()) {
                Page<ScheduleLesson> emptyPage = new Page<>(pageNum, pageSize);
                emptyPage.setRecords(new ArrayList<>());
                emptyPage.setTotal(0);
                return emptyPage;
            }

            // 以 OR 条件拼入主查询
            final List<Long> teacherIds = matchedTeacherIds;
            final List<Long> classIds2 = matchedClassIds;
            final List<Long> roomIds = matchedRoomIds;
            wrapper.and(w -> {
                boolean needOr = false;
                if (!teacherIds.isEmpty()) {
                    w.in(ScheduleLesson::getTeacherId, teacherIds);
                    needOr = true;
                }
                if (!classIds2.isEmpty()) {
                    if (needOr) w.or();
                    w.in(ScheduleLesson::getClassId, classIds2);
                    needOr = true;
                }
                if (!roomIds.isEmpty()) {
                    if (needOr) w.or();
                    w.in(ScheduleLesson::getClassroomId, roomIds);
                }
            });
        }

        // 默认日期升序（第六轮复测：DESC 下未来最远的课排最前、临近今天的课沉底，
        // 被复测员报为错位）。显式 sortField 仍走 LESSON_SORT_MAP 不受影响。
        QueryHelper.applySort(wrapper, sortField, sortOrder, LESSON_SORT_MAP, () -> wrapper.orderByAsc(ScheduleLesson::getLessonDate));
        Page<ScheduleLesson> page = scheduleLessonMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateScheduleNames(page.getRecords());
        return page;
    }

    private boolean matchesKeyword(ScheduleLesson s, String kw) {
        return contains(s.getCourseName(), kw)
            || contains(s.getClassName(), kw)
            || contains(s.getTeacherName(), kw)
            || contains(s.getClassroomName(), kw);
    }

    private boolean contains(String v, String kw) {
        return v != null && v.toLowerCase().contains(kw);
    }

    /** 填充排课记录的关联名称（含课程名和课程ID） */
    private void populateScheduleNames(List<ScheduleLesson> list) {
        if (list.isEmpty()) return;
        Set<Long> classIds = list.stream().map(ScheduleLesson::getClassId).collect(Collectors.toSet());
        Set<Long> teacherIds = list.stream().map(ScheduleLesson::getTeacherId).collect(Collectors.toSet());
        Set<Long> roomIds = list.stream().map(ScheduleLesson::getClassroomId).collect(Collectors.toSet());

        Map<Long, String> classNames = classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, c -> c.getClassName() != null ? c.getClassName() : "", (a, b) -> a));
        Map<Long, String> teacherNames = userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getRealName() != null ? u.getRealName() : (u.getUsername() != null ? u.getUsername() : "")));
        Map<Long, String> roomNames = classroomMapper.selectBatchIds(roomIds).stream()
                .collect(Collectors.toMap(Classroom::getId, r -> r.getName() != null ? r.getName() : "", (a, b) -> a));

        // 查询班级 → 课程映射，填充 courseId 和 courseName
        Map<Long, Long> classIdToCourseId = new HashMap<>();
        Set<Long> courseIds = new HashSet<>();
        if (!classIds.isEmpty()) {
            List<ClassGroup> groups = classGroupMapper.selectBatchIds(classIds);
            for (ClassGroup g : groups) {
                classIdToCourseId.put(g.getId(), g.getCourseId());
                if (g.getCourseId() != null) courseIds.add(g.getCourseId());
            }
        }
        Map<Long, String> courseNames = new HashMap<>();
        if (!courseIds.isEmpty()) {
            List<Map<String, Object>> raw = courseMapper.selectNamesByIdsIncludeDeleted(courseIds);
            for (Map<String, Object> row : raw) {
                courseNames.put(((Number) row.get("id")).longValue(), (String) row.get("name"));
            }
        }

        for (ScheduleLesson s : list) {
            s.setClassName(classNames.getOrDefault(s.getClassId(), ""));
            s.setTeacherName(teacherNames.getOrDefault(s.getTeacherId(), ""));
            s.setClassroomName(roomNames.getOrDefault(s.getClassroomId(), ""));
            Long cid = classIdToCourseId.get(s.getClassId());
            s.setCourseId(cid);
            s.setCourseName(cid != null ? courseNames.getOrDefault(cid, "") : "");
        }

        // 批量填充时段名称
        Set<Long> periodIds = list.stream().map(ScheduleLesson::getPeriodId)
                .filter(id -> id != null).collect(Collectors.toSet());
        if (!periodIds.isEmpty()) {
            Map<Long, String> periodNameMap = periodMapper.selectBatchIds(periodIds).stream()
                    .collect(Collectors.toMap(Period::getId, Period::getName, (a, b) -> a));
            for (ScheduleLesson s : list) {
                if (s.getPeriodId() != null) {
                    s.setPeriodName(periodNameMap.getOrDefault(s.getPeriodId(), ""));
                }
            }
        }
    }

    @Override
    public ScheduleLesson getLessonById(Long id) {
        return scheduleLessonMapper.selectById(id);
    }

    @Override
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ScheduleLesson createLesson(ScheduleLesson lesson) {
        if (lesson.getPeriodCount() != null && (lesson.getPeriodCount() < 1 || lesson.getPeriodCount() > 8)) {
            throw new BusinessException(400, "连堂数仅支持 1-8");
        }
        // 关键字段为空时冲突检测会被跳过，导致插入无效课次
        if (lesson.getLessonDate() == null || lesson.getStartTime() == null || lesson.getEndTime() == null) {
            throw new BusinessException(400, "课次日期和起止时间不能为空");
        }
        // 校验起止时间合法性
        if (!lesson.getEndTime().isAfter(lesson.getStartTime())) {
            throw new BusinessException(400, "结束时间必须晚于开始时间");
        }
        // A1：新增课次不允许落在过去日期（允许补录今天，考勤可对今天课次提交）
        TimeRules.assertNotPastDate(lesson.getLessonDate(), "上课日期");
        // 校验引用的教室存在（无外键约束，冲突检测对未知教室恒通过，会留下悬空引用）
        classroomService().validateClassroomExists(lesson.getClassroomId());
        validateTeacherAndClass(lesson.getTeacherId(), lesson.getClassId());
        // 教室容量必须容纳班级上限，否则排了也只能坐一半人
        validateClassroomCapacity(lesson.getClassId(), lesson.getClassroomId());
        // 合同强约束：开启后未签署报名合同的学员所在班级不允许开班/排课
        assertClassContracts(lesson.getClassId());
        List<String> conflicts = scheduleConflictService.checkConflict(lesson);
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "排课冲突：" + String.join("；", conflicts));
        }
        scheduleLessonMapper.insert(lesson);
        notifyLessonTeacher(lesson, "SCHEDULE_CHANGE", "新增课次安排");
        // A4：新增课次同步通知班级家长（afterCommit，失败不影响主流程）
        notifyParents(() -> parentNotifyService.notifyLessonCreated(lesson));
        return lesson;
    }

    /**
     * 教室容量校验（createLesson / updateLesson / batchCreate / quickAdjustLesson 共用）。
     *
     * <p>只在班级与教室都能查到时校验：单测里部分用例未 mock classGroupMapper，
     * 查出 null 时直接放行，避免 NPE 干扰既有断言。</p>
     */
    /** 合同强约束：班级所属课程存在未签署合同的活跃学员时禁止开班/排课（开关默认关闭）。 */
    private void assertClassContracts(Long classId) {
        if (contractGuard == null || classId == null) {
            return;
        }
        ClassGroup cg = classGroupMapper.selectById(classId);
        if (cg == null) {
            return;
        }
        contractGuard.assertClassSigned(classId, cg.getCourseId());
    }

    private void validateClassroomCapacity(Long classId, Long classroomId) {
        if (classId == null || classroomId == null) {
            return;
        }
        ClassGroup cg = classGroupMapper.selectById(classId);
        if (cg == null) return;
        if (cg.getStatus() != null && !Integer.valueOf(1).equals(cg.getStatus())) {
            throw new BusinessException(409, "班级已关闭，不能排课");
        }
        if (cg.getMaxStudentCount() == null) {
            return;
        }
        Classroom room = classroomMapper.selectById(classroomId);
        if (room == null || room.getCapacity() == null) {
            return;
        }
        if (room.getCapacity() < cg.getMaxStudentCount()) {
            throw new BusinessException(409, String.format(
                    "教室容量不足：%s 可容纳 %d 人，班级「%s」上限 %d 人",
                    room.getName(), room.getCapacity(), cg.getClassName(), cg.getMaxStudentCount()));
        }
    }

    /** 排课主数据校验：教师必须是在职启用教师，班级必须存在且开放。 */
    private void validateTeacherAndClass(Long teacherId, Long classId) {
        if (teacherId != null) {
            com.pzhu.eduadmin.modules.user.entity.User teacher = userMapper.selectById(teacherId);
            if (teacher == null) throw new BusinessException(404, "教师不存在");
            if (!"TEACHER".equals(teacher.getRoleCode())) throw new BusinessException(400, "所选用户不是教师");
            if (!Integer.valueOf(1).equals(teacher.getStatus())) throw new BusinessException(400, "该教师已停用");
            if (teacher.getLeaveDate() != null && !teacher.getLeaveDate().isAfter(java.time.LocalDate.now())) {
                throw new BusinessException(400, "该教师已离职，不能排课");
            }
        }
        if (classId != null) {
            ClassGroup cg = classGroupMapper.selectById(classId);
            if (cg == null) throw new BusinessException(404, "班级不存在");
            if (cg.getStatus() != null && !Integer.valueOf(1).equals(cg.getStatus())) {
                throw new BusinessException(409, "班级已关闭，不能排课");
            }
        }
    }

    private void notifyLessonTeacher(ScheduleLesson lesson, String type, String title) {
        if (lesson.getTeacherId() == null) return;
        final Long teacherId = lesson.getTeacherId();
        final Notification n = new Notification();
        n.setUserId(teacherId);
        n.setType(type);
        n.setTitle(title);
        n.setContent(lesson.getLessonDate() + " " + lesson.getStartTime() + "-" + lesson.getEndTime());
        n.setRelatedId(lesson.getId());
        // send() 是 @Async，会立即在独立线程入库并推送 SSE。若在事务提交前派发，
        // 一旦事务回滚（如批量排课后续插入失败），已发出的通知成为幽灵通知（课次不存在但教师已收到）。
        // 因此事务内延迟到 afterCommit 再派发；无事务时直接派发。
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        notificationService.send(teacherId, n);
                    } catch (Exception ignored) {
                        // 通知失败不影响主业务
                    }
                }
            });
        } else {
            try {
                notificationService.send(teacherId, n);
            } catch (Exception ignored) {
                // 通知失败不影响主业务
            }
        }
    }

    /**
     * INC-119：批量新增课次时按教师汇总一条通知，而不是逐课次刷屏。
     *
     * <p>家长侧早就是「按班一条汇总」（{@code notifyLessonsBatchCreated}），教师侧却仍是每节课一条：
     * 一次排 20 节课 → 教师收到 20 条只有日期的通知，既看不出班级、也淹掉了后续真正要看的调课通知。
     * 三种排课入口（单节、批量、智能/模板）的通知策略在此统一为「批量一律按人/按班汇总一条」。</p>
     */
    private void notifyLessonsBatchToTeachers(List<ScheduleLesson> lessons) {
        if (lessons == null || lessons.isEmpty()) {
            return;
        }
        Map<Long, List<ScheduleLesson>> byTeacher = new java.util.LinkedHashMap<>();
        for (ScheduleLesson lesson : lessons) {
            if (lesson.getTeacherId() == null) {
                continue;
            }
            byTeacher.computeIfAbsent(lesson.getTeacherId(), k -> new ArrayList<>()).add(lesson);
        }
        for (Map.Entry<Long, List<ScheduleLesson>> entry : byTeacher.entrySet()) {
            List<ScheduleLesson> list = entry.getValue();
            Set<Long> classIds = list.stream().map(ScheduleLesson::getClassId)
                    .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            String classNames = classIds.isEmpty() ? "" : classIds.stream()
                    .map(this::classNameQuietly)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .collect(java.util.stream.Collectors.joining("、"));
            java.time.LocalDate from = list.stream().map(ScheduleLesson::getLessonDate)
                    .filter(java.util.Objects::nonNull).min(java.time.LocalDate::compareTo).orElse(null);
            java.time.LocalDate to = list.stream().map(ScheduleLesson::getLessonDate)
                    .filter(java.util.Objects::nonNull).max(java.time.LocalDate::compareTo).orElse(null);
            final Notification n = new Notification();
            n.setUserId(entry.getKey());
            n.setType("SCHEDULE_CHANGE");
            n.setTitle("新增课次安排");
            n.setContent("已为您安排 " + list.size() + " 节课"
                    + (classNames.isEmpty() ? "" : "（班级：" + classNames + "）")
                    + (from != null ? "，时间范围 " + from + (to != null && !to.equals(from) ? " ~ " + to : "") : "")
                    + "，详见「我的课表」。");
            n.setRelatedId(list.get(0).getId());
            final Long teacherId = entry.getKey();
            runAfterCommit(() -> {
                try {
                    notificationService.send(teacherId, n);
                } catch (Exception ignored) {
                    // 通知失败不影响主业务
                }
            });
        }
    }

    private String classNameQuietly(Long classId) {
        try {
            ClassGroup cg = classGroupMapper.selectById(classId);
            return cg != null ? cg.getClassName() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 事务提交后派发（无事务时立即执行），避免回滚产生幽灵通知。
     *  复用类尾 {@code runAfterCommit(Runnable)}，此处不再重复定义。 */

    @Override
    // INC-92：更新课次要跑「冲突检测 + 落库 + 通知」，此前既无事务（updateById 与后续
    // 校验/通知不在同一事务，异常时课次已改而通知与回滚不一致），也不清看板缓存
    // （到课率、风险预警按课次统计，改时间后看板最长滞后一个 TTL），且没有并发前置条件。
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ScheduleLesson updateLesson(ScheduleLesson lesson) {
        if (lesson.getPeriodCount() != null && (lesson.getPeriodCount() < 1 || lesson.getPeriodCount() > 8)) {
            throw new BusinessException(400, "连堂数仅支持 1-8");
        }
        // 加载现有记录并合并非 null 字段，确保部分更新时冲突检测使用完整数据
        ScheduleLesson existing = scheduleLessonMapper.selectById(lesson.getId());
        if (existing == null) throw new BusinessException(404, "课次不存在或已删除");

        // 已取消(3)/已调课(4)/已完成(2)不可通过普通编辑回退或绕过考勤/薪资锁定改排课要素
        if (existing.getStatus() != null && (existing.getStatus() == 3 || existing.getStatus() == 4)) {
            throw new BusinessException(409, "已取消/已调课课次不可编辑，请使用调课/补排流程");
        }
        if (existing.getStatus() != null && existing.getStatus() == 2) {
            throw new BusinessException(409, "已完成课次不可编辑，如需调整请先走撤销结课流程");
        }

        // 有效考勤：状态 1-4 均视为已产生有效考勤记录。
        List<Attendance> lessonAttendances = attendanceService.getByLessonId(lesson.getId());
        boolean hasAttendance = lessonAttendances != null && !lessonAttendances.isEmpty();

        // INC-91：课次状态不再允许通过普通编辑（PUT）改写。
        // 结课/撤销结课/取消各自带考勤校验、薪资校验、通知与审计，走 PUT 会全部绕过：
        // 例如把已完成课次直接改回待上课，已扣课时与薪资单不会回滚，考勤仍挂着「已完成」课次。
        Integer targetStatus = lesson.getStatus();
        if (targetStatus != null && !targetStatus.equals(existing.getStatus())) {
            throw new BusinessException(409,
                    "课次状态不能通过编辑修改，请使用「确认结课 / 撤销结课 / 调课 / 删除」等专用操作");
        }
        targetStatus = null;

        // A4：合并前快照排课要素，更新后比对，用于家长「课程调整」通知
        ScheduleLesson before = new ScheduleLesson();
        before.setId(existing.getId());
        before.setStatus(existing.getStatus());
        before.setLessonDate(existing.getLessonDate());
        before.setStartTime(existing.getStartTime());
        before.setEndTime(existing.getEndTime());
        before.setTeacherId(existing.getTeacherId());
        before.setClassroomId(existing.getClassroomId());
        before.setClassId(existing.getClassId());
        before.setPeriodId(existing.getPeriodId());
        before.setPeriodCount(existing.getPeriodCount());

        if (hasAttendance) {
            // 已产生考勤的历史课次禁止改动排课要素：考勤冲销按课次当前 classId 定位账户，
            // 改班级/教师/时间会导致回冲串账或考勤与实际上课事实不一致。
            boolean fieldChanged = differs(lesson.getLessonDate(), existing.getLessonDate())
                    || differs(lesson.getStartTime(), existing.getStartTime())
                    || differs(lesson.getEndTime(), existing.getEndTime())
                    || differs(lesson.getTeacherId(), existing.getTeacherId())
                    || differs(lesson.getClassroomId(), existing.getClassroomId())
                    || differs(lesson.getClassId(), existing.getClassId())
                    || differs(lesson.getPeriodId(), existing.getPeriodId())
                    || differs(lesson.getPeriodCount(), existing.getPeriodCount());
            if (fieldChanged) {
                throw new BusinessException(409, "该课次已产生有效考勤，排课信息不可修改（仅可确认结课）");
            }
            // INC-91 后状态不再经此路径变更，排课要素又未改动，直接返回，不做无意义写入
            return existing;
        }

        if (lesson.getLessonDate() != null) existing.setLessonDate(lesson.getLessonDate());
        if (lesson.getStartTime() != null) existing.setStartTime(lesson.getStartTime());
        if (lesson.getEndTime() != null) existing.setEndTime(lesson.getEndTime());
        if (lesson.getTeacherId() != null) existing.setTeacherId(lesson.getTeacherId());
        if (lesson.getClassroomId() != null) existing.setClassroomId(lesson.getClassroomId());
        if (lesson.getClassId() != null) existing.setClassId(lesson.getClassId());
        // V56：periodId/periodCount 此前只校验未合并落库，导致接口返回 200 但数据未保存
        if (lesson.getPeriodId() != null) existing.setPeriodId(lesson.getPeriodId());
        if (lesson.getPeriodCount() != null) existing.setPeriodCount(lesson.getPeriodCount());
        if (targetStatus != null) existing.setStatus(targetStatus);

        // 变更教室时校验新教室存在（仅当请求携带 classroomId，避免误伤引用已删除教室的历史课次）
        if (lesson.getClassroomId() != null) {
            classroomService().validateClassroomExists(lesson.getClassroomId());
        }
        // 教室或班级变更后重新校验容量（existing 已合并本次请求字段）
        validateClassroomCapacity(existing.getClassId(), existing.getClassroomId());
        validateTeacherAndClass(existing.getTeacherId(), existing.getClassId());

        // 校验合并后的起止时间合法性
        if (existing.getStartTime() != null && existing.getEndTime() != null
                && !existing.getEndTime().isAfter(existing.getStartTime())) {
            throw new BusinessException(400, "结束时间必须晚于开始时间");
        }

        List<String> conflicts = scheduleConflictService.checkConflict(existing);
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "排课冲突：" + String.join("；", conflicts));
        }
        // INC-92：冲突检测与落库之间存在「先查后写」窗口——同班同时段的两次并发编辑
        // 都能通过检测、双双落库；自动结课/教务确认结课也可能在窗口内改掉状态。
        // 以读到的状态 + 时间三元组作前置条件，被抢改时 0 行受影响并返回 409。
        int rows = scheduleLessonMapper.update(existing, new LambdaUpdateWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getId, before.getId())
                .eq(ScheduleLesson::getStatus, before.getStatus())
                .eq(ScheduleLesson::getLessonDate, before.getLessonDate())
                .eq(ScheduleLesson::getStartTime, before.getStartTime())
                .eq(ScheduleLesson::getEndTime, before.getEndTime()));
        if (rows == 0) {
            throw new BusinessException(409, "课次已被其他操作变更（可能刚被结课或由他人编辑），请刷新后重试");
        }
        ScheduleLesson updated = scheduleLessonMapper.selectById(lesson.getId());
        notifyLessonTeacher(updated, "SCHEDULE_CHANGE", "课次已更新");
        // A4：排课要素（日期/时间/教室/教师/班级）确有变更才通知家长；仅改状态不打扰
        boolean scheduleChanged = !java.util.Objects.equals(before.getLessonDate(), updated.getLessonDate())
                || !java.util.Objects.equals(before.getStartTime(), updated.getStartTime())
                || !java.util.Objects.equals(before.getEndTime(), updated.getEndTime())
                || !java.util.Objects.equals(before.getTeacherId(), updated.getTeacherId())
                || !java.util.Objects.equals(before.getClassroomId(), updated.getClassroomId())
                || !java.util.Objects.equals(before.getClassId(), updated.getClassId())
                || !java.util.Objects.equals(before.getPeriodId(), updated.getPeriodId())
                || !java.util.Objects.equals(before.getPeriodCount(), updated.getPeriodCount());
        if (scheduleChanged) {
            // V43：课次时间/教室/教师/班级发生变更后，挂在原课次上的待审申请/待补课/已确认试听同步失效
            if (lessonCompletionService != null) {
                lessonCompletionService.invalidatePendingRequests(updated, "课次信息已调整");
                lessonCompletionService.cancelTrialBookingsForLesson(updated, "课次信息已调整");
            }
            notifyParents(() -> parentNotifyService.notifyLessonUpdated(before, updated));
        }
        return updated;
    }

    private boolean differs(Object requested, Object current) {
        return requested != null && !java.util.Objects.equals(requested, current);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean deleteLesson(Long id) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(id);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在");
        }
        // 仅允许删除待上课（status=1）的课次。已完成（status=2）等状态的课次
        // 可能已产生考勤扣减，直接删除会导致课时账户永久不一致（扣减无法回滚）。
        if (lesson.getStatus() != null && lesson.getStatus() != 1) {
            throw new BusinessException(409, "该课次已非待上课状态，无法删除（如需调整请使用调课/取消功能）");
        }
        // 【P0 修复】上面的状态守卫不足以保证没有课时扣减。
        // 原实现隐含假设"status=1（待上课）的课次尚无考勤"，但考勤允许对待上课课次提交
        // 并扣减课时（见 AttendanceServiceImpl），因此先考勤再删课会让已扣课时永久丢失：
        // 课次记录消失后 reverseDeductByLessonId 无从回冲，学员课时账户凭空少账且无流水。
        // 这里显式检查是否存在已扣课时的考勤，有则拒绝删除并引导走调课/取消流程。
        List<Attendance> lessonAttendances = attendanceService.getByLessonId(id);
        if (lessonAttendances != null && !lessonAttendances.isEmpty()) {
            // INC-16：原实现只拦「deductLessons>0」。补课到课（不扣课时）、请假、缺勤这几类考勤
            // 扣减为 0，删课会把这些考勤记录连同到课率分子分母一起抹掉，且无法追溯。
            boolean hasDeduction = lessonAttendances.stream()
                    .anyMatch(a -> a.getDeductLessons() != null
                            && a.getDeductLessons().compareTo(BigDecimal.ZERO) > 0);
            if (hasDeduction) {
                throw new BusinessException(409,
                        "该课次已产生课时扣减，删除将导致课时无法回冲。请使用调课或取消功能");
            }
            throw new BusinessException(409,
                    "该课次已有考勤记录（" + lessonAttendances.size() + " 条），删除会丢失考勤与到课率数据。请使用调课或取消功能");
        }
        // V43：删课前失效挂在该课次上的待审请假/调课/补课申请与已确认试听预约
        if (lessonCompletionService != null) {
            lessonCompletionService.invalidatePendingRequests(lesson, "课次已取消");
            lessonCompletionService.cancelTrialBookingsForLesson(lesson, "课次已取消");
        }
        boolean deleted = scheduleLessonMapper.deleteById(id) > 0;
        if (deleted) {
            notifyLessonTeacher(lesson, "SCHEDULE_CHANGE", "课次已取消");
            // A4：课次取消同步通知班级家长（afterCommit，失败不影响主流程）
            notifyParents(() -> parentNotifyService.notifyLessonCancelled(lesson));
        }
        // 日志失败不应影响删除结果（删除已提交）
        try {
            operationLogService.log("排课管理", "删除课次（id=" + id + "）");
        } catch (Exception ignored) {
            // 日志异常不阻断主流程
        }
        return deleted;
    }

    @Override
    public List<String> checkConflict(ScheduleLesson lesson) {
        return scheduleConflictService.checkConflict(lesson);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public void batchCreate(List<ScheduleLesson> lessons) {
        if (lessons == null || lessons.isEmpty()) {
            return;
        }
        // 批量创建同样需要逐条校验，避免空时间或非法时间段绕过冲突检测被插入
        for (int idx = 0; idx < lessons.size(); idx++) {
            ScheduleLesson lesson = lessons.get(idx);
            if (lesson == null) {
                throw new BusinessException(400, "第 " + (idx + 1) + " 节课次不能为空");
            }
            if (lesson.getPeriodCount() != null && (lesson.getPeriodCount() < 1 || lesson.getPeriodCount() > 8)) {
                throw new BusinessException(400, "第 " + (idx + 1) + " 节连堂数仅支持 1-8");
            }
            if (lesson.getLessonDate() == null || lesson.getStartTime() == null || lesson.getEndTime() == null) {
                throw new BusinessException(400, "第 " + (idx + 1) + " 节课次日期和起止时间不能为空");
            }
            if (!lesson.getEndTime().isAfter(lesson.getStartTime())) {
                throw new BusinessException(400, "第 " + (idx + 1) + " 节课次结束时间必须晚于开始时间");
            }
            // A1：批量排课同样不允许落在过去日期
            TimeRules.assertNotPastDate(lesson.getLessonDate(), "第 " + (idx + 1) + " 节上课日期");
            // INC-30：批量排课/导入同样要过教师与班级主数据校验（原实现直接跳过，
            // 可以把课排给已离职/已停用教师或已关闭班级）
            try {
                validateTeacherAndClass(lesson.getTeacherId(), lesson.getClassId());
                classroomService().validateClassroomExists(lesson.getClassroomId());
            } catch (BusinessException e) {
                throw new BusinessException(e.getCode(), "第 " + (idx + 1) + " 节：" + e.getMessage());
            }
            // 教室容量校验（与单条创建同口径）
            validateClassroomCapacity(lesson.getClassId(), lesson.getClassroomId());
            // 合同强约束：与单条创建同口径
            assertClassContracts(lesson.getClassId());
        }

        // Check intra-batch conflicts (pairwise, before DB insertion)
        // 预先加载批次内各班级的活跃学员，用于检测同一学员在同一时段被排入多个班级
        Set<Long> batchClassIds = lessons.stream().map(ScheduleLesson::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        java.util.Map<Long, Set<Long>> batchClassStudents = new java.util.HashMap<>();
        if (classStudentMapper != null && !batchClassIds.isEmpty()) {
            classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .in(ClassStudent::getClassId, batchClassIds)
                            .eq(ClassStudent::getStatus, 1))
                    .forEach(cs -> {
                        if (cs.getClassId() != null && cs.getStudentId() != null) {
                            batchClassStudents.computeIfAbsent(cs.getClassId(), k -> new java.util.HashSet<>())
                                    .add(cs.getStudentId());
                        }
                    });
        }
        for (int i = 0; i < lessons.size(); i++) {
            for (int j = i + 1; j < lessons.size(); j++) {
                ScheduleLesson a = lessons.get(i);
                ScheduleLesson b = lessons.get(j);
                if (hasTimeOverlap(a, b)) {
                    if (a.getTeacherId() != null && a.getTeacherId().equals(b.getTeacherId())) {
                        throw new BusinessException(409, "批次内排课冲突：教师 " + a.getTeacherId() + " 在同一时段有多节课");
                    }
                    if (a.getClassroomId() != null && a.getClassroomId().equals(b.getClassroomId())) {
                        throw new BusinessException(409, "批次内排课冲突：教室在同一时段被占用");
                    }
                    if (a.getClassId() != null && a.getClassId().equals(b.getClassId())) {
                        throw new BusinessException(409, "批次内排课冲突：班级在同一时段有多节课");
                    }
                    if (a.getClassId() != null && b.getClassId() != null && !a.getClassId().equals(b.getClassId())) {
                        Set<Long> sa = batchClassStudents.get(a.getClassId());
                        Set<Long> sb = batchClassStudents.get(b.getClassId());
                        if (sa != null && sb != null && sa.stream().anyMatch(sb::contains)) {
                            throw new BusinessException(409, "批次内排课冲突：同一学员在同一时段被排入多个班级");
                        }
                    }
                }
            }
        }

        List<String> allConflicts = new ArrayList<>();
        for (ScheduleLesson lesson : lessons) {
            List<String> conflicts = scheduleConflictService.checkConflict(lesson);
            if (!conflicts.isEmpty()) {
                allConflicts.addAll(conflicts);
            }
        }
        if (!allConflicts.isEmpty()) {
            throw new BusinessException(409, "批量排课存在冲突：" + String.join("；", allConflicts));
        }
        for (ScheduleLesson lesson : lessons) {
            lesson.setStatus(1);
            scheduleLessonMapper.insert(lesson);
        }
        // INC-119：教师侧同样按人汇总一条，与家长侧的按班汇总对齐
        notifyLessonsBatchToTeachers(lessons);
        // A4：批量排课按班级各发一条汇总通知（逐条通知会刷屏），afterCommit 派发
        if (parentNotifyService != null && !lessons.isEmpty()) {
            java.util.Map<Long, java.time.LocalDate[]> rangeByClass = new java.util.HashMap<>();
            for (ScheduleLesson lesson : lessons) {
                if (lesson.getClassId() == null || lesson.getLessonDate() == null) {
                    continue;
                }
                rangeByClass.computeIfAbsent(lesson.getClassId(),
                        k -> new java.time.LocalDate[]{lesson.getLessonDate(), lesson.getLessonDate()});
                java.time.LocalDate[] range = rangeByClass.get(lesson.getClassId());
                if (lesson.getLessonDate().isBefore(range[0])) range[0] = lesson.getLessonDate();
                if (lesson.getLessonDate().isAfter(range[1])) range[1] = lesson.getLessonDate();
            }
            for (java.util.Map.Entry<Long, java.time.LocalDate[]> entry : rangeByClass.entrySet()) {
                final Long classId = entry.getKey();
                final java.time.LocalDate from = entry.getValue()[0];
                final java.time.LocalDate to = entry.getValue()[1];
                final int count = (int) lessons.stream()
                        .filter(l -> classId.equals(l.getClassId())).count();
                notifyParents(() -> parentNotifyService.notifyLessonsBatchCreated(classId, from, to, count));
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public AutoScheduleResultVO autoSchedule(AutoScheduleRequest request) {
        if (scheduleLessonMapper.lockAutoSchedule() == null) {
            throw new BusinessException(500, "智能排课事务锁未初始化");
        }
        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new BusinessException(400, "排课结束日期不能早于开始日期");
        }
        if (!request.getEndTime().isAfter(request.getStartTime())) {
            throw new BusinessException(400, "结束时间必须晚于开始时间");
        }
        // A1：排课区间起点不允许早于今天（INC-36：智能排课原可整段落到过去）
        TimeRules.assertNotPastDate(request.getStartDate(), "排课开始日期");

        ClassGroup classGroup = classGroupMapper.selectById(request.getClassId());
        if (classGroup == null) throw new BusinessException(404, "班级不存在");
        if (Integer.valueOf(0).equals(classGroup.getStatus())) {
            throw new BusinessException(409, "停用班级不能排课");
        }

        User teacher = userMapper.selectById(request.getTeacherId());
        if (teacher == null || !"TEACHER".equals(teacher.getRoleCode())) {
            throw new BusinessException(404, "授课教师不存在");
        }
        if (!Integer.valueOf(1).equals(teacher.getStatus())) {
            throw new BusinessException(409, "授课教师已停用");
        }

        List<Classroom> rooms;
        if (request.getClassroomId() != null) {
            Classroom room = classroomMapper.selectById(request.getClassroomId());
            rooms = room == null ? List.of() : List.of(room);
        } else {
            rooms = classroomMapper.selectList(
                    new LambdaQueryWrapper<Classroom>()
                            .eq(Classroom::getStatus, 1)
                            .orderByAsc(Classroom::getCapacity));
        }
        int requiredCapacity = classGroup.getMaxStudentCount() == null ? 0 : classGroup.getMaxStudentCount();
        rooms = rooms.stream()
                .filter(room -> Integer.valueOf(1).equals(room.getStatus()))
                .filter(room -> room.getCapacity() != null && room.getCapacity() >= requiredCapacity)
                .toList();
        if (rooms.isEmpty()) throw new BusinessException(409, "没有容量满足要求的可用教室");

        Set<Integer> weekdays = request.getWeekdays() == null || request.getWeekdays().isEmpty()
                ? Set.of(request.getStartDate().getDayOfWeek().getValue())
                : new HashSet<>(request.getWeekdays());
        // 教师单日课次上限：先统计候选区间内该教师已有课次（待上课/已完成）按日期的负载
        Map<LocalDate, Long> teacherDailyLoad = new HashMap<>();
        if (request.getMaxLessonsPerDay() != null) {
            scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                            .eq(ScheduleLesson::getTeacherId, request.getTeacherId())
                            .between(ScheduleLesson::getLessonDate, request.getStartDate(), request.getEndDate())
                            .in(ScheduleLesson::getStatus, List.of(1, 2)))
                    .forEach(lesson -> teacherDailyLoad.merge(lesson.getLessonDate(), 1L, Long::sum));
        }
        List<ScheduleLesson> generated = new ArrayList<>();
        List<AutoScheduleResultVO.Item> items = new ArrayList<>();
        int postponedDays = 0;
        int avoidedConflicts = 0;
        LocalDate date = request.getStartDate();
        while (!date.isAfter(request.getEndDate()) && generated.size() < request.getLessonCount()) {
            if (weekdays.contains(date.getDayOfWeek().getValue())) {
                // 候选日该教师课次已达上限：跳过该日期，把课次顺延到后续可用日期
                if (request.getMaxLessonsPerDay() != null
                        && teacherDailyLoad.getOrDefault(date, 0L) >= request.getMaxLessonsPerDay()) {
                    postponedDays++;
                    date = date.plusDays(1);
                    continue;
                }
                for (Classroom room : rooms) {
                    ScheduleLesson candidate = new ScheduleLesson();
                    candidate.setClassId(request.getClassId());
                    candidate.setTeacherId(request.getTeacherId());
                    candidate.setClassroomId(room.getId());
                    candidate.setLessonDate(date);
                    candidate.setStartTime(request.getStartTime());
                    candidate.setEndTime(request.getEndTime());
                    candidate.setStatus(1);
                    List<String> conflicts = scheduleConflictService.checkConflict(candidate);
                    if (conflicts.isEmpty()) {
                        generated.add(candidate);
                        items.add(AutoScheduleResultVO.Item.of(candidate,
                                buildAutoScheduleReason(request, classGroup, room,
                                        postponedDays, avoidedConflicts)));
                        postponedDays = 0;
                        avoidedConflicts = 0;
                        break;
                    }
                    avoidedConflicts += conflicts.size();
                }
            }
            date = date.plusDays(1);
        }

        if (generated.size() < request.getLessonCount()) {
            throw new BusinessException(409, "指定日期范围内无法生成足够的无冲突课次");
        }
        batchCreate(generated);

        AutoScheduleResultVO result = new AutoScheduleResultVO();
        result.setRequestedCount(request.getLessonCount());
        result.setGeneratedCount(generated.size());
        result.setItems(items);
        return result;
    }

    /** 生成单条课次的可解释排课依据（容量最省教室 / 避开 N 个冲突 / 教师单日上限顺延） */
    private String buildAutoScheduleReason(AutoScheduleRequest request, ClassGroup classGroup,
                                           Classroom room, int postponedDays, int avoidedConflicts) {
        StringBuilder reason = new StringBuilder();
        if (postponedDays > 0) {
            reason.append("教师单日上限已满，顺延").append(postponedDays).append("个候选日后排入；");
        }
        String classCapacity = classGroup.getMaxStudentCount() == null
                ? "未设置" : classGroup.getMaxStudentCount() + "人";
        if (request.getClassroomId() != null) {
            reason.append("使用指定教室「").append(room.getName()).append("」（容量")
                    .append(room.getCapacity()).append("人，班级").append(classCapacity).append("）；");
        } else {
            reason.append("选择容量最省的可用教室「").append(room.getName()).append("」（容量")
                    .append(room.getCapacity()).append("人，班级").append(classCapacity).append("）；");
        }
        if (avoidedConflicts > 0) {
            reason.append("已避开").append(avoidedConflicts).append("个冲突；");
        } else {
            reason.append("无冲突；");
        }
        reason.append("排入课表");
        return reason.toString();
    }

    @Override
    public Page<Classroom> pageClassrooms(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        return classroomService().pageClassrooms(pageNum, pageSize, keyword, sortField, sortOrder);
    }

    @Override
    public Classroom getClassroomById(Long id) {
        return classroomService().getClassroomById(id);
    }

    @Override
    public Classroom createClassroom(Classroom classroom) {
        return classroomService().createClassroom(classroom);
    }

    @Override
    public Classroom updateClassroom(Classroom classroom) {
        return classroomService().updateClassroom(classroom);
    }

    @Override
    public boolean deleteClassroom(Long id) {
        return classroomService().deleteClassroom(id);
    }

    @Override
    public Page<RoomBooking> pageRoomBookings(int pageNum, int pageSize, Long classroomId, String keyword) {
        return classroomService().pageRoomBookings(pageNum, pageSize, classroomId, keyword);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RoomBooking createRoomBooking(RoomBooking booking) {
        return classroomService().createRoomBooking(booking);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteRoomBooking(Long id) {
        return classroomService().deleteRoomBooking(id);
    }

    @Override
    public Page<AdjustRequestVO> pageAdjustRequests(int pageNum, int pageSize, Integer status) {
        return adjustRequestService().pageAdjustRequests(pageNum, pageSize, status);
    }

    @Override
    public Page<AdjustRequestVO> pageTeacherAdjustRequests(Long userId, int pageNum, int pageSize) {
        return adjustRequestService().pageTeacherAdjustRequests(userId, pageNum, pageSize);
    }

    @Override
    public ScheduleAdjustRequest createAdjustRequest(ScheduleAdjustRequest request) {
        return adjustRequestService().createAdjustRequest(request);
    }

    @Override
    public java.util.List<com.pzhu.eduadmin.modules.schedule.dto.AdjustSlotVO> listAdjustSlots(Long lessonId,
            java.time.LocalDate date) {
        return adjustRequestService().listAdjustSlots(lessonId, date);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScheduleAdjustRequest auditAdjustRequest(Long id, Integer status, Long auditorId, String remark) {
        return adjustRequestService().auditAdjustRequest(id, status, auditorId, remark);
    }

    // ============ P1 快速调课（教务拖拽） ============

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ScheduleLesson quickAdjustLesson(Long id, QuickAdjustRequest request) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(id);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在或已删除");
        }
        // 仅待上课课次可快速调课；已完成/已取消/已调课需走对应专用流程
        if (!Integer.valueOf(1).equals(lesson.getStatus())) {
            throw new BusinessException(409, "仅待上课课次可快速调课，已完成/已取消/已调课课次请使用调课或取消流程");
        }
        if (lesson.getLessonDate() == null || lesson.getStartTime() == null || lesson.getEndTime() == null) {
            throw new BusinessException(409, "课次缺少完整上课时间，无法调课");
        }
        LocalDate today = LocalDate.now();
        // 已过去的课次不可调整
        if (lesson.getLessonDate().isBefore(today)) {
            throw new BusinessException(400, "已开始的过去课次不可调课");
        }
        // 今天且当前时间已过开始时间 → 已开始，禁止拖拽
        if (lesson.getLessonDate().equals(today) && !lesson.getStartTime().isAfter(LocalTime.now())) {
            throw new BusinessException(409, "该课次已开始，无法快速调课");
        }
        // 入参合法性
        if (request.getLessonDate() == null || request.getStartTime() == null || request.getEndTime() == null) {
            throw new BusinessException(400, "目标日期和起止时间不能为空");
        }
        if (!request.getEndTime().isAfter(request.getStartTime())) {
            throw new BusinessException(400, "结束时间必须晚于开始时间");
        }
        // A1：目标时刻粒度校验——过去日期拦，「今天但开始时刻已过」同样拦（INC-36）
        TimeRules.assertNotPastStart(request.getLessonDate(), request.getStartTime(), "目标日期");
        // 快速调课与普通编辑同口径：已有考勤的课次不可改时间（避免考勤/薪资串账），教师与班级必须仍有效
        List<com.pzhu.eduadmin.modules.attendance.entity.Attendance> quickAttendances =
                attendanceService.getByLessonId(id);
        if (quickAttendances != null && !quickAttendances.isEmpty()) {
            throw new BusinessException(409, "该课次已产生有效考勤，排课信息不可修改");
        }
        validateTeacherAndClass(lesson.getTeacherId(), lesson.getClassId());
        // 教室存在且启用（无物理外键，历史/停用教室需显式拦截）
        classroomService().validateClassroomExists(lesson.getClassroomId());
        // 拖拽调课沿用原教室，但班级人数可能已增加，仍需容量校验
        validateClassroomCapacity(lesson.getClassId(), lesson.getClassroomId());

        // 以原课次身份构造目标载荷做冲突预检（checkConflict 会忽略同 id 的自冲突）
        ScheduleLesson probe = new ScheduleLesson();
        probe.setId(lesson.getId());
        probe.setClassId(lesson.getClassId());
        probe.setTeacherId(lesson.getTeacherId());
        probe.setClassroomId(lesson.getClassroomId());
        probe.setLessonDate(request.getLessonDate());
        probe.setStartTime(request.getStartTime());
        probe.setEndTime(request.getEndTime());
        List<String> conflicts = scheduleConflictService.checkConflict(probe);
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "快速调课冲突：" + String.join("；", conflicts));
        }

        // CAS 原子更新（防并发覆盖）：
        // 快速调课是"直接改时间、status 保持 1"，仅按 status=1 更新无法阻止同状态并发编辑——
        // T1 先提交后 status 仍为 1，T2 的 CAS 若只校验 status 会静默覆盖 T1。
        // 因此 WHERE 追加方法开头读取的"旧时间"条件：并发第二笔读到的仍是旧快照，
        // 更新时旧时间已不匹配 → updated=0 → 409，避免丢失先提交教务的改动与其通知。
        int updated = scheduleLessonMapper.update(null, new LambdaUpdateWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getId, id)
                .eq(ScheduleLesson::getStatus, 1)
                .eq(ScheduleLesson::getLessonDate, lesson.getLessonDate())
                .eq(ScheduleLesson::getStartTime, lesson.getStartTime())
                .eq(ScheduleLesson::getEndTime, lesson.getEndTime())
                .set(ScheduleLesson::getLessonDate, request.getLessonDate())
                .set(ScheduleLesson::getStartTime, request.getStartTime())
                .set(ScheduleLesson::getEndTime, request.getEndTime()));
        if (updated == 0) {
            throw new BusinessException(409, "课次已被其他教务调整，请刷新后重试");
        }

        // INC-163：时间已被教务搬走，该课次上「按旧时间提出」的待审调课申请立即失效并告知申请人。
        // 收尾只处理调课单：请假针对的还是同一节课，补课安排也随课次一起搬家，都不该撤销。
        if (lessonCompletionService != null) {
            try {
                int invalidated = lessonCompletionService.invalidatePendingAdjustRequests(
                        lesson, "课次时间已被教务直接调整");
                if (invalidated > 0) {
                    log.info("快速调课 lessonId={}：{} 条待审调课申请已失效", id, invalidated);
                }
            } catch (Exception e) {
                log.warn("快速调课收尾待审调课申请失败: lessonId={}", id, e);
            }
        }

        // 已确认试听预约随课次搬家：时间变更需同步取消/告知，避免家长按旧时间到店
        if (lessonCompletionService != null) {
            try {
                lessonCompletionService.cancelTrialBookingsForLesson(lesson, "课次时间已调整");
            } catch (Exception e) {
                log.warn("快速调课处理试听预约失败: lessonId={}", id, e);
            }
        }

        // 旧时间信息用于文案/审计
        LocalDate oldDate = lesson.getLessonDate();
        LocalTime oldStart = lesson.getStartTime();
        LocalTime oldEnd = lesson.getEndTime();

        ScheduleLesson updatedLesson = scheduleLessonMapper.selectById(id);
        populateScheduleNames(List.of(updatedLesson));

        // 通知影响范围（在事务内解析，afterCommit 派发，避免幽灵通知）
        Set<Long> parentIds = resolveParentIds(lesson.getClassId());
        String reason = request.getReason() == null || request.getReason().isBlank()
                ? "教务快速调课" : request.getReason().trim();

        final String changeDesc = oldDate + " " + oldStart + "-" + oldEnd
                + " 调整为 " + request.getLessonDate() + " " + request.getStartTime() + "-" + request.getEndTime();
        final Long relatedId = id;

        runAfterCommit(() -> {
            try {
                if (lesson.getTeacherId() != null) {
                    Notification teacherNotification = new Notification();
                    teacherNotification.setUserId(lesson.getTeacherId());
                    teacherNotification.setType("SCHEDULE_CHANGE");
                    teacherNotification.setTitle("课次时间已调整");
                    teacherNotification.setContent(changeDesc + "（原因：" + reason + "）");
                    teacherNotification.setRelatedId(relatedId);
                    notificationService.send(lesson.getTeacherId(), teacherNotification);
                }
                if (!parentIds.isEmpty()) {
                    Notification parentNotification = new Notification();
                    parentNotification.setType("SCHEDULE_CHANGE");
                    parentNotification.setTitle("课程时间调整通知");
                    parentNotification.setContent("您孩子所在班级的课程时间已调整：" + changeDesc);
                    parentNotification.setRelatedId(relatedId);
                    notificationService.sendToUsers(new ArrayList<>(parentIds), parentNotification);
                }
            } catch (Exception e) {
                log.warn("快速调课通知发送失败, lessonId={}", id, e);
            }
        });

        // 操作日志（失败不影响主流程）
        try {
            operationLogService.log("排课管理", "快速调课（课次id=" + id + "，"
                    + oldDate + " " + oldStart + "-" + oldEnd + " → "
                    + request.getLessonDate() + " " + request.getStartTime() + "-" + request.getEndTime()
                    + "，原因：" + reason + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return updatedLesson;
    }

    @Override
    public Map<String, Object> getNotifyScope(Long id) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(id);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在或已删除");
        }
        Long teacherId = lesson.getTeacherId();
        String teacherName = "";
        if (teacherId != null) {
            User teacher = userMapper.selectById(teacherId);
            if (teacher != null) {
                teacherName = teacher.getRealName() != null && !teacher.getRealName().isBlank()
                        ? teacher.getRealName()
                        : (teacher.getUsername() != null ? teacher.getUsername() : "");
            }
        }
        int parentCount = resolveParentIds(lesson.getClassId()).size();
        return Map.of(
                "teacherId", teacherId == null ? 0L : teacherId,
                "teacherName", teacherName,
                "parentCount", parentCount);
    }

    /** 解析某班级在班学员的去重家长 userId 集合 */
    private Set<Long> resolveParentIds(Long classId) {
        if (classId == null || classStudentMapper == null || parentStudentMapper == null) {
            return java.util.Collections.emptySet();
        }
        List<ClassStudent> classStudents = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classId)
                        .eq(ClassStudent::getStatus, 1));
        if (classStudents.isEmpty()) {
            return java.util.Collections.emptySet();
        }
        Set<Long> studentIds = classStudents.stream()
                .map(ClassStudent::getStudentId).collect(Collectors.toSet());
        return parentStudentMapper.selectList(
                        new LambdaQueryWrapper<ParentStudent>().in(ParentStudent::getStudentId, studentIds))
                .stream().map(ParentStudent::getParentUserId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /** 有事务时 afterCommit 派发，无事务直接派发（通知失败不影响主业务） */
    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (Exception ignored) {
                        // 通知失败不影响主业务
                    }
                }
            });
        } else {
            try {
                action.run();
            } catch (Exception ignored) {
                // 通知失败不影响主业务
            }
        }
    }

    /**
     * A4 家长通知统一派发口：parentNotifyService 未注入（纯单测）时直接跳过，
     * 派发时机复用 {@link #runAfterCommit}（事务内延迟到提交后，避免幽灵通知）。
     */
    private void notifyParents(Runnable task) {
        if (parentNotifyService == null) {
            return;
        }
        runAfterCommit(task);
    }

    /** 判断两个课次是否在同一天且时间段有重叠（复用 ScheduleConflictServiceImpl 的重叠公式） */
    private boolean hasTimeOverlap(ScheduleLesson a, ScheduleLesson b) {
        if (a.getLessonDate() == null || b.getLessonDate() == null) return false;
        if (!a.getLessonDate().equals(b.getLessonDate())) return false;
        if (a.getStartTime() == null || a.getEndTime() == null) return false;
        if (b.getStartTime() == null || b.getEndTime() == null) return false;
        return a.getStartTime().isBefore(b.getEndTime()) && a.getEndTime().isAfter(b.getStartTime());
    }
}