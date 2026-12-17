package com.pzhu.eduadmin.modules.statistics.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.entity.OperationLog;
import com.pzhu.eduadmin.modules.statistics.entity.Organization;
import com.pzhu.eduadmin.modules.statistics.mapper.OperationLogMapper;
import com.pzhu.eduadmin.modules.statistics.mapper.OrganizationMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements StatisticsService {

    private final OrganizationMapper organizationMapper;
    private final OperationLogMapper operationLogMapper;
    private final OperationLogService operationLogService;
    private final UserMapper userMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final AttendanceMapper attendanceMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper leadInfoMapper;

    /** 试听预约用于还原已关闭线索的历史漏斗阶段（可选依赖，兼容既有单测构造）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialBookingMapper;

    /** 课消流水统计为可选依赖，兼容既有单测构造；生产由 Spring 注入。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LessonFlowMapper lessonFlowMapper;

    /** A2 到课率公共计算器（INC-50 口径）：可选依赖，兼容既有单测构造；生产由 Spring 注入。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceRateCalculator attendanceRateCalculator;

    @Override
    public Organization getOrganization() {
        return organizationMapper.selectOne(new LambdaQueryWrapper<Organization>().last("LIMIT 1"));
    }

    @Override
    public Organization updateOrganization(Organization organization) {
        // 前端旧版可能不传 id，机构信息表只有一行，默认取首行兜底
        if (organization.getId() == null) {
            Organization existing = organizationMapper.selectOne(new LambdaQueryWrapper<Organization>().last("LIMIT 1"));
            if (existing != null) organization.setId(existing.getId());
        } else {
            // 校验指定 ID 的机构记录是否存在
            Organization existing = organizationMapper.selectById(organization.getId());
            if (existing == null) {
                throw new com.pzhu.eduadmin.common.BusinessException(404, "机构配置记录不存在");
            }
        }

        organizationMapper.updateById(organization);

        // 操作日志
        operationLogService.log("系统配置", "更新机构配置(id=" + organization.getId() + ")");

        return organizationMapper.selectById(organization.getId());
    }

    private static final Map<String, SFunction<OperationLog, ?>> OP_LOG_SORT_MAP = Map.of(
            "id", OperationLog::getId, "createTime", OperationLog::getCreateTime,
            "module", OperationLog::getModule, "operatorId", OperationLog::getOperatorId
    );

    @Override
    public Page<OperationLog> pageOperationLogs(int pageNum, int pageSize, String keyword, String sortField, String sortOrder, Long operatorId) {
        return pageOperationLogs(pageNum, pageSize, keyword, sortField, sortOrder, operatorId, null);
    }

    @Override
    public Page<OperationLog> pageOperationLogs(int pageNum, int pageSize, String keyword, String sortField, String sortOrder, Long operatorId, String module) {
        return pageOperationLogs(pageNum, pageSize, keyword, sortField, sortOrder, operatorId, module, null, null);
    }

    @Override
    public Page<OperationLog> pageOperationLogs(int pageNum, int pageSize, String keyword, String sortField, String sortOrder,
                                                Long operatorId, String module, String targetType, Long targetId) {
        LambdaQueryWrapper<OperationLog> wrapper = new LambdaQueryWrapper<>();
        QueryHelper.applyKeyword(wrapper, keyword, OperationLog::getModule, OperationLog::getOperation);
        // 操作人精确筛选（operatorId 存库，前端下拉传 id）
        wrapper.eq(operatorId != null, OperationLog::getOperatorId, operatorId);
        // 模块精确筛选（前端下拉传完整模块名，与 keyword 模糊搜索互补）
        if (module != null && !module.isBlank()) {
            wrapper.eq(OperationLog::getModule, module);
        }
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(OperationLog::getTargetType, targetType);
        }
        wrapper.eq(targetId != null, OperationLog::getTargetId, targetId);
        QueryHelper.applySort(wrapper, sortField, sortOrder, OP_LOG_SORT_MAP, () -> wrapper.orderByDesc(OperationLog::getCreateTime));
        Page<OperationLog> page = operationLogMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        if (!page.getRecords().isEmpty()) {
            Set<Long> operatorIds = page.getRecords().stream()
                    .filter(log -> log.getOperatorName() == null || log.getOperatorName().isBlank())
                    .map(OperationLog::getOperatorId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (!operatorIds.isEmpty()) {
                List<User> users = userMapper.selectList(
                        new LambdaQueryWrapper<User>().in(User::getId, operatorIds));
                Map<Long, String> nameMap = users.stream()
                        .collect(Collectors.toMap(User::getId,
                                u -> u.getRealName() != null && !u.getRealName().isBlank()
                                        ? u.getRealName()
                                        : (u.getUsername() != null ? u.getUsername() : "用户" + u.getId()),
                                (a, b) -> a));
                page.getRecords().forEach(log -> {
                    if (log.getOperatorName() != null && !log.getOperatorName().isBlank()) {
                        return;
                    }
                    String name = nameMap.get(log.getOperatorId());
                    log.setOperatorName(name != null ? name : "用户" + log.getOperatorId());
                });
            }
        }
        return page;
    }

    // ==================== Dashboard 聚合 ====================

    @Override
    @Cacheable(cacheNames = CacheNames.DASHBOARD)
    public Map<String, Object> getDashboard() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cards", buildCards());
        result.put("charts", buildCharts());
        return result;
    }

    private Map<String, Object> buildCards() {
        Map<String, Object> cards = new LinkedHashMap<>();

        // 1. 在册学员数（按 student_id 去重：class_student 为学员-班级关联表，
        //    一个学员可报名多个班级，直接 COUNT(*) 得到的是「在班人次」，
        //    会导致看板数字与学员管理列表总数不一致）
        long activeStudents = classStudentMapper.countDistinctActiveStudents();
        cards.put("activeStudents", activeStudents);

        // 2. 本月课消（P2 统一口径）：与「月度课消趋势 lessonTrend」同源，
        //    按 lesson_flow 中 change_type=2 / source_type=2 的实际扣课总量统计，
        //    不再用「已完成且有考勤的课次数」这一不同口径（补课、欠费、跨月考勤都会产生偏差）。
        YearMonth thisMonth = YearMonth.now();
        LocalDate monthStart = thisMonth.atDay(1);
        LocalDate monthEnd = thisMonth.atEndOfMonth();
        BigDecimal monthlyLessons = sumLessonConsumption(monthStart, monthEnd);
        cards.put("monthlyLessons", monthlyLessons.setScale(2, RoundingMode.HALF_UP));

        // 3. 本月营收
        BigDecimal monthlyRevenue = sumPaymentRevenue(monthStart, monthEnd);
        cards.put("monthlyRevenue", monthlyRevenue.setScale(2, RoundingMode.HALF_UP));

        // 4. 本月到课率（A2 统一口径，与教师端共用 AttendanceRateCalculator）：
        //    分母 = 应到人次 = 已开始有效课次 × 该班在读学员；分子 = 在班学员到课/迟到人次。
        //    漏点名的课次有分母无分子、插班补课不计分子，不再因「分母=已录考勤行数」虚高（INC-50/43）。
        BigDecimal attendanceRate;
        if (attendanceRateCalculator != null) {
            attendanceRate = attendanceRateCalculator.calculate(monthStart, monthEnd, null).ratePercent();
        } else {
            // 兼容既有手工构造的单测（未注入计算器）：回退旧的已录考勤口径
            long totalAttendance = attendanceMapper.countEffectiveInRange(monthStart, monthEnd);
            long attendedCount = attendanceMapper.countAttendedInRange(monthStart, monthEnd); // 到场+迟到算到课
            attendanceRate = totalAttendance > 0
                    ? BigDecimal.valueOf(attendedCount).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(totalAttendance), 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
        }
        cards.put("attendanceRate", attendanceRate);

        return cards;
    }

    /** 已完成且存在有效考勤的课次数量（P0 统一口径）。 */
    private long countCompletedLessonsWithAttendance(LocalDate start, LocalDate end) {
        List<ScheduleLesson> completed = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .ge(ScheduleLesson::getLessonDate, start)
                        .le(ScheduleLesson::getLessonDate, end)
                        .eq(ScheduleLesson::getStatus, 2)
                        .select(ScheduleLesson::getId));
        if (completed.isEmpty()) return 0;
        Set<Long> ids = completed.stream().map(ScheduleLesson::getId).collect(Collectors.toSet());
        return attendanceMapper.selectList(
                        new LambdaQueryWrapper<Attendance>()
                                .in(Attendance::getLessonId, ids)
                                .in(Attendance::getStatus, List.of(1, 2, 3, 4))
                                .select(Attendance::getLessonId))
                .stream().map(Attendance::getLessonId).distinct().count();
    }

    /** P2 课消总量：lesson_flow 考勤消费（source_type=2 扣减为负）与回冲（source_type=3 为正）的净额。 */
    private BigDecimal sumLessonConsumption(LocalDate start, LocalDate end) {
        if (lessonFlowMapper == null) {
            // 单测/旧环境兜底：按已完成且有考勤的课次计 1 课时
            return BigDecimal.valueOf(countCompletedLessonsWithAttendance(start, end));
        }
        LocalDateTime from = start.atStartOfDay();
        LocalDateTime to = end.plusDays(1).atStartOfDay();
        // V43：同时纳入 source_type=3 回冲流水，按 -change_amount 求净消耗（扣减为负、回冲为正）。
        List<LessonFlow> flows = lessonFlowMapper.selectList(
                new LambdaQueryWrapper<LessonFlow>()
                        .in(LessonFlow::getSourceType, List.of(2, 3))
                        .ge(LessonFlow::getCreateTime, from)
                        .lt(LessonFlow::getCreateTime, to)
                        .select(LessonFlow::getChangeAmount));
        return flows.stream()
                .map(LessonFlow::getChangeAmount)
                .filter(Objects::nonNull)
                .map(BigDecimal::negate)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .max(BigDecimal.ZERO);
    }

    private Map<String, Object> buildCharts() {
        Map<String, Object> charts = new LinkedHashMap<>();

        // 1. 月度课消趋势（近6月）：P2 改为按 lesson_flow 实际扣课总量
        //    口径 change_type=2（减少）、source_type=2（考勤消费），汇总 |change_amount|。
        List<Map<String, Object>> lessonTrend = new ArrayList<>();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM");
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = YearMonth.now().minusMonths(i);
            LocalDate s = ym.atDay(1);
            LocalDate e = ym.atEndOfMonth();
            BigDecimal count = sumLessonConsumption(s, e);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("month", ym.format(fmt));
            item.put("count", count.setScale(2, RoundingMode.HALF_UP));
            lessonTrend.add(item);
        }
        charts.put("lessonTrend", lessonTrend);

        // 2. 营收统计（近6月）
        List<Map<String, Object>> revenueTrend = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = YearMonth.now().minusMonths(i);
            LocalDate s = ym.atDay(1);
            LocalDate e = ym.atEndOfMonth();
            BigDecimal amount = sumPaymentRevenue(s, e);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("month", ym.format(fmt));
            item.put("amount", amount.setScale(2, RoundingMode.HALF_UP));
            revenueTrend.add(item);
        }
        charts.put("revenueTrend", revenueTrend);

        // 3. 到课率趋势（近6月）
        List<Map<String, Object>> attendanceTrend = new ArrayList<>();
        // 限制查询范围为近6个月，避免加载全量历史数据导致内存溢出
        LocalDate sixMonthsAgo = LocalDate.now().minusMonths(6).withDayOfMonth(1);
        List<ScheduleLesson> allLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getStatus, 2)
                        .ge(ScheduleLesson::getLessonDate, sixMonthsAgo));
        Set<Long> allLessonIds = allLessons.stream().map(ScheduleLesson::getId).collect(Collectors.toSet());
        // S4: 空集合 IN 防护 — 无已完成课次时跳过考勤查询，避免全表扫描
        List<Attendance> allAttendances;
        if (allLessonIds.isEmpty()) {
            allAttendances = Collections.emptyList();
        } else {
            allAttendances = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>().in(Attendance::getLessonId, allLessonIds));
        }
        for (int i = 5; i >= 0; i--) {
            YearMonth ym = YearMonth.now().minusMonths(i);
            // INC-74：近 6 月到课率趋势改用与仪表盘卡片完全相同的口径（AttendanceRateCalculator），
            // 分母 = 当日在班名册还原的应到人次，不再是「已录考勤行数」——
            // 漏点名的课次在旧口径里根本不进分母，趋势线会比卡片明显偏高，同一指标两张脸。
            BigDecimal rate;
            if (attendanceRateCalculator != null) {
                rate = attendanceRateCalculator.calculate(ym.atDay(1), ym.atEndOfMonth(), null).ratePercent();
            } else {
                // 兼容既有手工构造的单测（未注入计算器）：回退旧的已录考勤口径
                Set<Long> monthLessonIds = allLessons.stream().filter(l -> {
                    LocalDate d = l.getLessonDate();
                    return d != null && YearMonth.from(d).equals(ym);
                }).map(ScheduleLesson::getId).collect(Collectors.toSet());
                long attended = allAttendances.stream().filter(a -> monthLessonIds.contains(a.getLessonId()) && a.getStatus() != null && (a.getStatus() == 1 || a.getStatus() == 2)).count();
                long total = allAttendances.stream().filter(a -> monthLessonIds.contains(a.getLessonId()) && a.getStatus() != null && (a.getStatus() == 1 || a.getStatus() == 2 || a.getStatus() == 3 || a.getStatus() == 4)).count();
                rate = total > 0
                        ? BigDecimal.valueOf(attended).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("month", ym.format(fmt));
            item.put("rate", rate);
            attendanceTrend.add(item);
        }
        charts.put("attendanceTrend", attendanceTrend);

        return charts;
    }

    private BigDecimal sumPaymentRevenue(LocalDate start, LocalDate end) {
        List<PaymentRecord> records = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .ge(PaymentRecord::getPayTime, start.atStartOfDay())
                        .lt(PaymentRecord::getPayTime, end.plusDays(1).atStartOfDay())
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        BigDecimal totalPayment = records.stream()
                .map(r -> r.getAmount() != null ? r.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 扣减同期已审核通过的退费金额
        // V24：改按 refund_record.audit_time（收付实现制）归属期间，与财务对账单 100% 同源；
        // 历史已审但 audit_time 为空时回退 update_time，再回退 create_time。
        LocalDateTime rangeStart = start.atStartOfDay();
        LocalDateTime rangeEnd = end.plusDays(1).atStartOfDay();
        List<RefundRecord> refunds = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>()
                        .eq(RefundRecord::getStatus, 2)
                        .and(w -> w
                                .and(a -> a.ge(RefundRecord::getAuditTime, rangeStart)
                                        .lt(RefundRecord::getAuditTime, rangeEnd))
                                .or(b -> b.isNull(RefundRecord::getAuditTime)
                                        .and(c -> c.ge(RefundRecord::getUpdateTime, rangeStart)
                                                .lt(RefundRecord::getUpdateTime, rangeEnd)
                                                .or(d -> d.isNull(RefundRecord::getUpdateTime)
                                                        .ge(RefundRecord::getCreateTime, rangeStart)
                                                        .lt(RefundRecord::getCreateTime, rangeEnd))))));
        BigDecimal totalRefund = refunds.stream()
                .map(r -> r.getAmount() != null ? r.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return totalPayment.subtract(totalRefund);
    }

    // ==================== 教师工作量统计 ====================

    @Override
    public List<Map<String, Object>> getTeacherWorkload(String month) {
        YearMonth ym;
        if (month != null && !month.isBlank()) {
            try {
                ym = YearMonth.parse(month, DateTimeFormatter.ofPattern("yyyy-MM"));
            } catch (java.time.format.DateTimeParseException e) {
                throw new BusinessException(400, "month 日期格式不正确，应为 yyyy-MM");
            }
        } else {
            ym = YearMonth.now();
        }
        LocalDate monthStart = ym.atDay(1);
        LocalDate monthEnd = ym.atEndOfMonth();

        // 查询指定月份所有已结课课次（P0 统一口径）
        List<ScheduleLesson> completedLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .ge(ScheduleLesson::getLessonDate, monthStart)
                        .le(ScheduleLesson::getLessonDate, monthEnd)
                        .eq(ScheduleLesson::getStatus, 2));
        Set<Long> attendedIds;
        if (!completedLessons.isEmpty()) {
            Set<Long> lessonIds = completedLessons.stream().map(ScheduleLesson::getId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            attendedIds = attendanceMapper.selectList(
                            new LambdaQueryWrapper<Attendance>()
                                    .in(Attendance::getLessonId, lessonIds)
                                    .in(Attendance::getStatus, List.of(1, 2, 3, 4))
                                    .select(Attendance::getLessonId))
                    .stream().map(Attendance::getLessonId).collect(Collectors.toSet());
        } else {
            attendedIds = Collections.emptySet();
        }

        // 按教师聚合：完成课次=已结课且有有效考勤；已结课未考勤=已结课但无任何有效考勤
        Map<Long, Long> teacherCountMap = completedLessons.stream()
                .filter(l -> l.getTeacherId() != null && attendedIds.contains(l.getId()))
                .collect(Collectors.groupingBy(ScheduleLesson::getTeacherId, Collectors.counting()));
        Map<Long, Long> pendingCountMap = completedLessons.stream()
                .filter(l -> l.getTeacherId() != null && !attendedIds.contains(l.getId()))
                .collect(Collectors.groupingBy(ScheduleLesson::getTeacherId, Collectors.counting()));

        // 获取教师姓名（包含仅有待补录课次的教师）
        Set<Long> teacherIds = new java.util.TreeSet<>();
        teacherIds.addAll(teacherCountMap.keySet());
        teacherIds.addAll(pendingCountMap.keySet());
        final Map<Long, String> nameMap;
        if (!teacherIds.isEmpty()) {
            List<User> users = userMapper.selectList(
                    new LambdaQueryWrapper<User>().in(User::getId, teacherIds));
            nameMap = users.stream().collect(Collectors.toMap(User::getId,
                    u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                    (a, b) -> a));
        } else {
            nameMap = Collections.emptyMap();
        }

        return teacherIds.stream().map(teacherId -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("teacherId", teacherId);
            item.put("teacherName", nameMap.getOrDefault(teacherId, "教师" + teacherId));
            item.put("lessonCount", teacherCountMap.getOrDefault(teacherId, 0L));
            item.put("pendingAttendanceCount", pendingCountMap.getOrDefault(teacherId, 0L));
            return item;
        }).collect(Collectors.toList());
    }

    // ==================== 学员流失率趋势 ====================

    @Override
    public List<Map<String, Object>> getStudentLossTrend() {
        List<Map<String, Object>> trend = new ArrayList<>();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM");

        for (int i = 5; i >= 0; i--) {
            YearMonth ym = YearMonth.now().minusMonths(i);
            LocalDate monthStart = ym.atDay(1);
            LocalDate monthEnd = ym.atEndOfMonth();

            // 修复: 使用时间逻辑代替当前状态过滤，避免历史月份数据偏低
            // 月初在班人数 = 月初之前入班 且 在月初时仍在班（当前仍活跃，或离班时间>=月初）
            long beginCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .lt(ClassStudent::getJoinTime, monthStart.atStartOfDay())
                            .and(w -> w
                                    .eq(ClassStudent::getStatus, 1)
                                    .or(o -> o
                                            .ne(ClassStudent::getStatus, 1)
                                            .apply("COALESCE(leave_time, update_time) >= {0}",
                                                    monthStart.atStartOfDay()))));

            // 本月新入班人数（不论当前状态，只要入班时间在本月内）
            long newJoinCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .ge(ClassStudent::getJoinTime, monthStart.atStartOfDay())
                            .lt(ClassStudent::getJoinTime, monthEnd.plusDays(1).atStartOfDay()));

            // 本月退班人数（status = 3 且离班时间在本月；历史无 leave_time 的行回退 update_time）
            long lossCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStatus, 3)
                            .apply("COALESCE(leave_time, update_time) >= {0}", monthStart.atStartOfDay())
                            .apply("COALESCE(leave_time, update_time) < {0}", monthEnd.plusDays(1).atStartOfDay()));

            // 分母 = 月初在班 + 本月新入班（本月曾处于在班状态的总人数）
            long denominator = beginCount + newJoinCount;
            BigDecimal rate = denominator > 0
                    ? BigDecimal.valueOf(lossCount).multiply(BigDecimal.valueOf(100))
                            .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("month", ym.format(fmt));
            item.put("activeCount", beginCount);
            item.put("lossCount", lossCount);
            item.put("lossRate", rate);
            trend.add(item);
        }
        return trend;
    }

    @Override
    public List<Map<String, Object>> getClassActivity() {
        List<ClassGroup> classes = classGroupMapper.selectList(
                new LambdaQueryWrapper<ClassGroup>().eq(ClassGroup::getStatus, 1));
        if (classes.isEmpty()) return Collections.emptyList();

        Set<Long> classIds = classes.stream().map(ClassGroup::getId).collect(Collectors.toSet());

        // 当前学员数
        Map<Long, Long> studentCount = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .in(ClassStudent::getClassId, classIds)
                        .eq(ClassStudent::getStatus, 1))
                .stream().collect(Collectors.groupingBy(ClassStudent::getClassId, Collectors.counting()));

        // 课次统计：只统计有效课次（1-待上课、2-已完成），排除已取消(3)/已调课(4)
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .in(ScheduleLesson::getStatus, 1, 2)
                        .select(ScheduleLesson::getId, ScheduleLesson::getClassId, ScheduleLesson::getStatus, ScheduleLesson::getLessonDate));

        Map<Long, List<ScheduleLesson>> lessonByClass = lessons.stream()
                .filter(l -> l.getStatus() != null && (l.getStatus() == 1 || l.getStatus() == 2))
                .collect(Collectors.groupingBy(ScheduleLesson::getClassId));

        Set<Long> allLessonIds = lessonByClass.values().stream().flatMap(List::stream)
                .map(ScheduleLesson::getId).collect(Collectors.toSet());

        // 出勤率
        Map<Long, Long> attendancePresent = new HashMap<>();
        Map<Long, Long> attendanceTotal = new HashMap<>();
        Set<Long> attendedLessonIds = new HashSet<>();
        if (!allLessonIds.isEmpty()) {
            // 构建 Map 替代 O(n×m) 线性扫描
            Map<Long, ScheduleLesson> lessonMap = lessonByClass.values().stream().flatMap(List::stream)
                    .collect(Collectors.toMap(ScheduleLesson::getId, l -> l));
            List<Attendance> attendances = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>().in(Attendance::getLessonId, allLessonIds));
            for (Attendance a : attendances) {
                ScheduleLesson sl = lessonMap.get(a.getLessonId());
                if (sl == null) continue;
                // 分母口径与仪表盘卡片统一，仅统计有效考勤状态 1=到场,2=迟到,3=请假,4=缺勤
                if (a.getStatus() == null || a.getStatus() < 1 || a.getStatus() > 4) continue;
                attendedLessonIds.add(a.getLessonId());
                Long cid = sl.getClassId();
                attendanceTotal.merge(cid, 1L, Long::sum);
                if (a.getStatus() == 1 || a.getStatus() == 2) {
                    attendancePresent.merge(cid, 1L, Long::sum);
                }
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (ClassGroup cg : classes) {
            long sc = studentCount.getOrDefault(cg.getId(), 0L);
            List<ScheduleLesson> clsLessons = lessonByClass.getOrDefault(cg.getId(), Collections.emptyList());
            long completed = clsLessons.stream()
                    .filter(l -> Integer.valueOf(2).equals(l.getStatus())
                            && attendedLessonIds.contains(l.getId()))
                    .count();
            long totalLessons = clsLessons.size();
            long attPresent = attendancePresent.getOrDefault(cg.getId(), 0L);
            long attTotal = attendanceTotal.getOrDefault(cg.getId(), 0L);
            double attRate = attTotal > 0 ? Math.round((double) attPresent / attTotal * 100.0) / 100.0 : 0.0;
            LocalDate lastDate = clsLessons.stream()
                    .map(ScheduleLesson::getLessonDate).filter(Objects::nonNull)
                    .max(LocalDate::compareTo).orElse(null);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("classId", cg.getId());
            item.put("className", cg.getClassName());
            item.put("studentCount", sc);
            item.put("maxStudentCount", cg.getMaxStudentCount() == null ? 0 : cg.getMaxStudentCount());
            item.put("completedLessons", completed);
            item.put("totalLessons", totalLessons);
            item.put("attendanceRate", attRate);
            item.put("lastLessonDate", lastDate != null ? lastDate.toString() : null);
            result.add(item);
        }
        return result;
    }

    @Override
    public List<Map<String, Object>> getCourseProfit() {
        List<Course> courses = courseMapper.selectList(
                new LambdaQueryWrapper<Course>().orderByDesc(Course::getId));
        if (courses.isEmpty()) return Collections.emptyList();

        // 仅加载现有课程的缴费记录，避免全表加载 OOM
        Set<Long> courseIds = courses.stream().map(Course::getId).collect(Collectors.toSet());
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>().in(PaymentRecord::getCourseId, courseIds)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        List<RefundRecord> refunds = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>().eq(RefundRecord::getStatus, 2));

        Map<Long, BigDecimal> incomeMap = new HashMap<>();
        for (PaymentRecord p : payments) {
            if (p.getCourseId() != null) {
                incomeMap.merge(p.getCourseId(), p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO, BigDecimal::add);
            }
        }

        // 退费通过enrollmentId→enrollment→courseId 映射
        Map<Long, BigDecimal> refundMap = new HashMap<>();
        if (!refunds.isEmpty()) {
            Set<Long> enrollmentIds = refunds.stream().map(RefundRecord::getEnrollmentId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, Enrollment> enrollmentMap = Collections.emptyMap();
            if (!enrollmentIds.isEmpty()) {
                // 用 IncludeDeleted 查询，避免已退班（逻辑删除）报名的退费被丢弃导致利润高估
                enrollmentMap = enrollmentMapper.selectBatchIdsIncludeDeleted(enrollmentIds).stream()
                        .collect(Collectors.toMap(Enrollment::getId, e -> e, (a, b) -> a));
            }
            for (RefundRecord r : refunds) {
                if (r.getEnrollmentId() != null && r.getAmount() != null) {
                    Enrollment en = enrollmentMap.get(r.getEnrollmentId());
                    if (en != null && en.getCourseId() != null) {
                        refundMap.merge(en.getCourseId(), r.getAmount(), BigDecimal::add);
                    }
                }
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Course c : courses) {
            BigDecimal income = incomeMap.getOrDefault(c.getId(), BigDecimal.ZERO);
            BigDecimal refund = refundMap.getOrDefault(c.getId(), BigDecimal.ZERO);
            BigDecimal net = income.subtract(refund);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("courseId", c.getId());
            item.put("courseName", c.getName());
            item.put("income", income.setScale(2, RoundingMode.HALF_UP));
            item.put("refund", refund.setScale(2, RoundingMode.HALF_UP));
            item.put("netProfit", net.setScale(2, RoundingMode.HALF_UP));
            result.add(item);
        }
        return result;
    }

    @Override
    public List<Map<String, Object>> getPaymentRate() {
        List<Course> courses = courseMapper.selectList(
                new LambdaQueryWrapper<Course>().orderByDesc(Course::getId));
        if (courses.isEmpty()) return Collections.emptyList();

        // 使用报名数量比率代替金额比率，避免课程调价导致历史数据不准确
        // 仅加载现有课程的缴费记录，避免全表加载 OOM
        Set<Long> courseIds = courses.stream().map(Course::getId).collect(Collectors.toSet());
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>().in(PaymentRecord::getCourseId, courseIds)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        Set<Long> paidEnrollmentIds = payments.stream()
                .map(PaymentRecord::getEnrollmentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 报名记录（仅审核通过/已缴费状态）
        List<Enrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>().in(Enrollment::getStatus, 2, 3));

        // 按课程统计：总报名数 vs 已缴费报名数
        Map<Long, Long> totalMap = new HashMap<>();
        Map<Long, Long> paidCountMap = new HashMap<>();
        for (Enrollment e : enrollments) {
            if (e.getCourseId() != null) {
                totalMap.merge(e.getCourseId(), 1L, Long::sum);
                if (paidEnrollmentIds.contains(e.getId())) {
                    paidCountMap.merge(e.getCourseId(), 1L, Long::sum);
                }
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Course c : courses) {
            long total = totalMap.getOrDefault(c.getId(), 0L);
            long paid = paidCountMap.getOrDefault(c.getId(), 0L);
            double rate = total > 0
                    ? BigDecimal.valueOf(paid).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP).doubleValue()
                    : 0.0;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("courseId", c.getId());
            item.put("courseName", c.getName());
            item.put("expected", total);
            item.put("paid", paid);
            item.put("rate", rate);
            result.add(item);
        }
        return result;
    }

    @Override
    public Map<String, Object> getLeadFunnel() {
        // 漏斗口径（V19）：状态达到某阶段即计入该阶段（含其后阶段）——
        // 已约试听 = status IN (2,3,4)；已到店 = status IN (3,4)；已转化 = status = 4。
        // 关闭(5)线索在关闭前若已产生试听/到店，仍计入对应阶段，避免关闭动作让漏斗计数倒退。
        long total = nullSafe(leadInfoMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()));
        long booked = nullSafe(leadInfoMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()
                        .in(com.pzhu.eduadmin.modules.lead.entity.LeadInfo::getStatus, List.of(2, 3, 4))));
        long visited = nullSafe(leadInfoMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()
                        .in(com.pzhu.eduadmin.modules.lead.entity.LeadInfo::getStatus, List.of(3, 4))));
        long converted = nullSafe(leadInfoMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()
                        .eq(com.pzhu.eduadmin.modules.lead.entity.LeadInfo::getStatus, 4)));

        if (trialBookingMapper != null) {
            try {
                List<com.pzhu.eduadmin.modules.lead.entity.TrialBooking> bookings = trialBookingMapper.selectList(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>()
                                .select(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getLeadId,
                                        com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus,
                                        com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getCheckedInAt)
                                // 仅统计已确认/已完成/已到店等有效试听，排除 0-待确认与 4-已取消
                                .in(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus, List.of(1, 2, 3)));
                Set<Long> closedBooked = new HashSet<>();
                Set<Long> closedVisited = new HashSet<>();
                if (bookings != null) {
                    for (com.pzhu.eduadmin.modules.lead.entity.TrialBooking b : bookings) {
                        if (b.getLeadId() == null) continue;
                        closedBooked.add(b.getLeadId());
                        if (Integer.valueOf(2).equals(b.getStatus()) || b.getCheckedInAt() != null) {
                            closedVisited.add(b.getLeadId());
                        }
                    }
                }
                if (!closedBooked.isEmpty() || !closedVisited.isEmpty()) {
                    List<com.pzhu.eduadmin.modules.lead.entity.LeadInfo> closedLeads = leadInfoMapper.selectList(
                            new LambdaQueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()
                                    .eq(com.pzhu.eduadmin.modules.lead.entity.LeadInfo::getStatus, 5)
                                    .select(com.pzhu.eduadmin.modules.lead.entity.LeadInfo::getId));
                    if (closedLeads != null) {
                        for (com.pzhu.eduadmin.modules.lead.entity.LeadInfo lead : closedLeads) {
                            if (closedBooked.contains(lead.getId())) booked++;
                            if (closedVisited.contains(lead.getId())) visited++;
                        }
                    }
                }
            } catch (Exception ignored) {
                // 试听表查询异常时退回原口径，不影响漏斗主查询
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalLeads", total);
        result.put("bookedTrials", booked);
        result.put("visitedTrials", visited);
        result.put("converted", converted);
        result.put("bookingRate", ratio(booked, total));
        result.put("visitRate", ratio(visited, booked));
        result.put("conversionRate", ratio(converted, total));

        // 按来源渠道分布（1线上H5/2转介绍/3自然进店/4其他）：全量线索计数
        List<Map<String, Object>> rows = leadInfoMapper.selectMaps(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<com.pzhu.eduadmin.modules.lead.entity.LeadInfo>()
                        .select("source_channel", "COUNT(*) AS cnt")
                        .groupBy("source_channel"));
        Map<String, Object> distribution = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object channel = row.get("source_channel");
            Object cnt = row.get("cnt");
            String key = switch (channel == null ? 4 : ((Number) channel).intValue()) {
                case 1 -> "onlineH5";
                case 2 -> "referral";
                case 3 -> "walkIn";
                default -> "other";
            };
            distribution.put(key, cnt == null ? 0 : ((Number) cnt).longValue());
        }
        result.put("sourceDistribution", distribution);
        return result;
    }

    private long nullSafe(Long count) {
        return count != null ? count : 0;
    }

    /** 比率（2 位小数）：分母为 0 返回 0.0 */
    private double ratio(long numerator, long denominator) {
        return denominator > 0
                ? BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP).doubleValue()
                : 0.0;
    }
}
