package com.pzhu.eduadmin.modules.salary.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.salary.entity.SalaryAdjustment;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryAdjustmentMapper;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryRuleMapper;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SalaryServiceImpl implements SalaryService {

    private final SalaryRuleMapper salaryRuleMapper;
    private final TeacherSalaryMapper teacherSalaryMapper;
    private final SalaryAdjustmentMapper salaryAdjustmentMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final AttendanceMapper attendanceMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final UserMapper userMapper;
    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;

    /**
     * 自身代理（INC-23）：批量结算里逐个教师调用 calculateSalary 时，
     * 若直接 this.calculateSalary(...) 会绕过 Spring 事务代理，@Transactional 形同虚设——
     * 单个教师算到一半失败（薪资主表已插、明细未插）会留下半条脏数据，且失败的那次不回滚。
     * 用手工注入的自身代理调用，才能让每个教师各自一个独立事务、"单教师失败不阻断整体"真正成立。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private SalaryService self;

    /** INC-98：薪资调整的教师侧通知；可选注入，避免破坏手工构造的单测。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService;

    private static final Map<String, SFunction<SalaryRule, ?>> RULE_SORT_MAP = Map.of("id", SalaryRule::getId);
    private static final Map<String, SFunction<TeacherSalary, ?>> SALARY_SORT_MAP = Map.of(
            "id", TeacherSalary::getId, "salaryMonth", TeacherSalary::getSalaryMonth,
            "totalAmount", TeacherSalary::getTotalAmount, "calcSnapshotTime", TeacherSalary::getCalcSnapshotTime
    );

    @Override
    public Page<SalaryRule> pageSalaryRules(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        LambdaQueryWrapper<SalaryRule> wrapper = new LambdaQueryWrapper<>();
        applyTeacherKeywordFilter(wrapper, keyword);
        QueryHelper.applySort(wrapper, sortField, sortOrder, RULE_SORT_MAP, () -> wrapper.orderByDesc(SalaryRule::getId));
        Page<SalaryRule> page = salaryRuleMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateSalaryRuleNames(page.getRecords());
        return page;
    }

    private void applyTeacherKeywordFilter(LambdaQueryWrapper<SalaryRule> wrapper, String keyword) {
        Set<Long> teacherIds = findTeacherIdsByName(keyword);
        if (teacherIds != null) {
            // 空集合会生成非法 "teacher_id IN ()"，用 -1 哨兵确保合法地返回空结果
            wrapper.in(SalaryRule::getTeacherId, teacherIds.isEmpty() ? Set.of(-1L) : teacherIds);
        }
    }

    private void populateSalaryRuleNames(List<SalaryRule> list) {
        if (list.isEmpty()) return;
        Set<Long> teacherIds = list.stream().map(SalaryRule::getTeacherId).collect(Collectors.toSet());
        Set<Long> courseIds = list.stream().map(SalaryRule::getCourseId).collect(Collectors.toSet());
        Map<Long, String> teacherNames = userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        Map<Long, String> courseNames = courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
        for (SalaryRule r : list) {
            r.setTeacherName(teacherNames.getOrDefault(r.getTeacherId(), ""));
            r.setCourseName(courseNames.getOrDefault(r.getCourseId(), ""));
        }
    }

    @Override
    public SalaryRule createSalaryRule(SalaryRule rule) {
        if (rule.getTeacherId() == null) {
            throw new BusinessException(400, "教师不能为空");
        }
        if (rule.getCourseId() == null) {
            throw new BusinessException(400, "课程不能为空");
        }
        com.pzhu.eduadmin.modules.user.entity.User teacher = userMapper.selectById(rule.getTeacherId());
        if (teacher == null || !"TEACHER".equals(teacher.getRoleCode())) {
            throw new BusinessException(400, "只能为教师角色配置薪资规则");
        }
        if (teacher.getStatus() != null && !Integer.valueOf(1).equals(teacher.getStatus())) {
            throw new BusinessException(400, "该教师已停用，无法配置薪资规则");
        }
        if (courseMapper.selectById(rule.getCourseId()) == null) {
            throw new BusinessException(404, "课程不存在");
        }
        if (rule.getLessonUnitPrice() == null || rule.getLessonUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课时单价必须大于0");
        }
        if (rule.getSubstituteRate() == null) rule.setSubstituteRate(BigDecimal.ONE);
        if (rule.getSubstituteRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "代课系数必须大于0");
        }
        // 检查教师+课程唯一性（@TableLogic 会自动过滤已删除行，这里只比较在用规则）
        Long existCount = salaryRuleMapper.selectCount(
                new LambdaQueryWrapper<SalaryRule>()
                        .eq(SalaryRule::getTeacherId, rule.getTeacherId())
                        .eq(SalaryRule::getCourseId, rule.getCourseId()));
        if (existCount > 0) {
            throw new BusinessException(409, "该教师在此课程已有薪资规则，不可重复创建");
        }

        // INC-99：此前 uk_teacher_course 是物理唯一键且不含 is_deleted，规则一旦被逻辑删除，
        // 该教师该课程就永久建不回来（insert 撞键），而核算又因查不到规则恒报「未配置薪资规则」。
        // 现在唯一键降级为普通索引（见 sql/schema.sql），这里优先复活最近一条已删除规则并覆盖费率，
        // 保证同一 (教师, 课程) 始终只有一条在用规则，且历史删除记录可复用而非无限堆积新行。
        SalaryRule softDeleted = salaryRuleMapper.selectSoftDeleted(rule.getTeacherId(), rule.getCourseId());
        if (softDeleted != null) {
            int revived = salaryRuleMapper.reviveWithParams(softDeleted.getId(),
                    rule.getLessonUnitPrice(), rule.getSubstituteRate());
            if (revived > 0) {
                operationLogService.log("薪资管理", "重建薪资规则（复用了此前删除的规则：教师="
                        + nameResolver.getUserDisplayName(rule.getTeacherId())
                        + "，课程=" + nameResolver.getCourseName(rule.getCourseId())
                        + "，课时单价=" + rule.getLessonUnitPrice()
                        + "，代课系数=" + rule.getSubstituteRate() + "，规则id=" + softDeleted.getId() + "）",
                        "SALARY_RULE", softDeleted.getId());
                return salaryRuleMapper.selectById(softDeleted.getId());
            }
        }

        try {
            salaryRuleMapper.insert(rule);
        } catch (DuplicateKeyException e) {
            // 并发创建同一 (教师, 课程)：回读已存在行并给出可操作提示
            throw new BusinessException(409, "该教师在此课程已有薪资规则，请刷新后编辑现有规则");
        }
        operationLogService.log("薪资管理", "新增薪资规则（教师=" + nameResolver.getUserDisplayName(rule.getTeacherId())
                + "，课程=" + nameResolver.getCourseName(rule.getCourseId())
                + "，课时单价=" + rule.getLessonUnitPrice()
                + "，代课系数=" + rule.getSubstituteRate() + "，规则id=" + rule.getId() + "）",
                "SALARY_RULE", rule.getId());
        return rule;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalaryRule updateSalaryRule(SalaryRule rule) {
        SalaryRule existing = salaryRuleMapper.selectById(rule.getId());
        if (existing == null) {
            throw new BusinessException(404, "薪资规则不存在");
        }
        if (rule.getLessonUnitPrice() != null && rule.getLessonUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课时单价必须大于0");
        }
        if (rule.getSubstituteRate() != null && rule.getSubstituteRate().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "代课系数必须大于0");
        }
        // 禁止修改 teacherId/courseId，防止历史薪资重算使用错误费率
        rule.setTeacherId(null);
        rule.setCourseId(null);
        // INC-105：费率直接决定老师工资，此前改了不留任何痕迹，出问题无法回溯是谁改的。
        // 表上无 version 列，故用「旧值→新值」快照走严格日志（日志写失败则整笔回滚）。
        int affected = salaryRuleMapper.updateById(rule);
        if (affected == 0) {
            throw new BusinessException(409, "薪资规则已被变更，请刷新后重试");
        }
        SalaryRule saved = salaryRuleMapper.selectById(rule.getId());
        BigDecimal newPrice = saved.getLessonUnitPrice();
        BigDecimal newRate = saved.getSubstituteRate();
        boolean changed = existing.getLessonUnitPrice() == null
                ? newPrice != null
                : existing.getLessonUnitPrice().compareTo(newPrice) != 0
                || (existing.getSubstituteRate() == null
                    ? newRate != null
                    : existing.getSubstituteRate().compareTo(newRate) != 0);
        if (changed) {
            operationLogService.logStrict("薪资管理", "修改薪资规则费率（教师="
                    + nameResolver.getUserDisplayName(existing.getTeacherId())
                    + "，课程=" + nameResolver.getCourseName(existing.getCourseId())
                    + "，课时单价 " + existing.getLessonUnitPrice() + "→" + newPrice
                    + "，代课系数 " + existing.getSubstituteRate() + "→" + newRate
                    + "，规则id=" + rule.getId() + "）", "SALARY_RULE", rule.getId());
        }
        return saved;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSalaryRule(Long id) {
        SalaryRule existing = salaryRuleMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "薪资规则不存在");
        }
        // INC-99/105：删除会影响该教师后续核算取价，必须留痕；
        // 重复删除（已不存在）不再静默成功，避免前端以为删掉了别的规则。
        salaryRuleMapper.deleteById(id);
        operationLogService.logStrict("薪资管理", "删除薪资规则（教师="
                + nameResolver.getUserDisplayName(existing.getTeacherId())
                + "，课程=" + nameResolver.getCourseName(existing.getCourseId())
                + "，课时单价=" + existing.getLessonUnitPrice()
                + "，代课系数=" + existing.getSubstituteRate() + "，规则id=" + id + "）", "SALARY_RULE", id);
    }

    @Override
    public Page<TeacherSalary> pageTeacherSalaries(int pageNum, int pageSize, String keyword, Integer status, String month, String sortField, String sortOrder) {
        LambdaQueryWrapper<TeacherSalary> wrapper = new LambdaQueryWrapper<>();
        Set<Long> teacherIds = findTeacherIdsByName(keyword);
        if (teacherIds != null) {
            // 空集合会生成非法 "teacher_id IN ()"，用 -1 哨兵确保合法地返回空结果
            wrapper.in(TeacherSalary::getTeacherId, teacherIds.isEmpty() ? Set.of(-1L) : teacherIds);
        }
        if (status != null) {
            wrapper.eq(TeacherSalary::getStatus, status);
        }
        if (month != null && !month.isBlank()) {
            wrapper.eq(TeacherSalary::getSalaryMonth, month);
        }
        QueryHelper.applySort(wrapper, sortField, sortOrder, SALARY_SORT_MAP, () -> wrapper.orderByDesc(TeacherSalary::getSalaryMonth));
        Page<TeacherSalary> page = teacherSalaryMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateTeacherSalaryNames(page.getRecords());
        return page;
    }

    @Override
    public Page<TeacherSalary> pageMySalaries(Long teacherId, int pageNum, int pageSize, String month) {
        LambdaQueryWrapper<TeacherSalary> wrapper = new LambdaQueryWrapper<>();
        // 强制按本人过滤：这是行级数据隔离的唯一保证点
        wrapper.eq(TeacherSalary::getTeacherId, teacherId);
        if (month != null && !month.isBlank()) {
            wrapper.eq(TeacherSalary::getSalaryMonth, month);
        }
        wrapper.orderByDesc(TeacherSalary::getSalaryMonth);
        Page<TeacherSalary> page = teacherSalaryMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateTeacherSalaryNames(page.getRecords());
        return page;
    }

    /**
     * 按教师姓名模糊匹配用户表，返回匹配的教师 userId 集合。
     * 返回 null 表示未传 keyword（不加过滤）；返回空集合则不应有匹配记录。
     */
    private Set<Long> findTeacherIdsByName(String keyword) {
        if (!StringUtils.hasText(keyword)) return null;
        List<User> matched = userMapper.selectList(
                new LambdaQueryWrapper<User>().like(User::getRealName, keyword));
        if (matched.isEmpty()) return Collections.emptySet();
        return matched.stream().map(User::getId).collect(Collectors.toSet());
    }

    private void populateTeacherSalaryNames(List<TeacherSalary> list) {
        if (list.isEmpty()) return;
        Set<Long> teacherIds = list.stream().map(TeacherSalary::getTeacherId).collect(Collectors.toSet());
        Map<Long, String> teacherNames = userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        for (TeacherSalary s : list) {
            s.setTeacherName(teacherNames.getOrDefault(s.getTeacherId(), ""));
        }
    }

    // ==================== 薪资自动核算 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TeacherSalary calculateSalary(String salaryMonth, Long teacherId, BigDecimal bonusAmount) {
        return calculateSalary(salaryMonth, teacherId, bonusAmount, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TeacherSalary calculateSalary(String salaryMonth, Long teacherId, BigDecimal bonusAmount, boolean force) {
        if (bonusAmount == null) bonusAmount = BigDecimal.ZERO;

        YearMonth ym;
        try {
            ym = YearMonth.parse(salaryMonth);
        } catch (DateTimeParseException e) {
            throw new BusinessException(400, "salaryMonth格式不正确，应为yyyy-MM");
        }
        LocalDateTime calcSnapshot = LocalDateTime.now();

        // 核算月份日期范围
        LocalDate monthStart = ym.atDay(1);
        LocalDate monthEnd = ym.atEndOfMonth();

        // 1. 查询该教师当月所有已完成课次（status=2 已完成），排除代课课次（代课单独核算）
        List<ScheduleLesson> mainLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .eq(ScheduleLesson::getStatus, 2) // 已完成
                        .ge(ScheduleLesson::getLessonDate, monthStart)
                        .le(ScheduleLesson::getLessonDate, monthEnd)
                        .isNull(ScheduleLesson::getSourceLessonId) // 排除代课课次，避免双重计算
                        .orderByAsc(ScheduleLesson::getLessonDate));

        // 2. 查询该教师当月所有代课课次（sourceLessonId 不为空表示是代课）
        List<ScheduleLesson> substituteLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .eq(ScheduleLesson::getStatus, 2) // 已完成
                        .ge(ScheduleLesson::getLessonDate, monthStart)
                        .le(ScheduleLesson::getLessonDate, monthEnd)
                        .isNotNull(ScheduleLesson::getSourceLessonId));

        // 收集所有需要校验考勤的课次 ID（主讲 + 代课）
        Set<Long> allLessonIds = new HashSet<>();
        mainLessons.forEach(l -> allLessonIds.add(l.getId()));
        substituteLessons.forEach(l -> allLessonIds.add(l.getId()));

        // 批量查询所有课次的考勤记录：
        // 1) lessonAttendanceMap 仅统计 1-到课/2-迟到（真正授课的课次才计薪）；
        // 2) lessonsWithValidAttendance 按「已完成 + 有效考勤(1-4)」口径判断课次是否已录入考勤。
        Map<Long, Long> lessonAttendanceMap;
        Set<Long> lessonsWithValidAttendance;
        Set<Long> allLeaveLessonIds = new HashSet<>();
        if (!allLessonIds.isEmpty()) {
            List<Attendance> attendanceRecords = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>()
                            .in(Attendance::getLessonId, allLessonIds)
                            .in(Attendance::getStatus, 1, 2, 3, 4));
            lessonAttendanceMap = attendanceRecords.stream()
                    .filter(a -> Integer.valueOf(1).equals(a.getStatus()) || Integer.valueOf(2).equals(a.getStatus()))
                    .collect(Collectors.groupingBy(Attendance::getLessonId, Collectors.counting()));
            lessonsWithValidAttendance = attendanceRecords.stream()
                    .map(Attendance::getLessonId)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toSet());
            // 全班请假/缺勤：有效考勤只有 3/4，没有任何 1/2。仍按一节计薪，但汇总时提示。
            Map<Long, List<Attendance>> byLesson = attendanceRecords.stream()
                    .collect(Collectors.groupingBy(Attendance::getLessonId));
            byLesson.forEach((lessonId, list) -> {
                boolean onlyLeave = list.stream().allMatch(a -> Integer.valueOf(3).equals(a.getStatus())
                        || Integer.valueOf(4).equals(a.getStatus()));
                if (onlyLeave) {
                    allLeaveLessonIds.add(lessonId);
                }
            });
        } else {
            lessonAttendanceMap = Collections.emptyMap();
            lessonsWithValidAttendance = Collections.emptySet();
        }

        // 已完成但无任何有效考勤的课次：直接核算会静默按 0 计薪，必须在写库前阻断；
        // 教务确认已核对（如历史课次确实未点名）时可显式 force=true 继续。
        List<ScheduleLesson> attendanceGaps = new java.util.ArrayList<>();
        for (ScheduleLesson lesson : mainLessons) {
            if (!lessonsWithValidAttendance.contains(lesson.getId())) {
                attendanceGaps.add(lesson);
            }
        }
        for (ScheduleLesson lesson : substituteLessons) {
            if (!lessonsWithValidAttendance.contains(lesson.getId())) {
                attendanceGaps.add(lesson);
            }
        }
        if (!attendanceGaps.isEmpty()) {
            if (!force) {
                String sample = attendanceGaps.stream().limit(3)
                        .map(l -> l.getLessonDate() + " " + (l.getStartTime() != null ? l.getStartTime() : ""))
                        .collect(Collectors.joining("、"));
                throw new BusinessException(409, String.format(
                        "该教师 %s 有 %d 节已完成课次未录入有效考勤（%s%s），核算后这些课时不会计入薪资。"
                                + "请先补录考勤，或选择「强制核算」确认继续。",
                        salaryMonth, attendanceGaps.size(), sample, attendanceGaps.size() > 3 ? " 等" : ""));
            }
            log.warn("[salary] 强制核算忽略无考勤课次: teacherId={}, month={}, lessons={}",
                    teacherId, salaryMonth, attendanceGaps.size());
        }

        // 5. 读取该教师全部薪资规则，按创建时间排序，取第一条作为兜底
        List<SalaryRule> rules = salaryRuleMapper.selectList(
                new LambdaQueryWrapper<SalaryRule>()
                        .eq(SalaryRule::getTeacherId, teacherId)
                        .orderByAsc(SalaryRule::getCreateTime));
        if (rules == null || rules.isEmpty()) {
            throw new BusinessException(400, "该教师未配置薪资规则，请先设置课时单价");
        }
        SalaryRule defaultRule = rules.get(0);
        Map<Long, SalaryRule> courseRuleMap = rules.stream()
                .collect(Collectors.toMap(SalaryRule::getCourseId, r -> r, (a, b) -> a));

        // 解析 课次 -> 班级 -> 课程 的映射，以便按课程取对应课时单价
        Set<Long> classIds = new HashSet<>();
        mainLessons.forEach(l -> classIds.add(l.getClassId()));
        substituteLessons.forEach(l -> classIds.add(l.getClassId()));
        Map<Long, Long> classCourseMap;
        if (!classIds.isEmpty()) {
            // 班级可能已软删，selectList 遵循 @TableLogic 会漏掉历史课次的班级 → 误用默认规则算错薪资。
            // 逐个用绕过逻辑删除的 selectCourseIdByIdIncludeDeleted 解析 class→course
            classCourseMap = new java.util.HashMap<>();
            for (Long cid : classIds) {
                if (cid == null) continue;
                Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(cid);
                if (courseId != null) classCourseMap.put(cid, courseId);
            }
        } else {
            classCourseMap = Map.of();
        }

        // 解析某课次应采用的薪资规则：按班级所属课程匹配，无匹配则兜底用首条规则
        Function<Long, SalaryRule> resolveRule = classId -> {
            Long courseId = classCourseMap.get(classId);
            SalaryRule r = courseId != null ? courseRuleMap.get(courseId) : null;
            return r != null ? r : defaultRule;
        };

        // 3. 统计主讲课时并按下课单价累加
        BigDecimal mainLessonCount = BigDecimal.ZERO;
        BigDecimal baseAmount = BigDecimal.ZERO;
        int allLeaveMainCount = 0;
        for (ScheduleLesson lesson : mainLessons) {
            if (lessonAttendanceMap.containsKey(lesson.getId()) || allLeaveLessonIds.contains(lesson.getId())) {
                // V56：连堂课按 periodCount 累计课时与课时费，与考勤扣课时口径保持一致
                int periods = lesson.getPeriodCount() != null && lesson.getPeriodCount() > 0
                        ? lesson.getPeriodCount() : 1;
                BigDecimal periodMultiplier = BigDecimal.valueOf(periods);
                mainLessonCount = mainLessonCount.add(periodMultiplier);
                SalaryRule r = resolveRule.apply(lesson.getClassId());
                baseAmount = baseAmount.add(r.getLessonUnitPrice().multiply(periodMultiplier));
                if (allLeaveLessonIds.contains(lesson.getId())) allLeaveMainCount++;
            }
        }

        // 4. 统计代课课时并按下课单价×代课系数累加
        BigDecimal substituteCount = BigDecimal.ZERO;
        BigDecimal substituteAmount = BigDecimal.ZERO;
        int allLeaveSubCount = 0;
        for (ScheduleLesson lesson : substituteLessons) {
            if (lessonAttendanceMap.containsKey(lesson.getId()) || allLeaveLessonIds.contains(lesson.getId())) {
                int periods = lesson.getPeriodCount() != null && lesson.getPeriodCount() > 0
                        ? lesson.getPeriodCount() : 1;
                BigDecimal periodMultiplier = BigDecimal.valueOf(periods);
                substituteCount = substituteCount.add(periodMultiplier);
                SalaryRule r = resolveRule.apply(lesson.getClassId());
                BigDecimal unitPrice = r.getLessonUnitPrice();
                BigDecimal rate = r.getSubstituteRate() != null ? r.getSubstituteRate() : BigDecimal.ONE;
                substituteAmount = substituteAmount.add(unitPrice.multiply(rate).multiply(periodMultiplier));
                if (allLeaveLessonIds.contains(lesson.getId())) allLeaveSubCount++;
            }
        }

        // 5. 先定位该教师该月已有薪资单（必须在算金额前查：INC-100 需要它的历史调整额）
        TeacherSalary existing = teacherSalaryMapper.selectOne(new LambdaQueryWrapper<TeacherSalary>()
                .eq(TeacherSalary::getTeacherId, teacherId)
                .eq(TeacherSalary::getSalaryMonth, salaryMonth));

        // 6. 计算金额
        baseAmount = baseAmount.setScale(2, RoundingMode.HALF_UP);
        substituteAmount = substituteAmount.setScale(2, RoundingMode.HALF_UP);
        // INC-100：薪资调整记录在创建时已累加进 total_amount，但重新核算是「从零重算」并用
        // 主讲+代课+奖金覆盖总额，导致作废重算/待确认重算时既有调整额被静默清零，
        // 而调整列表里那些记录还在，页面与实发金额对不上。
        // 现把该薪资单已挂的调整额重新计入总额，保持「调整列表 = 总额组成部分」口径一致。
        BigDecimal adjustmentAmount = BigDecimal.ZERO;
        // V43：已作废(status=4)的旧薪资单不再把历史微调重新并入新核算，避免作废重算复活旧微调重复加钱
        if (existing != null && existing.getId() != null && !Integer.valueOf(4).equals(existing.getStatus())) {
            List<SalaryAdjustment> adjustments = salaryAdjustmentMapper.selectList(
                    new LambdaQueryWrapper<SalaryAdjustment>()
                            .eq(SalaryAdjustment::getTeacherSalaryId, existing.getId()));
            for (SalaryAdjustment a : adjustments) {
                if (a.getAdjustAmount() != null) adjustmentAmount = adjustmentAmount.add(a.getAdjustAmount());
            }
            adjustmentAmount = adjustmentAmount.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal totalAmount = baseAmount.add(substituteAmount).add(bonusAmount)
                .add(adjustmentAmount).setScale(2, RoundingMode.HALF_UP);

        // 7. 复核是否已存在薪资单（existing 已在计算金额前查出，此处只做状态守卫）
        if (existing != null) {
            // 【P0 修复】已发放(status=3)同样必须拦截。
            // 此前只拦已确认(status=2)，导致已发放的薪资可被重新核算重置为待确认(1)，
            // 再经 确认(1→2) → 发放(2→3) 形成同一月份的二次付款路径。
            // 允许覆盖的仅 待确认(1) 与 已作废(4)。
            if (existing.getStatus() == 2) {
                throw new BusinessException(409, "该月薪资已确认，不可覆盖。请先作废后再重新核算");
            }
            if (existing.getStatus() == 3) {
                throw new BusinessException(409, "该月薪资已发放，不可重新核算；如需更正请使用薪资调整功能追加调整（已发放的调整需线下补付或扣回差额）");
            }
        }
        // salary 是 existing 的别名，下方 setStatus(1) 会改写同一对象，
        // 必须在改写前先捕获原始状态，否则 CAS 条件恒为 status=1，
        // 导致"作废(status=4)后重新核算"流程必然 409 卡死。
        Integer originalStatus = existing != null ? existing.getStatus() : null;
        TeacherSalary salary = (existing != null) ? existing : new TeacherSalary();

        salary.setTeacherId(teacherId);
        salary.setSalaryMonth(salaryMonth);
        salary.setLessonCount(mainLessonCount);
        salary.setSubstituteCount(substituteCount);
        salary.setBaseAmount(baseAmount);
        salary.setSubstituteAmount(substituteAmount); // 代课金额单独持久化
        salary.setBonusAmount(bonusAmount);
        salary.setTotalAmount(totalAmount);
        salary.setStatus(1); // 待确认
        salary.setCalcSnapshotTime(calcSnapshot);
        int allLeaveTotal = allLeaveMainCount + allLeaveSubCount;
        salary.setAllLeaveLessonCount(allLeaveTotal);
        // INC-101：salaryWarning 此前只在「全班请假」时赋值，重新核算时既不覆盖旧文案
        // （作废重算/待确认重算会带着上一次的提示继续显示），强制核算忽略的未考勤课次
        // 这一最大的金额失真来源也完全没进提示。现统一重建，无风险项时显式清空。
        List<String> warnings = new ArrayList<>();
        if (allLeaveTotal > 0) {
            warnings.add("本月有 " + allLeaveTotal + " 节课次全班请假/缺勤，已按课次计薪但请核对");
        }
        if (force && !attendanceGaps.isEmpty()) {
            warnings.add("强制核算已忽略 " + attendanceGaps.size() + " 节无考勤记录的课次，相应课时费未计入");
        }
        if (adjustmentAmount.compareTo(BigDecimal.ZERO) != 0) {
            warnings.add("含 " + adjustmentAmount.toPlainString() + " 元薪资调整额（来自历史调整记录），已并入总额");
        }
        salary.setSalaryWarning(String.join("；", warnings));

        if (existing != null) {
            // 条件更新（CAS on status），防止并发确认(1→2)/作废(→4)被核算写回覆盖。
            // 仅当状态仍等于核算开始时读到的状态才允许写回，否则说明已被其他操作改变。
            LambdaUpdateWrapper<TeacherSalary> updateWrapper = new LambdaUpdateWrapper<TeacherSalary>()
                    .eq(TeacherSalary::getId, existing.getId())
                    .eq(originalStatus != null, TeacherSalary::getStatus, originalStatus);
            int updated = teacherSalaryMapper.update(salary, updateWrapper);
            if (updated == 0) {
                throw new BusinessException(409, "薪资状态已变更（可能已被确认或作废），请刷新后重试");
            }
        } else {
            try {
                teacherSalaryMapper.insert(salary);
            } catch (DuplicateKeyException e) {
                throw new BusinessException(409, "该月薪资正在被其他操作核算，请稍后重试");
            }
        }
        // 单人核算补写审计日志：批次结算只在最后写一条汇总，单次核算必须留痕。
        // 强制核算时额外记录忽略的未考勤课次数，供教务/审计追溯历史月份处理依据。
        operationLogService.log("薪资管理", String.format(
                "薪资核算（月份=%s，教师=%s，主讲=%s课时，代课=%s课时，调整=%s元，应发=¥%s%s%s）",
                salaryMonth, nameResolver.getUserDisplayName(teacherId),
                mainLessonCount, substituteCount, adjustmentAmount.toPlainString(), totalAmount,
                force ? "，强制核算" : "",
                force && !attendanceGaps.isEmpty() ? "，忽略无考勤课次=" + attendanceGaps.size() : ""));
        return salary;
    }

    @Override
    public Map<String, Object> calculateBatchSalary(String salaryMonth, BigDecimal bonusAmount) {
        return calculateBatchSalary(salaryMonth, bonusAmount, false);
    }

    @Override
    public Map<String, Object> calculateBatchSalary(String salaryMonth, BigDecimal bonusAmount, boolean force) {
        if (!StringUtils.hasText(salaryMonth)) {
            throw new BusinessException(400, "salaryMonth不能为空");
        }
        YearMonth batchYm = parseSalaryMonth(salaryMonth);
        LocalDate batchMonthStart = batchYm.atDay(1);
        LocalDate batchMonthEnd = batchYm.atEndOfMonth();
        // 拉取全部 TEACHER 角色用户：不能只看 status=1，离职接口会立刻把 status 置 0，
        // 月中离职教师当月已上完的课（status=2 已完成）如果不纳入，整月工资会漏算。
        // 过滤口径：在职(status=1) 或 当月存在已完成课次（主讲/代课）的离职教师。
        List<User> allTeachers = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getRoleCode, "TEACHER")
                        .orderByAsc(User::getId));
        Set<Long> monthTeachers = scheduleLessonMapper.selectList(
                        new LambdaQueryWrapper<ScheduleLesson>()
                                .select(ScheduleLesson::getTeacherId)
                                .eq(ScheduleLesson::getStatus, 2)
                                .ge(ScheduleLesson::getLessonDate, batchMonthStart)
                                .le(ScheduleLesson::getLessonDate, batchMonthEnd))
                .stream().map(ScheduleLesson::getTeacherId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        List<User> teachers = allTeachers.stream()
                .filter(u -> Integer.valueOf(1).equals(u.getStatus())
                        || (u.getId() != null && monthTeachers.contains(u.getId())))
                .collect(Collectors.toList());
        if (teachers.isEmpty()) {
            throw new BusinessException(404, "暂无在职教师，无需批量结算");
        }

        int successCount = 0, failedCount = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<Map<String, Object>> errors = new ArrayList<>();
        List<Map<String, Object>> successes = new ArrayList<>();

        for (User teacher : teachers) {
            try {
                // INC-23：走自身代理，确保 calculateSalary 的 @Transactional 生效（单测中 self 为空则退回 this）
                SalaryService target = self != null ? self : this;
                TeacherSalary salary = target.calculateSalary(salaryMonth, teacher.getId(),
                        bonusAmount != null ? bonusAmount : BigDecimal.ZERO, force);
                successCount++;
                if (salary.getTotalAmount() != null) {
                    totalAmount = totalAmount.add(salary.getTotalAmount());
                }
                Map<String, Object> ok = new LinkedHashMap<>();
                ok.put("teacherId", teacher.getId());
                ok.put("teacherName", teacher.getRealName() != null ? teacher.getRealName() : teacher.getUsername());
                ok.put("totalAmount", salary.getTotalAmount());
                ok.put("lessonCount", salary.getLessonCount());
                ok.put("substituteCount", salary.getSubstituteCount());
                ok.put("allLeaveLessonCount", salary.getAllLeaveLessonCount());
                ok.put("salaryWarning", salary.getSalaryWarning());
                successes.add(ok);
            } catch (Exception e) {
                // 单教师失败不阻断整体：仅记录明细、计入失败数
                failedCount++;
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("teacherId", teacher.getId());
                err.put("teacherName", teacher.getRealName() != null ? teacher.getRealName() : teacher.getUsername());
                err.put("message", e.getMessage() != null ? e.getMessage() : "未知错误");
                errors.add(err);
                log.warn("[batch salary] teacher={} month={} failed: {}", teacher.getId(), salaryMonth, e.getMessage());
            }
        }

        operationLogService.log("薪资管理", String.format("一键结算（月份=%s，成功=%d，失败=%d，合计=¥%s）",
                salaryMonth, successCount, failedCount, totalAmount.setScale(2, RoundingMode.HALF_UP)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("salaryMonth", salaryMonth);
        result.put("totalTeachers", teachers.size());
        result.put("successCount", successCount);
        result.put("failedCount", failedCount);
        result.put("totalAmount", totalAmount.setScale(2, RoundingMode.HALF_UP));
        result.put("successes", successes);
        result.put("errors", errors);
        return result;
    }

    @Override
    public List<Map<String, Object>> listAttendanceGaps(String salaryMonth, Long teacherId) {
        YearMonth ym = parseSalaryMonth(salaryMonth);
        LambdaQueryWrapper<ScheduleLesson> wrapper = new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getStatus, 2)
                .ge(ScheduleLesson::getLessonDate, ym.atDay(1))
                .le(ScheduleLesson::getLessonDate, ym.atEndOfMonth())
                .orderByAsc(ScheduleLesson::getLessonDate)
                .orderByAsc(ScheduleLesson::getStartTime);
        if (teacherId != null) {
            wrapper.eq(ScheduleLesson::getTeacherId, teacherId);
        }
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(wrapper);
        if (lessons == null || lessons.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> lessonIds = lessons.stream().map(ScheduleLesson::getId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> validIds = lessonIds.isEmpty() ? Collections.emptySet()
                : attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                        .in(Attendance::getLessonId, lessonIds)
                        .in(Attendance::getStatus, 1, 2, 3, 4))
                .stream().map(Attendance::getLessonId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        List<ScheduleLesson> gaps = lessons.stream()
                .filter(l -> !validIds.contains(l.getId()))
                .collect(Collectors.toList());
        if (gaps.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> classIds = gaps.stream().map(ScheduleLesson::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> classNames = classIds.isEmpty() ? Collections.emptyMap()
                : classGroupMapper.selectClassNamesByIdsIncludeDeleted(classIds).stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> m.get("class_name") != null ? (String) m.get("class_name") : "",
                        (a, b) -> a));
        Set<Long> teacherIds = gaps.stream().map(ScheduleLesson::getTeacherId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> teacherNames = teacherIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>();
        for (ScheduleLesson lesson : gaps) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("lessonId", lesson.getId());
            row.put("classId", lesson.getClassId());
            row.put("className", classNames.getOrDefault(lesson.getClassId(), ""));
            row.put("teacherId", lesson.getTeacherId());
            row.put("teacherName", teacherNames.getOrDefault(lesson.getTeacherId(), ""));
            row.put("lessonDate", lesson.getLessonDate());
            row.put("startTime", lesson.getStartTime());
            row.put("endTime", lesson.getEndTime());
            row.put("substitute", lesson.getSourceLessonId() != null);
            result.add(row);
        }
        return result;
    }

    private YearMonth parseSalaryMonth(String salaryMonth) {
        if (!StringUtils.hasText(salaryMonth)) {
            throw new BusinessException(400, "salaryMonth不能为空");
        }
        try {
            return YearMonth.parse(salaryMonth);
        } catch (DateTimeParseException e) {
            throw new BusinessException(400, "salaryMonth格式不正确，应为yyyy-MM");
        }
    }

    @Override
    public TeacherSalary confirmSalary(Long id) {
        TeacherSalary salary = teacherSalaryMapper.selectById(id);
        if (salary == null) throw new BusinessException(404, "薪资记录不存在");
        if (salary.getStatus() == 2) throw new BusinessException(409, "薪资已确认");
        // 【P0 修复】已发放(status=3)为终态，不得回退为已确认，否则可重新走发放流程造成二次付款。
        if (salary.getStatus() == 3) throw new BusinessException(409, "薪资已发放，不可再次确认");
        if (salary.getStatus() == 4) throw new BusinessException(409, "已撤销的薪资不可确认，请重新核算");

        // CAS 原子更新：防止并发确认
        int updated = teacherSalaryMapper.update(null,
                new LambdaUpdateWrapper<TeacherSalary>()
                        .eq(TeacherSalary::getId, id)
                        .eq(TeacherSalary::getStatus, salary.getStatus())
                        .set(TeacherSalary::getStatus, 2));
        if (updated == 0) {
            throw new BusinessException(409, "薪资状态已变更，请刷新后重试");
        }
        salary.setStatus(2);

        // 操作日志
        try {
            operationLogService.log("薪资管理", "确认薪资（教师=" + nameResolver.getUserDisplayName(salary.getTeacherId())
                    + "，月份=" + salary.getSalaryMonth() + "，金额=" + salary.getTotalAmount() + "，id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return salary;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TeacherSalary voidSalary(Long id) {
        TeacherSalary salary = teacherSalaryMapper.selectById(id);
        if (salary == null) throw new BusinessException(404, "薪资记录不存在");
        if (salary.getStatus() == 4) throw new BusinessException(409, "薪资已撤销");
        // 【P0 修复】已发放(status=3)的薪资不可直接撤销，须走冲销流程，
        // 否则形成 3→4→重新核算→确认→发放 的重复付款路径。
        if (salary.getStatus() == 3) throw new BusinessException(409, "薪资已发放，不可撤销。如需更正请使用薪资调整功能");

        // CAS 原子更新：防止并发作废
        int updated = teacherSalaryMapper.update(null,
                new LambdaUpdateWrapper<TeacherSalary>()
                        .eq(TeacherSalary::getId, id)
                        .eq(TeacherSalary::getStatus, salary.getStatus())
                        .set(TeacherSalary::getStatus, 4));
        if (updated == 0) {
            throw new BusinessException(409, "薪资状态已变更，请刷新后重试");
        }
        salary.setStatus(4);
        // V43：作废同时逻辑删除该薪资单的历史调整，避免作废重算时旧微调被复活重复计入
        if (salaryAdjustmentMapper != null) {
            salaryAdjustmentMapper.delete(new LambdaQueryWrapper<SalaryAdjustment>()
                    .eq(SalaryAdjustment::getTeacherSalaryId, id));
        }

        // 操作日志
        try {
            operationLogService.log("薪资管理", "撤销薪资（教师=" + nameResolver.getUserDisplayName(salary.getTeacherId())
                    + "，月份=" + salary.getSalaryMonth() + "，id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return salary;
    }

    @Override
    public TeacherSalary paySalary(Long id) {
        TeacherSalary salary = teacherSalaryMapper.selectById(id);
        if (salary == null) throw new BusinessException(404, "薪资记录不存在");
        if (salary.getStatus() == 3) throw new BusinessException(409, "薪资已发放");
        if (salary.getStatus() != 2) throw new BusinessException(409, "仅已确认的薪资可发放");

        // CAS 原子更新：防止并发发放
        int updated = teacherSalaryMapper.update(null,
                new LambdaUpdateWrapper<TeacherSalary>()
                        .eq(TeacherSalary::getId, id)
                        .eq(TeacherSalary::getStatus, 2)
                        .set(TeacherSalary::getStatus, 3));
        if (updated == 0) {
            throw new BusinessException(409, "薪资状态已变更，请刷新后重试");
        }
        salary.setStatus(3);

        // 操作日志
        try {
            operationLogService.log("薪资管理", "发放薪资（教师=" + nameResolver.getUserDisplayName(salary.getTeacherId())
                    + "，月份=" + salary.getSalaryMonth() + "，金额=" + salary.getTotalAmount() + "，id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return salary;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalaryAdjustment createAdjustment(Long salaryId, BigDecimal adjustAmount, String reason, Long operatorId) {
        TeacherSalary salary = teacherSalaryMapper.selectById(salaryId);
        if (salary == null) throw new BusinessException(404, "薪资记录不存在");
        // INC-98：核算时的拦截语是「如需更正请使用薪资调整功能」，但本方法只允许已确认(2)，
        // 而核算又禁止覆盖已发放(3)，导致已发薪月份的更正两头堵死、没有出口。
        // 现允许对已确认与已发放两种状态调整；已发放的调整会显式要求线下补付/扣回并留痕。
        int salaryStatus = salary.getStatus() == null ? 0 : salary.getStatus();
        if (salaryStatus != 2 && salaryStatus != 3) {
            throw new BusinessException(409, "仅可对已确认或已发放的薪资进行调整，当前状态不可调整");
        }
        if (adjustAmount == null || adjustAmount.compareTo(BigDecimal.ZERO) == 0) {
            throw new BusinessException(400, "调整金额不能为空或为零");
        }
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException(400, "请填写调整原因，便于后续对账追溯");
        }
        // 允许负向调整（更正）但禁止把薪资总额减为负数
        if (salary.getTotalAmount() != null
                && salary.getTotalAmount().add(adjustAmount).compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "调整金额过大会导致薪资总额为负，请核对");
        }

        SalaryAdjustment adj = new SalaryAdjustment();
        adj.setTeacherSalaryId(salaryId);
        adj.setAdjustAmount(adjustAmount);
        adj.setReason(reason);
        adj.setOperatorId(operatorId);
        salaryAdjustmentMapper.insert(adj);

        // 原子 SQL 递增 totalAmount，防止并发调整丢失更新
        // （原 read-sum-write 在 REPEATABLE_READ 下并发时 SUM 仅见自身插入）
        // 更新条件附带原状态，防止并发 voidSalary/发放后调整落到已作废薪资上
        int updated = teacherSalaryMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<TeacherSalary>()
                        .eq(TeacherSalary::getId, salaryId)
                        .eq(TeacherSalary::getStatus, salaryStatus)
                        // V43：并发负向微调时在 SQL 层再次兜底，禁止把实发总额扣成负数
                        .apply("total_amount + {0} >= 0", adjustAmount)
                        .setSql("total_amount = total_amount + " + adjustAmount.toPlainString()));
        if (updated == 0) {
            throw new BusinessException(409, "薪资状态已变更或调整后总额将为负，调整失败，请刷新后重试");
        }

        // INC-105：调整直接改工资数额，属资金类操作，日志必须严格（写失败整笔回滚）。
        String statusText = salaryStatus == 3 ? "已发放" : "已确认";
        operationLogService.logStrict("薪资管理", "薪资调整（教师="
                + nameResolver.getUserDisplayName(salary.getTeacherId())
                + "，月份=" + salary.getSalaryMonth()
                + "，原状态=" + statusText
                + "，调整额=" + adjustAmount.toPlainString()
                + "，调整后总额=" + (salary.getTotalAmount() == null
                        ? adjustAmount.toPlainString()
                        : salary.getTotalAmount().add(adjustAmount).toPlainString())
                + "，原因=" + reason
                + (salaryStatus == 3 ? "；已发放薪资追加调整，需线下补付或扣回差额" : "")
                + "，薪资id=" + salaryId + "）", "TEACHER_SALARY", salaryId);

        // INC-98（收尾）：已发放薪资的更正通道打通后，教师本人必须被显式告知。
        // 调整直接改变工资数额，若只留在管理端列表里，教师要么不知道少发/多发了，
        // 要么在下次发薪时才发现对不上，争议成本远高于一条通知。
        notifySalaryAdjustment(salary, adjustAmount, reason, salaryStatus);
        return adj;
    }

    /** INC-98：薪资调整的教师侧通知（可选依赖，单测未装配时静默跳过）。 */
    private void notifySalaryAdjustment(TeacherSalary salary, BigDecimal adjustAmount,
                                        String reason, int salaryStatus) {
        if (notificationService == null || salary == null || salary.getTeacherId() == null) {
            return;
        }
        try {
            String amountText = adjustAmount.toPlainString();
            boolean add = adjustAmount.compareTo(BigDecimal.ZERO) > 0;
            com.pzhu.eduadmin.modules.notification.entity.Notification n =
                    new com.pzhu.eduadmin.modules.notification.entity.Notification();
            n.setType("SALARY_ADJUSTED");
            n.setTitle("薪资调整通知");
            n.setContent(salary.getSalaryMonth() + " 的薪资已" + (add ? "增加" : "扣减")
                    + " " + amountText + " 元（" + reason + "）"
                    + (salaryStatus == 3 ? "。该月薪资此前已发放，差额将另行补付或扣回。" : "")
                    + "如有疑问请联系教务。");
            n.setRelatedId(salary.getId());
            notificationService.sendOnce(salary.getTeacherId(), n,
                    "SALARY_ADJUST:" + salary.getId() + ":" + amountText + ":"
                            + java.time.LocalDateTime.now().withNano(0));
        } catch (Exception e) {
            log.warn("薪资调整通知发送失败, salaryId={}", salary.getId(), e);
        }
    }

    @Override
    public Page<SalaryAdjustment> pageSalaryAdjustments(int pageNum, int pageSize) {
        return salaryAdjustmentMapper.selectPage(new Page<>(pageNum, pageSize), new LambdaQueryWrapper<>());
    }
}
