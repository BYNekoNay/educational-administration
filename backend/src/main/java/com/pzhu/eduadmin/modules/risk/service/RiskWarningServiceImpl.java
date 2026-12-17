package com.pzhu.eduadmin.modules.risk.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.risk.RiskRuleProperties;
import com.pzhu.eduadmin.modules.risk.RiskScoreResult;
import com.pzhu.eduadmin.modules.risk.RiskScoringEngine;
import com.pzhu.eduadmin.modules.risk.RiskStudentFacts;
import com.pzhu.eduadmin.modules.risk.RiskBacktestCalculator;
import com.pzhu.eduadmin.modules.risk.dto.RiskBacktestVO;
import com.pzhu.eduadmin.modules.risk.dto.RiskStudentVO;
import com.pzhu.eduadmin.modules.risk.dto.RiskSummaryVO;
import com.pzhu.eduadmin.modules.risk.entity.StudentRiskFollowup;
import com.pzhu.eduadmin.modules.risk.entity.StudentRiskFollowupLog;
import com.pzhu.eduadmin.modules.risk.mapper.StudentRiskFollowupLogMapper;
import com.pzhu.eduadmin.modules.risk.mapper.StudentRiskFollowupMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 流失预警清单实现。
 *
 * <p>实时计算（决策 D6：不写 statistics_snapshot）。候选 = class_student.status=1
 * 且 student.status=1 的在班学员；对每个"在班(班级×学员)"计算多因子风险分；0 分不进入名单。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RiskWarningServiceImpl implements RiskWarningService {

    private static final Set<String> RESULT_TYPES = Set.of(
            StudentRiskFollowupLog.RESULT_RENEWED,
            StudentRiskFollowupLog.RESULT_OBSERVING,
            StudentRiskFollowupLog.RESULT_TRANSFERRED,
            StudentRiskFollowupLog.RESULT_REFUNDED,
            StudentRiskFollowupLog.RESULT_LOST,
            StudentRiskFollowupLog.RESULT_OTHER);

    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final StudentMapper studentMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final AttendanceMapper attendanceMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentRiskFollowupMapper followupMapper;
    private final StudentRiskFollowupLogMapper followupLogMapper;
    private final NotificationService notificationService;
    private final RiskRuleProperties ruleProperties;

    private final RiskScoringEngine scoringEngine = new RiskScoringEngine();

    /** 自代理引用：page/summary/currentRisk 内部调用 listRiskWarnings 时走缓存代理。单测无 Spring 时回退 this。 */
    @Autowired
    @Lazy
    private RiskWarningService selfProxy;

    private RiskWarningService selfOrThis() {
        return selfProxy != null ? selfProxy : this;
    }

    /** 考勤事件（学员×班级维度） */
    private record AttendEvent(LocalDate lessonDate, Integer status, Long lessonId) {
    }

    @Override
    @Cacheable(cacheNames = CacheNames.RISK_WARNINGS)
    public List<RiskStudentVO> listRiskWarnings(String level, Long classId, Long courseId,
                                                String keyword, Integer followUpStatus) {
        LocalDate today = LocalDate.now();
        int windowDays = Math.max(1, ruleProperties.getAttendanceWindowDays());
        int lookbackDays = Math.max(windowDays, Math.max(1, ruleProperties.getAbsenceLookbackDays()));
        // F5 规则固定观察近 56 天（8 周），查询窗口必须覆盖它，否则第 46~56 天考勤会被截断漏算
        lookbackDays = Math.max(lookbackDays, 56);
        LocalDate lookbackStart = today.minusDays(lookbackDays);

        List<ClassStudent> members = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>().eq(ClassStudent::getStatus, 1));
        if (members.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> allClassIds = members.stream().map(ClassStudent::getClassId).collect(Collectors.toSet());
        Set<Long> allStudentIds = members.stream().map(ClassStudent::getStudentId).collect(Collectors.toSet());

        Map<Long, ClassGroup> classMap = toMap(
                classGroupMapper.selectBatchIds(allClassIds), ClassGroup::getId);
        Map<Long, Student> studentMap = studentMapper.selectBatchIds(allStudentIds).stream()
                .filter(s -> Integer.valueOf(1).equals(s.getStatus()))
                .collect(Collectors.toMap(Student::getId, Function.identity(), (a, b) -> a));
        if (classMap.isEmpty() || studentMap.isEmpty()) {
            return Collections.emptyList();
        }

        // 班级级筛选（classId / courseId）
        Set<Long> effectiveClassIds = new HashSet<>();
        for (Long cid : allClassIds) {
            ClassGroup cg = classMap.get(cid);
            if (cg == null) continue;
            if (classId != null && !classId.equals(cid)) continue;
            if (courseId != null && !courseId.equals(cg.getCourseId())) continue;
            effectiveClassIds.add(cid);
        }
        if (effectiveClassIds.isEmpty()) {
            return Collections.emptyList();
        }
        // 有效候选：班级在筛选内 + 学员在册
        List<ClassStudent> candidates = members.stream()
                .filter(cs -> effectiveClassIds.contains(cs.getClassId()))
                .filter(cs -> studentMap.containsKey(cs.getStudentId()))
                .toList();
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }

        // 课程名（含历史软删课程）
        Set<Long> courseIds = effectiveClassIds.stream().map(classMap::get)
                .filter(Objects::nonNull).map(ClassGroup::getCourseId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> courseNameMap = new HashMap<>();
        if (!courseIds.isEmpty()) {
            for (Map<String, Object> row : courseMapper.selectNamesByIdsIncludeDeleted(courseIds)) {
                courseNameMap.put(((Number) row.get("id")).longValue(), String.valueOf(row.get("name")));
            }
        }

        // 课次（覆盖 lookback 窗口，且只统计今天及以前的课次）：
        // 未来排课会把还没开课的新班/新报名学员立即判定为「近期有排课但从未到课」→ F1=70 高危误报
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, effectiveClassIds)
                        .ge(ScheduleLesson::getLessonDate, lookbackStart)
                        .le(ScheduleLesson::getLessonDate, LocalDate.now())
                        .in(ScheduleLesson::getStatus, 1, 2));
        Map<Long, List<ScheduleLesson>> lessonsByClass = lessons.stream()
                .filter(l -> l.getClassId() != null)
                .collect(Collectors.groupingBy(ScheduleLesson::getClassId));
        Map<Long, ScheduleLesson> lessonById = lessons.stream()
                .filter(l -> l.getId() != null)
                .collect(Collectors.toMap(ScheduleLesson::getId, Function.identity(), (a, b) -> a));

        // 考勤 → 学员×班级事件
        Map<Long, Map<Long, List<AttendEvent>>> eventsByStudentClass = new HashMap<>();
        if (!lessonById.isEmpty()) {
            List<Attendance> attendances = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>().in(Attendance::getLessonId, lessonById.keySet()));
            for (Attendance att : attendances) {
                if (att.getStudentId() == null || att.getStatus() == null
                        || att.getStatus() < 1 || att.getStatus() > 4) {
                    continue;
                }
                ScheduleLesson lesson = lessonById.get(att.getLessonId());
                if (lesson == null || lesson.getClassId() == null || lesson.getLessonDate() == null) {
                    continue;
                }
                eventsByStudentClass
                        .computeIfAbsent(att.getStudentId(), k -> new HashMap<>())
                        .computeIfAbsent(lesson.getClassId(), k -> new ArrayList<>())
                        .add(new AttendEvent(lesson.getLessonDate(), att.getStatus(), att.getLessonId()));
            }
        }

        // 课时账户
        Map<Long, List<LessonAccount>> accountsByStudent = lessonAccountMapper.selectList(
                        new LambdaQueryWrapper<LessonAccount>().in(LessonAccount::getStudentId, allStudentIds))
                .stream().filter(a -> a.getStudentId() != null)
                .collect(Collectors.groupingBy(LessonAccount::getStudentId));

        // 跟进状态
        Map<Long, StudentRiskFollowup> followupByStudent = followupMapper.selectList(new LambdaQueryWrapper<>())
                .stream().collect(Collectors.toMap(StudentRiskFollowup::getStudentId, Function.identity(), (a, b) -> a));
        // V43：最近一次跟进日志（含风险快照与 nextFollowUpAt），用于判断已跟进风险是否复发/升级/到期需重开
        Map<Long, StudentRiskFollowupLog> lastFollowupLogByStudent = new HashMap<>();
        if (!followupByStudent.isEmpty() && followupLogMapper != null) {
            List<StudentRiskFollowupLog> logs = followupLogMapper.selectList(new LambdaQueryWrapper<StudentRiskFollowupLog>()
                    .in(StudentRiskFollowupLog::getStudentId, followupByStudent.keySet())
                    .orderByDesc(StudentRiskFollowupLog::getCreateTime)
                    .orderByDesc(StudentRiskFollowupLog::getId));
            if (logs != null) {
                for (StudentRiskFollowupLog l : logs) {
                    if (l.getStudentId() != null) {
                        lastFollowupLogByStudent.putIfAbsent(l.getStudentId(), l);
                    }
                }
            }
        }

        List<RiskStudentVO> rows = new ArrayList<>();
        for (ClassStudent cs : candidates) {
            RiskStudentVO vo = buildRow(cs, classMap, studentMap, courseNameMap,
                    lessonsByClass, eventsByStudentClass, accountsByStudent, followupByStudent,
                    lastFollowupLogByStudent);
            if (vo == null) {
                continue;
            }
            rows.add(vo);
        }

        // 内存筛选（档位 / 姓名 / 跟进状态）
        List<RiskStudentVO> filtered = rows.stream()
                .filter(vo -> level == null || level.equalsIgnoreCase(vo.getRiskLevel()))
                .filter(vo -> keyword == null || keyword.isBlank()
                        || (vo.getStudentName() != null && vo.getStudentName().toLowerCase().contains(keyword.trim().toLowerCase())))
                .filter(vo -> followUpStatus == null || Objects.equals(followUpStatus, vo.getFollowUpStatus()))
                .sorted(Comparator.comparing(RiskStudentVO::getRiskScore, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(RiskStudentVO::getStudentId, Comparator.nullsLast(Long::compareTo)))
                .collect(Collectors.toList());
        return filtered;
    }

    private RiskStudentVO buildRow(ClassStudent cs,
                                   Map<Long, ClassGroup> classMap,
                                   Map<Long, Student> studentMap,
                                   Map<Long, String> courseNameMap,
                                   Map<Long, List<ScheduleLesson>> lessonsByClass,
                                   Map<Long, Map<Long, List<AttendEvent>>> eventsByStudentClass,
                                   Map<Long, List<LessonAccount>> accountsByStudent,
                                   Map<Long, StudentRiskFollowup> followupByStudent) {
        return buildRow(cs, classMap, studentMap, courseNameMap, lessonsByClass, eventsByStudentClass,
                accountsByStudent, followupByStudent, Collections.emptyMap());
    }

    private RiskStudentVO buildRow(ClassStudent cs,
                                   Map<Long, ClassGroup> classMap,
                                   Map<Long, Student> studentMap,
                                   Map<Long, String> courseNameMap,
                                   Map<Long, List<ScheduleLesson>> lessonsByClass,
                                   Map<Long, Map<Long, List<AttendEvent>>> eventsByStudentClass,
                                   Map<Long, List<LessonAccount>> accountsByStudent,
                                   Map<Long, StudentRiskFollowup> followupByStudent,
                                   Map<Long, StudentRiskFollowupLog> lastFollowupLogByStudent) {
        LocalDate today = LocalDate.now();
        ClassGroup cg = classMap.get(cs.getClassId());
        Student st = studentMap.get(cs.getStudentId());
        if (cg == null || st == null) {
            return null;
        }

        int windowDays = Math.max(1, ruleProperties.getAttendanceWindowDays());
        LocalDate windowStart = today.minusDays(windowDays);
        int absenceLookback = Math.max(1, ruleProperties.getAbsenceLookbackDays());

        List<ScheduleLesson> classLessons = lessonsByClass.getOrDefault(cs.getClassId(), Collections.emptyList());
        boolean classHasRecentSchedule = classLessons.stream()
                .anyMatch(l -> l.getLessonDate() != null && !l.getLessonDate().isBefore(today.minusDays(absenceLookback)));

        List<AttendEvent> events = new ArrayList<>();
        Map<Long, List<AttendEvent>> perClass = eventsByStudentClass.get(cs.getStudentId());
        if (perClass != null) {
            events = perClass.getOrDefault(cs.getClassId(), Collections.emptyList());
        }

        // F1：最近到课/迟到
        LocalDate lastAttend = events.stream()
                .filter(e -> e.status() != null && (e.status() == 1 || e.status() == 2))
                .map(AttendEvent::lessonDate)
                .max(LocalDate::compareTo)
                .orElse(null);

        // F2：近 window 天考勤(1/2/4)计数
        int scheduledCount = 0;
        int absentCount = 0;
        for (AttendEvent e : events) {
            if (e.lessonDate() == null || e.lessonDate().isBefore(windowStart)) {
                continue;
            }
            if (e.status() == 1 || e.status() == 2 || e.status() == 4) {
                scheduledCount++;
                if (e.status() == 4) {
                    absentCount++;
                }
            }
        }

        // F5（近 8 周）：连续缺勤 >=2 或已批请假 >=3
        LocalDate week8Start = today.minusDays(56);
        List<AttendEvent> recent8w = events.stream()
                .filter(e -> e.lessonDate() != null && !e.lessonDate().isBefore(week8Start))
                .sorted(Comparator.comparing(AttendEvent::lessonDate).thenComparing(AttendEvent::lessonId))
                .collect(Collectors.toList());
        boolean consecutiveAbsenceStreak = false;
        int approvedLeaveCount8w = 0;
        int run = 0;
        for (AttendEvent e : recent8w) {
            if (e.status() == 3) {
                approvedLeaveCount8w++;
                run = 0;
            } else if (e.status() == 4) {
                run++;
                if (run >= 2) {
                    consecutiveAbsenceStreak = true;
                }
            } else if (e.status() == 1 || e.status() == 2) {
                run = 0;
            }
        }

        // 账户快照：只看本班对应课程的课时账户。
        // 传入学员全部课程账户时，已结课/过期旧课的 0 余额会把正常在读的新课拖成高危（跨课程串算）
        List<RiskStudentFacts.AccountSnapshot> accountSnapshots = accountsByStudent
                .getOrDefault(cs.getStudentId(), Collections.emptyList()).stream()
                .filter(a -> Objects.equals(cg.getCourseId(), a.getCourseId()))
                .map(a -> RiskStudentFacts.AccountSnapshot.builder()
                        .remainingLessons(a.getRemainingLessons())
                        .totalLessons(a.getTotalLessons())
                        .expireDate(a.getExpireDate())
                        .build())
                .collect(Collectors.toList());

        RiskStudentFacts facts = RiskStudentFacts.builder()
                .classHasRecentSchedule(classHasRecentSchedule)
                .lastAttendDate(lastAttend)
                .scheduledCount28d(scheduledCount)
                .absentCount28d(absentCount)
                .accounts(accountSnapshots)
                .consecutiveAbsenceStreak(consecutiveAbsenceStreak)
                .approvedLeaveCount8w(approvedLeaveCount8w)
                .build();

        RiskScoreResult result = scoringEngine.score(facts, ruleProperties);
        if (result.getTotal() <= 0) {
            return null;
        }

        RiskStudentVO vo = new RiskStudentVO();
        vo.setStudentId(st.getId());
        vo.setStudentName(st.getName());
        vo.setClassId(cg.getId());
        vo.setClassName(cg.getClassName());
        vo.setCourseId(cg.getCourseId());
        vo.setCourseName(cg.getCourseId() != null ? courseNameMap.getOrDefault(cg.getCourseId(), "") : "");
        vo.setRiskScore(result.getTotal());
        vo.setRiskLevel(result.getRiskLevel());
        vo.setF1(result.getF1());
        vo.setF2(result.getF2());
        vo.setF3(result.getF3());
        vo.setF4(result.getF4());
        vo.setF5(result.getF5());
        vo.setLastAttendDate(lastAttend);
        vo.setScheduledCount28d(scheduledCount);
        vo.setAbsentCount28d(absentCount);
        vo.setAbsenceRate28d(scheduledCount > 0
                ? roundHalfUp(absentCount * 100.0 / scheduledCount, 1) : 0.0);
        vo.setRemainingLessons(result.getWorstRemainingLessons());
        vo.setTotalLessons(result.getWorstTotalLessons());
        vo.setExpireDate(result.getWorstExpireDate());
        vo.setDaysToExpire(result.getDaysToExpire());
        vo.setSuggestedAction(result.getSuggestedAction());

        StudentRiskFollowup fu = followupByStudent.get(st.getId());
        int followUpStatus = fu != null && fu.getStatus() != null ? fu.getStatus() : StudentRiskFollowup.STATUS_PENDING;
        if (followUpStatus == StudentRiskFollowup.STATUS_FOLLOWED
                && shouldReopenFollowup(vo, lastFollowupLogByStudent.get(st.getId()), LocalDateTime.now())) {
            // 已跟进后风险回升/升级或计划跟进时间到期，自动重开为待跟进
            followUpStatus = StudentRiskFollowup.STATUS_PENDING;
        }
        vo.setFollowUpStatus(followUpStatus);
        vo.setFollowUpRemark(fu != null ? fu.getRemark() : null);
        return vo;
    }

    /** V43：已跟进风险在升级、复发（分数上升）或 nextFollowUpAt 到期后应重开为待跟进。 */
    private boolean shouldReopenFollowup(RiskStudentVO vo, StudentRiskFollowupLog lastLog, LocalDateTime now) {
        if (lastLog == null) {
            return false;
        }
        if (lastLog.getNextFollowUpAt() != null && !lastLog.getNextFollowUpAt().isAfter(now)) {
            return true;
        }
        int currentRank = riskLevelRank(vo.getRiskLevel());
        int snapshotRank = riskLevelRank(lastLog.getRiskLevel());
        if (currentRank > snapshotRank) {
            return true;
        }
        return vo.getRiskScore() != null && lastLog.getRiskScore() != null
                && vo.getRiskScore() > lastLog.getRiskScore();
    }

    private int riskLevelRank(String level) {
        if (level == null) return 0;
        if (RiskScoreResult.LEVEL_HIGH.equalsIgnoreCase(level)) return 3;
        if (RiskScoreResult.LEVEL_MEDIUM.equalsIgnoreCase(level)) return 2;
        if (RiskScoreResult.LEVEL_LOW.equalsIgnoreCase(level)) return 1;
        return 0;
    }

    @Override
    @Cacheable(cacheNames = CacheNames.RISK_WARNINGS)
    public PageResult<RiskStudentVO> pageRiskWarnings(int pageNum, int pageSize, String level, Long classId,
                                                      Long courseId, String keyword, Integer followUpStatus) {
        List<RiskStudentVO> all = selfOrThis().listRiskWarnings(level, classId, courseId, keyword, followUpStatus);
        int total = all.size();
        int safePageNum = Math.max(1, pageNum);
        int safePageSize = Math.max(1, Math.min(pageSize, 200));
        long offset = (long) (safePageNum - 1) * safePageSize;
        int from = (int) Math.min(Math.max(0L, offset), total);
        int to = Math.min(from + safePageSize, total);
        // 回显真实分页参数（此前 pageNum/pageSize 恒为 0，前端分页元信息错乱）
        return PageResult.of(safePageNum, safePageSize, total, new ArrayList<>(all.subList(from, to)));
    }

    @Override
    @Cacheable(cacheNames = CacheNames.RISK_SUMMARY)
    public RiskSummaryVO summary() {
        List<RiskStudentVO> all = selfOrThis().listRiskWarnings(null, null, null, null, null);
        RiskSummaryVO summaryVO = new RiskSummaryVO();
        long high = all.stream().filter(v -> RiskScoreResult.LEVEL_HIGH.equals(v.getRiskLevel())).count();
        long medium = all.stream().filter(v -> RiskScoreResult.LEVEL_MEDIUM.equals(v.getRiskLevel())).count();
        long low = all.stream().filter(v -> RiskScoreResult.LEVEL_LOW.equals(v.getRiskLevel())).count();
        summaryVO.setTotal(all.size());
        summaryVO.setHigh(high);
        summaryVO.setMedium(medium);
        summaryVO.setLow(low);
        List<RiskSummaryVO.LevelCount> byLevel = new ArrayList<>();
        byLevel.add(RiskSummaryVO.LevelCount.of("HIGH", high));
        byLevel.add(RiskSummaryVO.LevelCount.of("MEDIUM", medium));
        byLevel.add(RiskSummaryVO.LevelCount.of("LOW", low));
        summaryVO.setByLevel(byLevel);
        return summaryVO;
    }

    /** 回测样本：一条 class_student 记录 + 计算基准日 + 是否退班 */
    private record BacktestRecord(ClassStudent member, LocalDate asOf, boolean churned) {
    }

    @Override
    public RiskBacktestVO backtest() {
        LocalDate today = LocalDate.now();
        List<ClassStudent> churnRecords = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStatus, 3)
                        .isNotNull(ClassStudent::getLeaveTime));
        List<ClassStudent> activeRecords = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStatus, 1));
        List<BacktestRecord> records = new ArrayList<>();
        for (ClassStudent cs : churnRecords) {
            if (cs.getLeaveTime() != null) {
                records.add(new BacktestRecord(cs, cs.getLeaveTime().toLocalDate(), true));
            }
        }
        for (ClassStudent cs : activeRecords) {
            records.add(new BacktestRecord(cs, today, false));
        }
        if (records.isEmpty()) {
            return RiskBacktestCalculator.evaluate(Collections.emptyList(),
                    RiskBacktestCalculator.DEFAULT_MIN_CHURN_SAMPLE);
        }

        Set<Long> classIds = records.stream().map(r -> r.member().getClassId())
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> studentIds = records.stream().map(r -> r.member().getStudentId())
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> classMap = classIds.isEmpty() ? Collections.emptyMap()
                : toMap(classGroupMapper.selectBatchIds(classIds), ClassGroup::getId);
        Map<Long, Student> studentMap = studentIds.isEmpty() ? Collections.emptyMap()
                : toMap(studentMapper.selectBatchIds(studentIds), Student::getId);

        LocalDate minAsOf = records.stream().map(BacktestRecord::asOf)
                .min(LocalDate::compareTo).orElse(today);
        LocalDate maxAsOf = records.stream().map(BacktestRecord::asOf)
                .max(LocalDate::compareTo).orElse(today);
        int absenceLookback = Math.max(1, ruleProperties.getAbsenceLookbackDays());
        int queryLookback = Math.max(90, Math.max(absenceLookback, 56));
        List<ScheduleLesson> lessons = classIds.isEmpty() ? Collections.emptyList()
                : scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .ge(ScheduleLesson::getLessonDate, minAsOf.minusDays(queryLookback))
                        .le(ScheduleLesson::getLessonDate, maxAsOf)
                        .in(ScheduleLesson::getStatus, 1, 2));
        Map<Long, List<ScheduleLesson>> lessonsByClass = lessons.stream()
                .filter(l -> l.getClassId() != null)
                .collect(Collectors.groupingBy(ScheduleLesson::getClassId));
        Map<Long, ScheduleLesson> lessonById = lessons.stream()
                .filter(l -> l.getId() != null)
                .collect(Collectors.toMap(ScheduleLesson::getId, Function.identity(), (a, b) -> a));

        Map<Long, Map<Long, List<AttendEvent>>> eventsByStudentClass = new HashMap<>();
        if (!lessonById.isEmpty()) {
            List<Attendance> attendances = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>().in(Attendance::getLessonId, lessonById.keySet()));
            for (Attendance att : attendances) {
                if (att.getStudentId() == null || att.getStatus() == null
                        || att.getStatus() < 1 || att.getStatus() > 4) {
                    continue;
                }
                ScheduleLesson lesson = lessonById.get(att.getLessonId());
                if (lesson == null || lesson.getClassId() == null || lesson.getLessonDate() == null) {
                    continue;
                }
                eventsByStudentClass
                        .computeIfAbsent(att.getStudentId(), k -> new HashMap<>())
                        .computeIfAbsent(lesson.getClassId(), k -> new ArrayList<>())
                        .add(new AttendEvent(lesson.getLessonDate(), att.getStatus(), att.getLessonId()));
            }
        }

        Map<Long, List<LessonAccount>> accountsByStudent = studentIds.isEmpty() ? Collections.emptyMap()
                : lessonAccountMapper.selectList(new LambdaQueryWrapper<LessonAccount>()
                        .in(LessonAccount::getStudentId, studentIds))
                .stream().filter(a -> a.getStudentId() != null)
                .collect(Collectors.groupingBy(LessonAccount::getStudentId));

        // 回测观察窗口：退班前 30 天（F2）；F5 仍按 8 周（56 天）
        final int observationDays = 30;
        List<RiskBacktestCalculator.Sample> samples = new ArrayList<>();
        for (BacktestRecord record : records) {
            ClassStudent cs = record.member();
            ClassGroup cg = classMap.get(cs.getClassId());
            Student st = studentMap.get(cs.getStudentId());
            LocalDate asOf = record.asOf();

            boolean classHasRecentSchedule = lessonsByClass
                    .getOrDefault(cs.getClassId(), Collections.emptyList()).stream()
                    .anyMatch(l -> l.getLessonDate() != null
                            && !l.getLessonDate().isAfter(asOf)
                            && !l.getLessonDate().isBefore(asOf.minusDays(absenceLookback)));

            List<AttendEvent> events = eventsByStudentClass
                    .getOrDefault(cs.getStudentId(), Collections.emptyMap())
                    .getOrDefault(cs.getClassId(), Collections.emptyList()).stream()
                    .filter(e -> e.lessonDate() != null && !e.lessonDate().isAfter(asOf))
                    .toList();
            LocalDate lastAttend = events.stream()
                    .filter(e -> e.status() != null && (e.status() == 1 || e.status() == 2))
                    .map(AttendEvent::lessonDate)
                    .max(LocalDate::compareTo)
                    .orElse(null);

            LocalDate windowStart = asOf.minusDays(observationDays);
            int scheduledCount = 0;
            int absentCount = 0;
            for (AttendEvent e : events) {
                if (e.lessonDate().isBefore(windowStart)) {
                    continue;
                }
                if (e.status() == 1 || e.status() == 2 || e.status() == 4) {
                    scheduledCount++;
                    if (e.status() == 4) {
                        absentCount++;
                    }
                }
            }

            LocalDate week8Start = asOf.minusDays(56);
            List<AttendEvent> recent8w = events.stream()
                    .filter(e -> !e.lessonDate().isBefore(week8Start))
                    .sorted(Comparator.comparing(AttendEvent::lessonDate).thenComparing(AttendEvent::lessonId))
                    .toList();
            boolean consecutiveAbsenceStreak = false;
            int approvedLeaveCount8w = 0;
            int run = 0;
            for (AttendEvent e : recent8w) {
                if (e.status() == 3) {
                    approvedLeaveCount8w++;
                    run = 0;
                } else if (e.status() == 4) {
                    run++;
                    if (run >= 2) {
                        consecutiveAbsenceStreak = true;
                    }
                } else if (e.status() == 1 || e.status() == 2) {
                    run = 0;
                }
            }

            List<RiskStudentFacts.AccountSnapshot> accountSnapshots = accountsByStudent
                    .getOrDefault(cs.getStudentId(), Collections.emptyList()).stream()
                    .filter(a -> cg != null && Objects.equals(cg.getCourseId(), a.getCourseId()))
                    .map(a -> RiskStudentFacts.AccountSnapshot.builder()
                            .remainingLessons(a.getRemainingLessons())
                            .totalLessons(a.getTotalLessons())
                            .expireDate(a.getExpireDate())
                            .build())
                    .collect(Collectors.toList());

            RiskStudentFacts facts = RiskStudentFacts.builder()
                    .classHasRecentSchedule(classHasRecentSchedule)
                    .lastAttendDate(lastAttend)
                    .scheduledCount28d(scheduledCount)
                    .absentCount28d(absentCount)
                    .accounts(accountSnapshots)
                    .consecutiveAbsenceStreak(consecutiveAbsenceStreak)
                    .approvedLeaveCount8w(approvedLeaveCount8w)
                    .asOfDate(asOf)
                    .build();
            RiskScoreResult score = scoringEngine.score(facts, ruleProperties);

            samples.add(RiskBacktestCalculator.Sample.builder()
                    .studentId(cs.getStudentId())
                    .studentName(st != null ? st.getName() : "")
                    .classId(cs.getClassId())
                    .className(cg != null ? cg.getClassName() : "")
                    .referenceDate(asOf)
                    .churned(record.churned())
                    .riskScore(score.getTotal())
                    .riskLevel(score.getRiskLevel())
                    .f1(score.getF1())
                    .f2(score.getF2())
                    .f3(score.getF3())
                    .f4(score.getF4())
                    .f5(score.getF5())
                    .lastAttendDate(lastAttend)
                    .scheduledCount(scheduledCount)
                    .absentCount(absentCount)
                    .remainingLessons(score.getWorstRemainingLessons())
                    .expireDate(score.getWorstExpireDate())
                    .build());
        }
        return RiskBacktestCalculator.evaluate(samples, RiskBacktestCalculator.DEFAULT_MIN_CHURN_SAMPLE);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public StudentRiskFollowup updateFollowUp(Long studentId, Integer status, String remark, Long operatorId) {
        return updateFollowUp(studentId, status, remark, null, null, operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public StudentRiskFollowup updateFollowUp(Long studentId, Integer status, String remark,
                                              String resultType, LocalDateTime nextFollowUpAt, Long operatorId) {
        if (studentId == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        if (status == null || (status != StudentRiskFollowup.STATUS_PENDING
                && status != StudentRiskFollowup.STATUS_FOLLOWED
                && status != StudentRiskFollowup.STATUS_SKIP)) {
            throw new BusinessException(400, "跟进状态只能为 0（待跟进）/1（已跟进）/2（暂不跟进）");
        }
        if (resultType != null && !RESULT_TYPES.contains(resultType)) {
            throw new BusinessException(400, "结果归因不合法");
        }

        // 风险快照：在写入前读取当前风险档位/分数，历史流水保留跟进时点快照
        RiskStudentVO risk = currentRisk(studentId);
        LocalDateTime now = LocalDateTime.now();
        StudentRiskFollowup saved = upsertSnapshot(studentId, status, remark, operatorId, now);

        StudentRiskFollowupLog log = new StudentRiskFollowupLog();
        log.setStudentId(studentId);
        log.setRiskLevel(risk != null ? risk.getRiskLevel() : null);
        log.setRiskScore(risk != null ? risk.getRiskScore() : null);
        log.setFollowUpStatus(status);
        log.setResultType(resultType);
        log.setRemark(truncate(remark, 500));
        log.setOperatorId(operatorId != null ? operatorId : 0L);
        log.setNextFollowUpAt(nextFollowUpAt);
        log.setCreateTime(now);
        followupLogMapper.insert(log);
        return saved;
    }

    private StudentRiskFollowup upsertSnapshot(Long studentId, Integer status, String remark,
                                                Long operatorId, LocalDateTime now) {
        StudentRiskFollowup existing = followupMapper.selectOne(new LambdaQueryWrapper<StudentRiskFollowup>()
                .eq(StudentRiskFollowup::getStudentId, studentId)
                .last("LIMIT 1"));
        if (existing == null) {
            StudentRiskFollowup created = new StudentRiskFollowup();
            created.setStudentId(studentId);
            applySnapshot(created, status, remark, operatorId, now);
            try {
                followupMapper.insert(created);
                return created;
            } catch (DuplicateKeyException e) {
                // 并发首次跟进：另一事务已插入，回退到更新路径
                existing = followupMapper.selectOne(new LambdaQueryWrapper<StudentRiskFollowup>()
                        .eq(StudentRiskFollowup::getStudentId, studentId)
                        .last("LIMIT 1"));
                if (existing == null) {
                    throw e;
                }
            }
        }
        applySnapshot(existing, status, remark, operatorId, now);
        followupMapper.updateById(existing);
        return existing;
    }

    private void applySnapshot(StudentRiskFollowup target, Integer status, String remark,
                               Long operatorId, LocalDateTime now) {
        target.setStatus(status);
        target.setRemark(truncate(remark, 255));
        target.setOperatorId(operatorId);
        if (status == StudentRiskFollowup.STATUS_FOLLOWED) {
            target.setFollowupTime(now);
        }
    }

    @Override
    public List<StudentRiskFollowupLog> listFollowupLogs(Long studentId) {
        if (studentId == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        return followupLogMapper.selectList(new LambdaQueryWrapper<StudentRiskFollowupLog>()
                .eq(StudentRiskFollowupLog::getStudentId, studentId)
                .orderByDesc(StudentRiskFollowupLog::getCreateTime)
                .orderByDesc(StudentRiskFollowupLog::getId));
    }

    private RiskStudentVO currentRisk(Long studentId) {
        try {
            return selfOrThis().listRiskWarnings(null, null, null, null, null).stream()
                    .filter(v -> studentId.equals(v.getStudentId()))
                    .max(Comparator.comparing(RiskStudentVO::getRiskScore,
                            Comparator.nullsLast(Integer::compareTo)))
                    .orElse(null);
        } catch (Exception e) {
            log.warn("风险快照读取失败, studentId={}", studentId, e);
            return null;
        }
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    @Override
    public Map<String, Object> notifyParents(List<Long> studentIds, String message) {
        if (studentIds == null || studentIds.isEmpty()) {
            throw new BusinessException(400, "请先选择学员");
        }
        Set<Long> studentIdSet = new HashSet<>(studentIds);
        List<ParentStudent> links = parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>().in(ParentStudent::getStudentId, studentIdSet));
        Set<Long> parentIds = links.stream()
                .map(ParentStudent::getParentUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        String content = (message == null || message.isBlank())
                ? "您孩子的到课/课时情况需要关注，请及时与机构沟通。"
                : message.trim();
        LocalDate today = LocalDate.now();
        int notified = 0;
        for (Long parentId : parentIds) {
            Notification notification = new Notification();
            notification.setUserId(parentId);
            notification.setType("RISK_REMINDER");
            notification.setTitle("流失风险提醒");
            notification.setContent(content);
            notification.setRelatedId(null);
            // 当日幂等：同一家长当天只提醒一次
            if (notificationService.sendOnce(parentId, notification,
                    "RISK_FOLLOWUP:" + parentId + ":" + today)) {
                notified++;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("parentCount", parentIds.size());
        result.put("notifiedParentCount", notified);
        return result;
    }

    private <T, K> Map<K, T> toMap(List<T> list, Function<T, K> keyFn) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        return list.stream().collect(Collectors.toMap(keyFn, Function.identity(), (a, b) -> a));
    }

    private double roundHalfUp(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }
}
