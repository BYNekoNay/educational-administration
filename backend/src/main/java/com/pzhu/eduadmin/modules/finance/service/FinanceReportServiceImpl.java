package com.pzhu.eduadmin.modules.finance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import static com.pzhu.eduadmin.common.excel.ExcelCellSanitizer.sanitize;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.PromotionRedemption;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.mapper.NotificationMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 财务对账、应收账龄、续费转化与流式导出实现（V24）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinanceReportServiceImpl implements FinanceReportService {

    private static final int MAX_RANGE_DAYS = 31;
    private static final int MAX_EXPORT_ROWS = 50_000;
    private static final int BATCH_SIZE = 1000;

    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final PromotionRedemptionMapper promotionRedemptionMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final CourseMapper courseMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final NotificationMapper notificationMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService operationLogService;

    /** 欠费账龄统计的可选依赖，兼容既有单测；生产由 Spring 注入。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceMapper attendanceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ScheduleLessonMapper scheduleLessonMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ClassGroupMapper classGroupMapper;

    // ==================== 日结 / 月结 ====================

    @Override
    public Map<String, Object> reconciliation(String mode, String date, String startDate, String endDate) {
        LocalDate start;
        LocalDate end;
        if (startDate != null && !startDate.isBlank()) {
            start = parseDate(startDate, "startDate");
            end = parseDate(endDate != null && !endDate.isBlank() ? endDate : startDate, "endDate");
        } else {
            String effectiveMode = resolveMode(mode, date);
            LocalDate anchor = parseAnchor(effectiveMode, date);
            if ("daily".equals(effectiveMode)) {
                start = anchor;
                end = anchor;
            } else {
                YearMonth ym = YearMonth.from(anchor);
                start = ym.atDay(1);
                end = ym.atEndOfMonth();
            }
        }
        if (end.isBefore(start)) {
            throw new BusinessException(400, "结束日期不能早于开始日期");
        }
        long span = ChronoUnit.DAYS.between(start, end) + 1;
        if (span > MAX_RANGE_DAYS) {
            throw new BusinessException(400, "对账跨度不能超过31天，请缩小日期范围");
        }

        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .ge(PaymentRecord::getPayTime, start.atStartOfDay())
                        .lt(PaymentRecord::getPayTime, end.plusDays(1).atStartOfDay())
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        List<RefundRecord> refunds = refundRecordMapper.selectList(approvedRefundWrapper(start, end));
        List<PromotionRedemption> activeRedemptions = promotionRedemptionMapper.selectList(
                new LambdaQueryWrapper<PromotionRedemption>()
                        .eq(PromotionRedemption::getStatus, 1)
                        .ge(PromotionRedemption::getCreateTime, start.atStartOfDay())
                        .lt(PromotionRedemption::getCreateTime, end.plusDays(1).atStartOfDay()));
        List<PromotionRedemption> revokedRedemptions = promotionRedemptionMapper.selectList(
                new LambdaQueryWrapper<PromotionRedemption>()
                        .eq(PromotionRedemption::getStatus, 2)
                        .ge(PromotionRedemption::getRevokedAt, start.atStartOfDay())
                        .lt(PromotionRedemption::getRevokedAt, end.plusDays(1).atStartOfDay()));

        BigDecimal grossPayment = payments.stream().map(p -> nz(p.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalDiscount = payments.stream().map(p -> nz(p.getDiscountAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalRefund = refunds.stream().map(r -> nz(r.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netRevenue = grossPayment.subtract(totalRefund).setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", span == 1 ? "daily" : "monthly");
        result.put("startDate", start.toString());
        result.put("endDate", end.toString());
        result.put("grossPayment", grossPayment);
        result.put("totalDiscount", totalDiscount);
        result.put("totalRefund", totalRefund);
        result.put("netRevenue", netRevenue);
        result.put("paymentCount", payments.size());
        result.put("refundCount", refunds.size());
        result.put("redemptionCount", activeRedemptions.size());
        result.put("revokedRedemptionCount", revokedRedemptions.size());
        result.put("payMethodBreakdown", payMethodBreakdown(payments, grossPayment));
        result.put("dailyItems", dailyItems(payments, refunds, start, end));
        return result;
    }

    private List<Map<String, Object>> payMethodBreakdown(List<PaymentRecord> payments, BigDecimal gross) {
        Map<Integer, List<PaymentRecord>> grouped = payments.stream()
                .collect(Collectors.groupingBy(p -> p.getPayType() != null ? p.getPayType() : 0));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map.Entry<Integer, List<PaymentRecord>> entry : grouped.entrySet()) {
            BigDecimal amount = entry.getValue().stream().map(p -> nz(p.getAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
            BigDecimal ratio = gross.signum() > 0
                    ? amount.multiply(BigDecimal.valueOf(100))
                            .divide(gross, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("payType", entry.getKey());
            item.put("payMethod", payMethodLabel(entry.getKey()));
            item.put("count", entry.getValue().size());
            item.put("amount", amount);
            item.put("ratio", ratio);
            items.add(item);
        }
        items.sort((a, b) -> ((BigDecimal) b.get("amount")).compareTo((BigDecimal) a.get("amount")));
        return items;
    }

    private List<Map<String, Object>> dailyItems(List<PaymentRecord> payments,
                                                 List<RefundRecord> refunds,
                                                 LocalDate start, LocalDate end) {
        Map<LocalDate, BigDecimal> paymentByDay = new HashMap<>();
        for (PaymentRecord p : payments) {
            LocalDate day = p.getPayTime().toLocalDate();
            paymentByDay.merge(day, nz(p.getAmount()), BigDecimal::add);
        }
        Map<LocalDate, BigDecimal> refundByDay = new HashMap<>();
        for (RefundRecord r : refunds) {
            LocalDateTime effective = effectiveAuditTime(r);
            if (effective == null) {
                continue;
            }
            refundByDay.merge(effective.toLocalDate(), nz(r.getAmount()), BigDecimal::add);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            BigDecimal income = paymentByDay.getOrDefault(d, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal refund = refundByDay.getOrDefault(d, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("income", income);
            item.put("refund", refund);
            item.put("net", income.subtract(refund).setScale(2, RoundingMode.HALF_UP));
            items.add(item);
        }
        return items;
    }

    // ==================== 应收账龄 ====================

    @Override
    public Map<String, Object> receivableAging() {
        List<Enrollment> pending = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStatus, 2)
                .orderByAsc(Enrollment::getCreateTime));
        Set<Long> courseIds = pending.stream().map(Enrollment::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, BigDecimal> coursePrice = courseIds.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(courseIds).stream()
                        .collect(Collectors.toMap(Course::getId,
                                c -> c.getPrice() != null ? c.getPrice() : BigDecimal.ZERO, (a, b) -> a));

        String[] bucketNames = {"0-3天", "4-7天", "8-15天", "16-30天", ">30天"};
        long[] counts = new long[bucketNames.length];
        BigDecimal[] amounts = new BigDecimal[bucketNames.length];
        for (int i = 0; i < amounts.length; i++) {
            amounts[i] = BigDecimal.ZERO;
        }
        LocalDateTime now = LocalDateTime.now();
        for (Enrollment e : pending) {
            long waitDays = e.getCreateTime() == null ? 0
                    : Math.max(0, ChronoUnit.DAYS.between(e.getCreateTime(), now));
            int idx = waitDays <= 3 ? 0 : waitDays <= 7 ? 1 : waitDays <= 15 ? 2 : waitDays <= 30 ? 3 : 4;
            counts[idx]++;
            amounts[idx] = amounts[idx].add(coursePrice.getOrDefault(e.getCourseId(), BigDecimal.ZERO));
        }
        // 欠费落账（P1）：考勤欠费课时按课程单价折算金额，按考勤产生时间纳入同一账龄桶
        int arrearCount = 0;        BigDecimal arrearAmount = BigDecimal.ZERO;
        if (attendanceMapper != null && scheduleLessonMapper != null && classGroupMapper != null) {
            List<Attendance> arrears = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>()
                            .gt(Attendance::getArrearLessons, BigDecimal.ZERO)
                            .orderByAsc(Attendance::getCreateTime));
            if (!arrears.isEmpty()) {
                Set<Long> lessonIds = arrears.stream().map(Attendance::getLessonId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, ScheduleLesson> lessonMap = lessonIds.isEmpty() ? Map.of()
                        : scheduleLessonMapper.selectBatchIds(lessonIds).stream()
                                .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
                Set<Long> classIds = lessonMap.values().stream().map(ScheduleLesson::getClassId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, ClassGroup> classMap = classIds.isEmpty() ? Map.of()
                        : classGroupMapper.selectBatchIds(classIds).stream()
                                .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));
                Set<Long> arrearCourseIds = classMap.values().stream().map(ClassGroup::getCourseId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, Course> courseMap = arrearCourseIds.isEmpty() ? Map.of()
                        : courseMapper.selectBatchIds(arrearCourseIds).stream()
                                .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
                // INC-83-bis：账龄报表的欠费金额同样不应绕过已落库的折后单价快照。
                // 批量取一次「学员+课程 → 最近一笔有效缴费的实付单价」，按 (学员,课程) 分组，
                // 避免逐条欠费记录回查造成 N+1。
                Map<String, BigDecimal> snapshotPrices = loadPaymentUnitPriceSnapshots(
                        arrears.stream().map(Attendance::getStudentId).filter(Objects::nonNull)
                                .collect(Collectors.toSet()));
                for (Attendance a : arrears) {
                    ScheduleLesson lesson = lessonMap.get(a.getLessonId());
                    ClassGroup cg = lesson != null ? classMap.get(lesson.getClassId()) : null;
                    Course course = cg != null ? courseMap.get(cg.getCourseId()) : null;
                    BigDecimal unitPrice = snapshotPrices.getOrDefault(
                            a.getStudentId() + ":" + (cg != null ? cg.getCourseId() : null), null);
                    if (unitPrice == null && course != null && course.getPrice() != null
                            && course.getTotalLessons() != null && course.getTotalLessons() > 0) {
                        unitPrice = course.getPrice().divide(
                                BigDecimal.valueOf(course.getTotalLessons()), 4, RoundingMode.HALF_UP);
                    }
                    if (unitPrice == null) {
                        unitPrice = BigDecimal.ZERO;
                    }
                    BigDecimal amount = a.getArrearLessons().multiply(unitPrice);
                    LocalDateTime occurred = a.getCreateTime() != null ? a.getCreateTime() : now;
                    long waitDays = Math.max(0, ChronoUnit.DAYS.between(occurred, now));
                    int idx = waitDays <= 3 ? 0 : waitDays <= 7 ? 1 : waitDays <= 15 ? 2 : waitDays <= 30 ? 3 : 4;
                    counts[idx]++;
                    amounts[idx] = amounts[idx].add(amount);
                    arrearCount++;
                    arrearAmount = arrearAmount.add(amount);
                }
            }
        }
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (int i = 0; i < bucketNames.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("bucket", bucketNames[i]);
            item.put("count", counts[i]);
            item.put("amount", amounts[i].setScale(2, RoundingMode.HALF_UP));
            buckets.add(item);
        }
        BigDecimal totalAmount = amounts[0].add(amounts[1]).add(amounts[2]).add(amounts[3]).add(amounts[4])
                .setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", 2);
        result.put("totalCount", pending.size() + arrearCount);
        result.put("totalAmount", totalAmount);
        result.put("enrollmentCount", pending.size());
        result.put("arrearCount", arrearCount);
        result.put("arrearAmount", arrearAmount.setScale(2, RoundingMode.HALF_UP));
        result.put("buckets", buckets);
        return result;
    }

    // ==================== 续费转化 ====================

    @Override
    public Map<String, Object> renewalConversion(Integer days) {
        int windowDays = days == null ? 30 : days;
        if (windowDays < 1 || windowDays > 90) {
            throw new BusinessException(400, "统计窗口须为 1~90 天");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime from = now.minusDays(windowDays);
        List<Notification> notifications = notificationMapper.selectList(
                new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getType, "LESSON_EXPIRY")
                        .isNotNull(Notification::getRelatedId)
                        .ge(Notification::getCreateTime, from)
                        .orderByAsc(Notification::getCreateTime));
        if (notifications.isEmpty()) {
            return conversionResult(windowDays, 0, 0, 0, 0, BigDecimal.ZERO);
        }
        Set<Long> accountIds = notifications.stream().map(Notification::getRelatedId)
                .collect(Collectors.toSet());
        Map<Long, LessonAccount> accountMap = lessonAccountMapper.selectBatchIds(accountIds).stream()
                .collect(Collectors.toMap(LessonAccount::getId, a -> a, (a, b) -> a));

        Set<Long> remindedStudents = new HashSet<>();
        Set<Long> readStudents = new HashSet<>();
        // 同一 (学员, 课程) 以最早一次提醒作为转化观察起点
        Map<String, LocalDateTime> reminderStart = new HashMap<>();
        for (Notification n : notifications) {
            LessonAccount account = accountMap.get(n.getRelatedId());
            if (account == null || account.getStudentId() == null || account.getCourseId() == null) {
                continue;
            }
            String key = account.getStudentId() + ":" + account.getCourseId();
            remindedStudents.add(account.getStudentId());
            if (Integer.valueOf(1).equals(n.getIsRead())) {
                readStudents.add(account.getStudentId());
            }
            reminderStart.merge(key, n.getCreateTime(),
                    (oldTime, newTime) -> newTime.isBefore(oldTime) ? newTime : oldTime);
        }
        if (remindedStudents.isEmpty()) {
            return conversionResult(windowDays, notifications.size(), 0, 0, 0, BigDecimal.ZERO);
        }

        LocalDateTime earliest = reminderStart.values().stream()
                .min(LocalDateTime::compareTo).orElse(from);
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .in(PaymentRecord::getStudentId, remindedStudents)
                        .ge(PaymentRecord::getPayTime, earliest)
                        .le(PaymentRecord::getPayTime, now)
                        // 续费转化只认有效缴费：status=2 已作废缴费不能算作转化实收
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));

        Map<String, List<PaymentRecord>> paymentByPair = payments.stream()
                .collect(Collectors.groupingBy(p -> p.getStudentId() + ":" + p.getCourseId()));
        // 分母按学员去重，分子也按学员去重：一名学员续两门课只能算转化 1 人，否则转化率会超 100%
        java.util.Set<Long> convertedStudents = new java.util.HashSet<>();
        BigDecimal convertedAmount = BigDecimal.ZERO;
        for (Map.Entry<String, LocalDateTime> entry : reminderStart.entrySet()) {
            LocalDateTime start = entry.getValue();
            LocalDateTime end = start.plusDays(windowDays);
            List<PaymentRecord> pairPayments = paymentByPair.getOrDefault(entry.getKey(), List.of());
            BigDecimal amount = BigDecimal.ZERO;
            boolean hit = false;
            for (PaymentRecord p : pairPayments) {
                LocalDateTime payTime = p.getPayTime();
                if (payTime != null && !payTime.isBefore(start) && !payTime.isAfter(end)) {
                    hit = true;
                    amount = amount.add(nz(p.getAmount()));
                }
            }
            if (hit) {
                int sep = entry.getKey().indexOf(':');
                if (sep > 0) {
                    convertedStudents.add(Long.valueOf(entry.getKey().substring(0, sep)));
                }
                convertedAmount = convertedAmount.add(amount);
            }
        }
        return conversionResult(windowDays, notifications.size(), remindedStudents.size(),
                readStudents.size(), convertedStudents.size(), convertedAmount.setScale(2, RoundingMode.HALF_UP));
    }

    private Map<String, Object> conversionResult(int days, int reminderCount, int remindedStudents,
                                                 int readStudents, int converted, BigDecimal amount) {
        BigDecimal rate = remindedStudents > 0
                ? BigDecimal.valueOf(converted).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(remindedStudents), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("windowDays", days);
        result.put("reminderCount", reminderCount);
        result.put("remindedStudents", remindedStudents);
        result.put("readStudents", readStudents);
        result.put("convertedStudents", converted);
        result.put("conversionRate", rate);
        result.put("convertedAmount", amount);
        return result;
    }

    // ==================== 流式导出 ====================

    @Override
    // V53：导出涉及多批查询、Excel 构建与响应流写出，不应包在一个数据库事务里占用连接；
    // 审计日志在导出成功后独立写入（操作日志服务自身非只读）。
    public void exportReconciliation(HttpServletResponse response, String month) throws IOException {
        if (month == null || month.isBlank()) {
            throw new BusinessException(400, "month 不能为空，格式 yyyy-MM");
        }
        YearMonth ym;
        try {
            ym = YearMonth.parse(month, DateTimeFormatter.ofPattern("yyyy-MM"));
        } catch (DateTimeParseException e) {
            throw new BusinessException(400, "month 格式不正确，应为 yyyy-MM");
        }
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        LocalDateTime startTime = start.atStartOfDay();
        LocalDateTime endTime = end.plusDays(1).atStartOfDay();

        Long paymentTotal = paymentRecordMapper.selectCount(new LambdaQueryWrapper<PaymentRecord>()
                .ge(PaymentRecord::getPayTime, startTime)
                .lt(PaymentRecord::getPayTime, endTime)
                .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        Long refundTotal = refundRecordMapper.selectCount(approvedRefundWrapper(start, end));
        long total = (paymentTotal != null ? paymentTotal : 0) + (refundTotal != null ? refundTotal : 0);
        if (total > MAX_EXPORT_ROWS) {
            throw new BusinessException(400, "单月对账数据超过 50000 行，请缩小范围或联系管理员");
        }

        Path tempFile = Files.createTempFile("reconciliation-", ".xlsx");
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        int[] rowIndex = {1};
        try {
            Sheet sheet = wb.createSheet("财务对账");
            String[] headers = {"收据/单号", "类型", "学员姓名", "课程名称",
                    "原价", "优惠金额", "实收/实退净额", "支付方式", "发生时间"};
            Row headerRow = sheet.createRow(0);
            CellStyle headerStyle = headerStyle(wb);
            for (int i = 0; i < headers.length; i++) {
                headerRow.createCell(i).setCellValue(headers[i]);
                headerRow.getCell(i).setCellStyle(headerStyle);
            }
            writePaymentRows(sheet, rowIndex, startTime, endTime);
            writeRefundRows(sheet, rowIndex, start, end);
            try (OutputStream os = Files.newOutputStream(tempFile)) {
                wb.write(os);
            }
        } catch (IOException | RuntimeException e) {
            // 构建失败也要清理临时文件，避免 /tmp 泄漏
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // 删除失败不影响原始异常
            }
            throw e;
        } finally {
            wb.dispose();
        }

        try {
            String filename = URLEncoder.encode("财务对账单-" + month + ".xlsx", StandardCharsets.UTF_8);
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("Content-Disposition",
                    "attachment; filename=\"reconciliation.xlsx\"; filename*=UTF-8''" + filename);
            response.setContentLengthLong(Files.size(tempFile));
            try (InputStream is = Files.newInputStream(tempFile)) {
                is.transferTo(response.getOutputStream());
                response.getOutputStream().flush();
            }
            try {
                operationLogService.log("财务对账", "导出月度对账单（month=" + month + "，行数=" + (rowIndex[0] - 1) + "）");
            } catch (Exception e) {
                log.warn("操作日志记录失败: {}", e.getMessage());
            }
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private void writePaymentRows(Sheet sheet, int[] rowIndex, LocalDateTime start, LocalDateTime end) {
        CellStyle moneyStyle = numberStyle(sheet.getWorkbook(), "0.00");
        long lastId = 0;
        while (true) {
            List<PaymentRecord> batch = paymentRecordMapper.selectList(
                    new LambdaQueryWrapper<PaymentRecord>()
                            .ge(PaymentRecord::getPayTime, start)
                            .lt(PaymentRecord::getPayTime, end)
                            // 已作废（status=2）的缴费不能作为实收出现在对账单里
                            .and(com.pzhu.eduadmin.common.QueryConditions.validPayment())
                            .gt(PaymentRecord::getId, lastId)
                            .orderByAsc(PaymentRecord::getId)
                            .last("LIMIT " + BATCH_SIZE));
            if (batch.isEmpty()) {
                return;
            }
            Map<Long, String> studentNames = studentNames(batch.stream()
                    .map(PaymentRecord::getStudentId).collect(Collectors.toSet()));
            Map<Long, String> courseNames = courseNames(batch.stream()
                    .map(PaymentRecord::getCourseId).filter(Objects::nonNull).collect(Collectors.toSet()));
            for (PaymentRecord p : batch) {
                Row row = sheet.createRow(rowIndex[0]++);
                row.createCell(0).setCellValue(sanitize(p.getReceiptNo() != null ? p.getReceiptNo() : "P" + p.getId()));
                row.createCell(1).setCellValue(sanitize(Integer.valueOf(2).equals(p.getPayCategory()) ? "续费" : "新报"));
                row.createCell(2).setCellValue(sanitize(studentNames.getOrDefault(p.getStudentId(), "")));
                row.createCell(3).setCellValue(sanitize(courseNames.getOrDefault(p.getCourseId(), "")));
                for (int col = 4; col <= 6; col++) {
                    Cell cell = row.createCell(col);
                    double value = col == 4 ? nz(p.getOriginalAmount()).doubleValue()
                            : col == 5 ? nz(p.getDiscountAmount()).doubleValue()
                            : nz(p.getAmount()).doubleValue();
                    cell.setCellValue(value);
                    cell.setCellStyle(moneyStyle);
                }
                row.createCell(7).setCellValue(sanitize(payMethodLabel(p.getPayType())));
                row.createCell(8).setCellValue(sanitize(p.getPayTime() != null ? p.getPayTime().toString() : ""));
                lastId = p.getId();
            }
        }
    }

    private void writeRefundRows(Sheet sheet, int[] rowIndex, LocalDate start, LocalDate end) {
        CellStyle moneyStyle = numberStyle(sheet.getWorkbook(), "0.00");
        long lastId = 0;
        while (true) {
            List<RefundRecord> batch = refundRecordMapper.selectList(
                    approvedRefundWrapper(start, end)
                            .gt(RefundRecord::getId, lastId)
                            .orderByAsc(RefundRecord::getId)
                            .last("LIMIT " + BATCH_SIZE));
            if (batch.isEmpty()) {
                return;
            }
            Map<Long, String> studentNames = studentNames(batch.stream()
                    .map(RefundRecord::getStudentId).collect(Collectors.toSet()));
            Set<Long> enrollmentIds = batch.stream().map(RefundRecord::getEnrollmentId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, Long> enrollmentCourse = new HashMap<>();
            if (!enrollmentIds.isEmpty()) {
                for (Enrollment e : enrollmentMapper.selectBatchIds(enrollmentIds)) {
                    enrollmentCourse.put(e.getId(), e.getCourseId());
                }
            }
            Map<Long, Long> paymentCourse = new HashMap<>();
            Set<Long> paymentIds = batch.stream().map(RefundRecord::getPaymentRecordId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            if (!paymentIds.isEmpty()) {
                for (PaymentRecord p : paymentRecordMapper.selectBatchIds(paymentIds)) {
                    if (p.getCourseId() != null) {
                        paymentCourse.put(p.getId(), p.getCourseId());
                    }
                }
            }
            Set<Long> courseIdSet = new HashSet<>();
            enrollmentCourse.values().stream().filter(Objects::nonNull).forEach(courseIdSet::add);
            courseIdSet.addAll(paymentCourse.values());
            Map<Long, String> courseNames = courseNames(courseIdSet);
            for (RefundRecord r : batch) {
                Row row = sheet.createRow(rowIndex[0]++);
                row.createCell(0).setCellValue(sanitize("REFUND-" + r.getId()));
                row.createCell(1).setCellValue(sanitize("退费冲抵"));
                row.createCell(2).setCellValue(sanitize(studentNames.getOrDefault(r.getStudentId(), "")));
                Long courseId = r.getEnrollmentId() != null ? enrollmentCourse.get(r.getEnrollmentId()) : null;
                if (courseId == null && r.getPaymentRecordId() != null) {
                    courseId = paymentCourse.get(r.getPaymentRecordId());
                }
                row.createCell(3).setCellValue(sanitize(courseId != null ? courseNames.getOrDefault(courseId, "") : ""));
                for (int col = 4; col <= 6; col++) {
                    Cell cell = row.createCell(col);
                    cell.setCellValue(col == 6 ? nz(r.getAmount()).negate().doubleValue() : 0);
                    cell.setCellStyle(moneyStyle);
                }
                row.createCell(7).setCellValue(sanitize("退费"));
                LocalDateTime time = effectiveAuditTime(r);
                row.createCell(8).setCellValue(sanitize(time != null ? time.toString() : ""));
                lastId = r.getId();
            }
        }
    }

    private Map<Long, String> studentNames(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return studentMapper.selectNamesByIdsIncludeDeleted(ids).stream()
                .collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(),
                        m -> (String) m.get("name"), (a, b) -> a));
    }

    private Map<Long, String> courseNames(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return courseMapper.selectNamesByIdsIncludeDeleted(ids).stream()
                .collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(),
                        m -> (String) m.get("name"), (a, b) -> a));
    }

    private CellStyle headerStyle(SXSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    /** 金额列统一 0.00 两位小数，避免 Excel 显示 2400 或浮点尾差 */
    private CellStyle numberStyle(Workbook wb, String pattern) {
        CellStyle style = wb.createCellStyle();
        style.setDataFormat(wb.createDataFormat().getFormat(pattern));
        return style;
    }

    // ==================== 口径与解析工具 ====================

    /**
     * 已通过退费 + 收付实现制期间筛选：
     * audit_time 优先；为空回退 update_time，再回退 create_time。
     */
    private LambdaQueryWrapper<RefundRecord> approvedRefundWrapper(LocalDate start, LocalDate end) {
        LocalDateTime rangeStart = start.atStartOfDay();
        LocalDateTime rangeEnd = end.plusDays(1).atStartOfDay();
        return new LambdaQueryWrapper<RefundRecord>()
                .eq(RefundRecord::getStatus, 2)
                .and(w -> w
                        .and(a -> a.ge(RefundRecord::getAuditTime, rangeStart)
                                .lt(RefundRecord::getAuditTime, rangeEnd))
                        .or(b -> b.isNull(RefundRecord::getAuditTime)
                                .and(c -> c.ge(RefundRecord::getUpdateTime, rangeStart)
                                        .lt(RefundRecord::getUpdateTime, rangeEnd)
                                        .or(d -> d.isNull(RefundRecord::getUpdateTime)
                                                .ge(RefundRecord::getCreateTime, rangeStart)
                                                .lt(RefundRecord::getCreateTime, rangeEnd)))));
    }

    private LocalDateTime effectiveAuditTime(RefundRecord record) {
        if (record.getAuditTime() != null) {
            return record.getAuditTime();
        }
        if (record.getUpdateTime() != null) {
            return record.getUpdateTime();
        }
        return record.getCreateTime();
    }

    private String resolveMode(String mode, String date) {
        if ("daily".equals(mode) || "monthly".equals(mode)) {
            return mode;
        }
        if (date != null && date.length() == 10) {
            return "daily";
        }
        return "monthly";
    }

    private LocalDate parseAnchor(String mode, String date) {
        if (date == null || date.isBlank()) {
            return LocalDate.now();
        }
        if ("daily".equals(mode)) {
            return parseDate(date, "date");
        }
        try {
            YearMonth ym = YearMonth.parse(date, DateTimeFormatter.ofPattern("yyyy-MM"));
            return ym.atDay(1);
        } catch (DateTimeParseException e) {
            throw new BusinessException(400, "date 格式不正确，月度应为 yyyy-MM");
        }
    }

    private LocalDate parseDate(String value, String paramName) {
        try {
            return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException e) {
            throw new BusinessException(400, paramName + " 日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    private BigDecimal nz(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private String payMethodLabel(Integer payType) {
        int type = payType != null ? payType : 0;
        return type == 1 ? "现金" : type == 2 ? "模拟支付" : type == 3 ? "其他" : "未知";
    }

    /**
     * INC-83-bis：一次性取出「学员+课程 → 最近一笔有效缴费的实付单价」快照。
     * 按缴费时间升序遍历、后写覆盖前写，Map 中留下的即为最新一笔；
     * 缺快照的老数据不进入结果，由调用方回落课程挂牌价。
     */
    private Map<String, BigDecimal> loadPaymentUnitPriceSnapshots(Set<Long> studentIds) {
        Map<String, BigDecimal> map = new HashMap<>();
        if (studentIds == null || studentIds.isEmpty() || paymentRecordMapper == null) {
            return map;
        }
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .in(PaymentRecord::getStudentId, studentIds)
                        .isNotNull(PaymentRecord::getUnitPrice)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment())
                        .orderByAsc(PaymentRecord::getPayTime)
                        .orderByAsc(PaymentRecord::getId));
        for (PaymentRecord p : payments) {
            if (p.getStudentId() == null || p.getCourseId() == null
                    || p.getUnitPrice() == null || p.getUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            map.put(p.getStudentId() + ":" + p.getCourseId(), p.getUnitPrice());
        }
        return map;
    }
}
