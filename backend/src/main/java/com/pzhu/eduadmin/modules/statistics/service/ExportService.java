package com.pzhu.eduadmin.modules.statistics.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import static com.pzhu.eduadmin.common.excel.ExcelCellSanitizer.sanitize;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.course.service.CourseService;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.risk.dto.RiskStudentVO;
import com.pzhu.eduadmin.modules.risk.service.RiskWarningService;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.service.StudentService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExportService {

    private final PaymentRecordMapper paymentRecordMapper;
    private final LessonFlowMapper lessonFlowMapper;
    private final TeacherSalaryMapper teacherSalaryMapper;
    private final RiskWarningService riskWarningService;

    // 新增导出复用已有列表 Service 的只读查询，避免重复实现筛选/名称回填逻辑
    private final StudentService studentService;
    private final ScheduleService scheduleService;
    private final FinanceService financeService;
    private final CourseService courseService;

    private final StudentMapper studentMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ExamSignupMapper examSignupMapper;
    private final ExamLevelMapper examLevelMapper;

    /**
     * 单次导出上限。
     *
     * <p>INC-95：此前这里是 100_000，而 {@link #assertExportRows} 用 50000 拒绝，两个数字互相矛盾——
     * 实际行为是「先按 10 万行把数据全拉进内存，再被 5 万行的闸门拒绝」，既白拉一遍库，
     * 又让走到分页分支的导出静默丢掉上限之后的数据且不告知。统一为同一个常量。</p>
     */
    private static final int EXPORT_MAX_ROWS = 50_000;

    /** 兼容旧调用（单测/历史控制器）：不带关键字与支付方式。 */
    public void exportPayments(HttpServletResponse response, String startDate, String endDate) throws IOException {
        exportPayments(response, startDate, endDate, null, null);
    }

    public void exportPayments(HttpServletResponse response, String startDate, String endDate,
                               String keyword, Integer payType) throws IOException {
        startDate = blankToNull(startDate);
        endDate = blankToNull(endDate);
        validateDateFormat(startDate, "startDate");
        validateDateFormat(endDate, "endDate");
        LambdaQueryWrapper<PaymentRecord> qw = new LambdaQueryWrapper<PaymentRecord>()
                .ge(startDate != null, PaymentRecord::getPayTime, startDate != null ? startDate + " 00:00:00" : null)
                .lt(endDate != null, PaymentRecord::getPayTime, endDate != null ? java.time.LocalDate.parse(endDate).plusDays(1) + " 00:00:00" : null)
                .eq(payType != null, PaymentRecord::getPayType, payType)
                .and(com.pzhu.eduadmin.common.QueryConditions.validPayment())
                .orderByDesc(PaymentRecord::getPayTime);
        if (keyword != null && !keyword.isBlank()) {
            List<Long> ids = studentMapper.selectIdsByNameLikeIncludeDeleted(keyword.trim()).stream()
                    .map(m -> ((Number) m.get("id")).longValue()).toList();
            if (ids.isEmpty()) {
                qw.eq(PaymentRecord::getStudentId, -1L);
            } else {
                qw.in(PaymentRecord::getStudentId, ids);
            }
        }
        List<PaymentRecord> records = paymentRecordMapper.selectList(qw);
        assertExportRows(records.size(), "收费台账");
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        try {
            Sheet sheet = wb.createSheet("收费台账");
            String[] headers = {"ID", "报名ID", "学员ID", "课程ID", "课时数", "金额", "支付方式", "缴费时间", "备注", "状态", "作废时间", "作废原因"};
            Row headerRow = sheet.createRow(0);
            CellStyle headerStyle = headerStyle(wb);
            CellStyle countStyle = numberStyle(wb, "0.##");
            CellStyle moneyStyle = numberStyle(wb, "0.00");
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }
            for (int i = 0; i < records.size(); i++) {
                PaymentRecord r = records.get(i);
                Row row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(r.getId() != null ? r.getId() : 0L);
                row.createCell(1).setCellValue(r.getEnrollmentId() != null ? r.getEnrollmentId() : 0L);
                row.createCell(2).setCellValue(r.getStudentId() != null ? r.getStudentId() : 0L);
                row.createCell(3).setCellValue(r.getCourseId() != null ? r.getCourseId() : 0L);
                Cell lessonCell = row.createCell(4);
                lessonCell.setCellValue(r.getLessonCount() != null ? r.getLessonCount().doubleValue() : 0);
                lessonCell.setCellStyle(countStyle);
                Cell amountCell = row.createCell(5);
                amountCell.setCellValue(r.getAmount() != null ? r.getAmount().doubleValue() : 0);
                amountCell.setCellStyle(moneyStyle);
                // 防止 payType 为 null 时自动拆箱 NPE
                Integer pt = r.getPayType();
                row.createCell(6).setCellValue(sanitize(pt != null && pt == 1 ? "现金" : pt != null && pt == 2 ? "模拟支付" : "其他"));
                row.createCell(7).setCellValue(sanitize(r.getPayTime() != null ? r.getPayTime().toString() : ""));
                row.createCell(8).setCellValue(sanitize(r.getRemark() != null ? r.getRemark() : ""));
                row.createCell(9).setCellValue(sanitize(Integer.valueOf(2).equals(r.getStatus()) ? "已作废" : "正常"));
                row.createCell(10).setCellValue(sanitize(r.getVoidTime() != null ? r.getVoidTime().toString() : ""));
                row.createCell(11).setCellValue(sanitize(r.getVoidReason() != null ? r.getVoidReason() : ""));
            }
            wb.write(buf);
        } finally {
            wb.dispose();
        }
        flushWorkbook(response, buf.toByteArray(), "收费台账.xlsx");
    }

    public void exportLessonFlows(HttpServletResponse response, String startDate, String endDate) throws IOException {
        startDate = blankToNull(startDate);
        endDate = blankToNull(endDate);
        validateDateFormat(startDate, "startDate");
        validateDateFormat(endDate, "endDate");
        List<LessonFlow> records = lessonFlowMapper.selectList(
                new LambdaQueryWrapper<LessonFlow>()
                        .ge(startDate != null, LessonFlow::getCreateTime, startDate != null ? startDate + " 00:00:00" : null)
                        .lt(endDate != null, LessonFlow::getCreateTime, endDate != null ? java.time.LocalDate.parse(endDate).plusDays(1) + " 00:00:00" : null)
                        .orderByDesc(LessonFlow::getCreateTime));
        assertExportRows(records.size(), "课时流水");

        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        try {
            Sheet sheet = wb.createSheet("课时消耗");
            String[] headers = {"ID", "学员ID", "来源类型", "变动课时", "变动前", "变动后", "备注", "时间"};
            Row headerRow = sheet.createRow(0);
            CellStyle hs = headerStyle(wb);
            CellStyle countStyle = numberStyle(wb, "0.##");
            for (int i = 0; i < headers.length; i++) { Cell c = headerRow.createCell(i); c.setCellValue(headers[i]); c.setCellStyle(hs); }

            String[] sourceTypes = {"", "充值", "消费", "回冲", "退费", "人工调整"};
            for (int i = 0; i < records.size(); i++) {
                LessonFlow r = records.get(i);
                Row row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(r.getId() != null ? r.getId() : 0L);
                row.createCell(1).setCellValue(r.getStudentId() != null ? r.getStudentId() : 0L);
                int st = r.getSourceType() != null ? r.getSourceType() : 0;
                row.createCell(2).setCellValue(sanitize(st >= 1 && st <= 5 ? sourceTypes[st] : "其他"));
                for (int col = 3; col <= 5; col++) {
                    Cell cell = row.createCell(col);
                    double value = col == 3
                            ? (r.getChangeAmount() != null ? r.getChangeAmount().doubleValue() : 0)
                            : col == 4
                            ? (r.getBeforeBalance() != null ? r.getBeforeBalance().doubleValue() : 0)
                            : (r.getAfterBalance() != null ? r.getAfterBalance().doubleValue() : 0);
                    cell.setCellValue(value);
                    cell.setCellStyle(countStyle);
                }
                row.createCell(6).setCellValue(sanitize(r.getRemark() != null ? r.getRemark() : ""));
                row.createCell(7).setCellValue(sanitize(r.getCreateTime() != null ? r.getCreateTime().toString() : ""));
            }
            wb.write(buf);
        } finally {
            wb.dispose();
        }
        flushWorkbook(response, buf.toByteArray(), "课时消耗报表.xlsx");
    }

    public void exportSalaries(HttpServletResponse response, String month) throws IOException {
        if (month != null && !month.isBlank()) {
            try {
                java.time.YearMonth.parse(month, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
            } catch (java.time.format.DateTimeParseException e) {
                throw new com.pzhu.eduadmin.common.BusinessException(400, "month 日期格式不正确，应为 yyyy-MM");
            }
        }
        // 空白 month 视为"全部月份"，避免查询条件变成 salary_month='' 导出空表
        boolean hasMonth = month != null && !month.isBlank();
        List<TeacherSalary> records = teacherSalaryMapper.selectList(
                new LambdaQueryWrapper<TeacherSalary>()
                        .eq(hasMonth, TeacherSalary::getSalaryMonth, month)
                        .orderByDesc(TeacherSalary::getSalaryMonth));
        assertExportRows(records.size(), "薪资结算");

        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        try {
            Sheet sheet = wb.createSheet("薪资结算");
            // 补充"代课金额"列，否则 基础工资+奖金≠应发工资，薪资单无法对账
            String[] headers = {"ID", "教师ID", "月份", "主讲课时", "代课课时", "基础工资", "代课金额", "奖金", "应发工资", "状态", "核算时间"};
            Row headerRow = sheet.createRow(0);
            CellStyle hs = headerStyle(wb);
            CellStyle countStyle = numberStyle(wb, "0.##");
            CellStyle moneyStyle = numberStyle(wb, "0.00");
            for (int i = 0; i < headers.length; i++) { Cell c = headerRow.createCell(i); c.setCellValue(headers[i]); c.setCellStyle(hs); }

            // status=3 为"已发放"，原数组该位置为空导致已发放薪资导出为空白单元格
            String[] statusLabels = {"", "待确认", "已确认", "已发放", "已撤销"};
            for (int i = 0; i < records.size(); i++) {
                TeacherSalary r = records.get(i);
                Row row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(r.getId());
                row.createCell(1).setCellValue(r.getTeacherId());
                row.createCell(2).setCellValue(sanitize(r.getSalaryMonth()));
                Cell mainCountCell = row.createCell(3);
                mainCountCell.setCellValue(r.getLessonCount() != null ? r.getLessonCount().doubleValue() : 0);
                mainCountCell.setCellStyle(countStyle);
                Cell subCountCell = row.createCell(4);
                subCountCell.setCellValue(r.getSubstituteCount() != null ? r.getSubstituteCount().doubleValue() : 0);
                subCountCell.setCellStyle(countStyle);
                Cell baseCell = row.createCell(5);
                baseCell.setCellValue(r.getBaseAmount() != null ? r.getBaseAmount().doubleValue() : 0);
                baseCell.setCellStyle(moneyStyle);
                Cell subAmountCell = row.createCell(6);
                subAmountCell.setCellValue(r.getSubstituteAmount() != null ? r.getSubstituteAmount().doubleValue() : 0);
                subAmountCell.setCellStyle(moneyStyle);
                Cell bonusCell = row.createCell(7);
                bonusCell.setCellValue(r.getBonusAmount() != null ? r.getBonusAmount().doubleValue() : 0);
                bonusCell.setCellStyle(moneyStyle);
                Cell totalCell = row.createCell(8);
                totalCell.setCellValue(r.getTotalAmount() != null ? r.getTotalAmount().doubleValue() : 0);
                totalCell.setCellStyle(moneyStyle);
                int st = r.getStatus() != null ? r.getStatus() : 0;
                row.createCell(9).setCellValue(sanitize(st >= 1 && st <= 4 ? statusLabels[st] : ""));
                row.createCell(10).setCellValue(sanitize(r.getCalcSnapshotTime() != null ? r.getCalcSnapshotTime().toString() : ""));
            }
            wb.write(buf);
        } finally {
            wb.dispose();
        }
        flushWorkbook(response, buf.toByteArray(), "薪资结算单.xlsx");
    }

    public void exportRiskStudents(HttpServletResponse response, String level,
                                   Long classId, Long courseId) throws IOException {
        List<RiskStudentVO> records = riskWarningService.listRiskWarnings(level, classId, courseId, null, null);
        assertExportRows(records.size(), "流失预警名单");
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        try {
            Sheet sheet = wb.createSheet("流失预警名单");
            String[] headers = {"学员ID", "学员姓名", "班级", "课程", "风险分", "风险档位",
                    "最近到课", "28天缺勤/考勤", "缺勤率", "剩余课时", "总课时", "到期日",
                    "建议动作", "跟进状态"};
            Row headerRow = sheet.createRow(0);
            CellStyle hs = headerStyle(wb);
            for (int i = 0; i < headers.length; i++) {
                Cell c = headerRow.createCell(i);
                c.setCellValue(headers[i]);
                c.setCellStyle(hs);
            }
            CellStyle countStyle = numberStyle(wb, "0.##");
            CellStyle rateStyle = numberStyle(wb, "0.##");
            String[] levels = {"", "低风险", "中风险", "高风险"};
            String[] followStates = {"待跟进", "已跟进", "暂不跟进"};
            for (int i = 0; i < records.size(); i++) {
                RiskStudentVO r = records.get(i);
                Row row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(r.getStudentId() != null ? r.getStudentId() : 0L);
                row.createCell(1).setCellValue(sanitize(r.getStudentName() != null ? r.getStudentName() : ""));
                row.createCell(2).setCellValue(sanitize(r.getClassName() != null ? r.getClassName() : ""));
                row.createCell(3).setCellValue(sanitize(r.getCourseName() != null ? r.getCourseName() : ""));
                row.createCell(4).setCellValue(r.getRiskScore() != null ? r.getRiskScore() : 0);
                String lv = r.getRiskLevel();
                row.createCell(5).setCellValue(sanitize("HIGH".equals(lv) ? levels[3]
                        : "MEDIUM".equals(lv) ? levels[2] : "LOW".equals(lv) ? levels[1] : ""));
                row.createCell(6).setCellValue(sanitize(r.getLastAttendDate() != null ? r.getLastAttendDate().toString() : ""));
                row.createCell(7).setCellValue(sanitize((r.getAbsentCount28d() != null ? r.getAbsentCount28d() : 0)
                        + "/" + (r.getScheduledCount28d() != null ? r.getScheduledCount28d() : 0)));
                Cell rateCell = row.createCell(8);
                rateCell.setCellValue(r.getAbsenceRate28d() != null ? r.getAbsenceRate28d() : 0.0);
                rateCell.setCellStyle(rateStyle);
                Cell remainCell = row.createCell(9);
                remainCell.setCellValue(r.getRemainingLessons() != null ? r.getRemainingLessons().doubleValue() : 0);
                remainCell.setCellStyle(countStyle);
                Cell totalLessonCell = row.createCell(10);
                totalLessonCell.setCellValue(r.getTotalLessons() != null ? r.getTotalLessons().doubleValue() : 0);
                totalLessonCell.setCellStyle(countStyle);
                row.createCell(11).setCellValue(sanitize(r.getExpireDate() != null ? r.getExpireDate().toString() : ""));
                row.createCell(12).setCellValue(sanitize(r.getSuggestedAction() != null ? r.getSuggestedAction() : ""));
                Integer fs = r.getFollowUpStatus();
                row.createCell(13).setCellValue(sanitize(fs != null && fs >= 1 && fs <= 2 ? followStates[fs] : followStates[0]));
            }
            wb.write(buf);
        } finally {
            wb.dispose();
        }
        flushWorkbook(response, buf.toByteArray(), "流失预警名单.xlsx");
    }

    // ==================== P1 导出：学员 / 排课 / 报名 / 退费 / 考级 ====================

    /** 学员列表导出：支持关键字/状态/班级/教师筛选，列含剩余课时、欠费、最近上课、合同状态 */
    public void exportStudents(HttpServletResponse response, String keyword, Integer status,
                               Long classId, Long teacherId) throws IOException {
        // 复用列表 Service 的筛选与统计回填（剩余课时/欠费/最近上课/合同状态），避免两套口径
        var studentPage = studentService.pageStudents(1, EXPORT_MAX_ROWS, keyword,
                status, classId, teacherId, null, null);
        // INC-95：原先直接取第 1 页硬上限条数就导出，命中上限时静默少导一批数据且不告知，
        // 用户以为拿到全量台账。改为与 assertExportRows 同口径——超限直接 400 提示缩小范围。
        assertExportRows((int) studentPage.getTotal(), "学员名单");
        List<Student> records = studentPage.getRecords();
        List<Column<Student>> columns = List.of(
                col("学号", null, Student::getId),
                col("姓名", null, Student::getName),
                col("性别", null, s -> genderLabel(s.getGender())),
                col("学校", null, Student::getSchool),
                col("联系电话", null, Student::getContactPhone),
                col("状态", null, s -> studentStatusLabel(s.getStatus())),
                col("剩余课时", "0.##", Student::getRemainingLessons),
                col("欠课时", "0.##", Student::getArrears),
                col("最近上课", null, Student::getLastLessonDate),
                col("合同状态", null, s -> contractStatusLabel(s.getContractStatus()))
        );
        writeSheet(response, "学员列表", "学员列表.xlsx", columns, records);
    }

    /** 排课列表导出：支持日期区间/教师/班级/状态/关键字筛选 */
    public void exportSchedules(HttpServletResponse response, String dateFrom, String dateTo,
                                Long teacherId, Long classId, Integer status, String keyword) throws IOException {
        LocalDate from = parseDate(dateFrom, "dateFrom");
        LocalDate to = parseDate(dateTo, "dateTo");
        // 复用列表查询（含教师/班级/教室/课程名回填与关键字 OR 匹配）
        var lessonPage = scheduleService.pageScheduleLessons(1, EXPORT_MAX_ROWS,
                keyword, null, null, null, classId, teacherId, null, status, from, to);
        // INC-95：命中分页上限时不再静默少导，与 assertExportRows 同口径直接 400
        assertExportRows((int) lessonPage.getTotal(), "课表明细");
        List<ScheduleLesson> records = lessonPage.getRecords();
        List<Column<ScheduleLesson>> columns = List.of(
                col("日期", null, l -> l.getLessonDate() != null ? l.getLessonDate().toString() : ""),
                col("时间", null, ExportService::timeRange),
                col("课程", null, ScheduleLesson::getCourseName),
                col("班级", null, ScheduleLesson::getClassName),
                col("教师", null, ScheduleLesson::getTeacherName),
                col("教室", null, ScheduleLesson::getClassroomName),
                col("状态", null, l -> lessonStatusLabel(l.getStatus()))
        );
        writeSheet(response, "排课列表", "排课列表.xlsx", columns, records);
    }

    /** 班级列表导出：支持关键字/课程/教师/状态筛选，列含班型与容量 */
    public void exportClasses(HttpServletResponse response, String keyword, Long courseId,
                              Long teacherId, Integer status) throws IOException {
        var classPage = courseService.pageClassGroups(1, EXPORT_MAX_ROWS,
                keyword, courseId, teacherId, status);
        assertExportRows((int) classPage.getTotal(), "班级名单");
        List<ClassGroup> records = classPage.getRecords();
        List<Column<ClassGroup>> columns = List.of(
                col("班级", null, ClassGroup::getClassName),
                col("课程", null, ClassGroup::getCourseName),
                col("教师", null, ClassGroup::getTeacherName),
                col("类型", null, c -> classTypeLabel(c.getClassType())),
                col("上限", null, ClassGroup::getMaxStudentCount),
                col("开班日期", null, c -> c.getStartDate() != null ? c.getStartDate().toString() : ""),
                col("状态", null, c -> classStatusLabel(c.getStatus()))
        );
        writeSheet(response, "班级列表", "班级列表.xlsx", columns, records);
    }

    /** 报名列表导出：支持状态/关键字筛选，列含报名时间与金额 */
    /** 兼容旧调用（单测/历史控制器）：不带课程/班级/日期筛选。 */
    public void exportEnrollments(HttpServletResponse response, Integer status, String keyword) throws IOException {
        exportEnrollments(response, status, keyword, null, null, null, null);
    }

    public void exportEnrollments(HttpServletResponse response, Integer status, String keyword,
                                  Long courseId, Long classId, String dateFrom, String dateTo) throws IOException {
        // INC-94：原先直接把 dateFrom 字符串拼进 ge()，只对 dateTo 调 LocalDate.parse()，
        // 传 `2026-13-45` / `abc` 这类值会抛 DateTimeParseException 冒到全局兜底变成 500，
        // 而不是像其余导出那样返回 400 参数错误。改走统一的 parseDate 校验。
        LocalDate from = parseExportDate(dateFrom, "dateFrom");
        LocalDate to = parseExportDate(dateTo, "dateTo");
        LambdaQueryWrapper<Enrollment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(status != null, Enrollment::getStatus, status);
        wrapper.eq(courseId != null, Enrollment::getCourseId, courseId);
        wrapper.eq(classId != null, Enrollment::getClassId, classId);
        if (from != null) {
            wrapper.ge(Enrollment::getCreateTime, from.atStartOfDay());
        }
        if (to != null) {
            wrapper.lt(Enrollment::getCreateTime, to.plusDays(1).atStartOfDay());
        }
        applyEnrollmentKeyword(wrapper, keyword);
        wrapper.orderByDesc(Enrollment::getCreateTime);
        List<Enrollment> records = enrollmentMapper.selectList(wrapper);
        assertExportRows(records.size(), "报名台账");
        enrichEnrollmentNames(records);
        Map<Long, BigDecimal> amounts = buildEnrollmentAmounts(records);

        List<EnrollmentRow> rows = new ArrayList<>(records.size());
        for (Enrollment e : records) {
            rows.add(new EnrollmentRow(e, amounts.getOrDefault(e.getId(), BigDecimal.ZERO)));
        }
        List<Column<EnrollmentRow>> columns = List.of(
                col("学员", null, r -> r.enrollment().getStudentName()),
                col("课程", null, r -> r.enrollment().getCourseName()),
                col("班级", null, r -> r.enrollment().getClassName()),
                col("报名时间", null, r -> formatDateTime(r.enrollment().getCreateTime())),
                col("状态", null, r -> enrollmentStatusLabel(r.enrollment().getStatus())),
                col("金额", "0.00", EnrollmentRow::amount)
        );
        writeSheet(response, "报名列表", "报名列表.xlsx", columns, rows);
    }

    /** 退费列表导出：支持状态/关键字筛选，列含退费课时与退费金额（两位小数） */
    public void exportRefunds(HttpServletResponse response, Integer status, String keyword) throws IOException {
        exportRefunds(response, status, keyword, null, null);
    }

    public void exportRefunds(HttpServletResponse response, Integer status, String keyword,
                              String startDate, String endDate) throws IOException {
        boolean noDate = (startDate == null || startDate.isBlank()) && (endDate == null || endDate.isBlank());
        var refundPage = noDate
                ? financeService.pageRefundRecords(1, EXPORT_MAX_ROWS, null, null, keyword, status)
                : financeService.pageRefundRecords(1, EXPORT_MAX_ROWS, null, null, keyword, status, startDate, endDate);
        assertExportRows((int) refundPage.getTotal(), "退款台账");
        List<RefundRecord> records = refundPage.getRecords();
        Map<Long, String> courseNames = resolveRefundCourseNames(records);
        List<RefundRow> rows = new ArrayList<>(records.size());
        for (RefundRecord r : records) {
            rows.add(new RefundRow(r, courseNames.getOrDefault(r.getId(), "")));
        }
        List<Column<RefundRow>> columns = List.of(
                col("学员", null, r -> r.refund().getStudentName()),
                col("课程", null, RefundRow::courseName),
                col("申请时间", null, r -> formatDateTime(r.refund().getCreateTime())),
                col("退费课时", "0.##", r -> r.refund().getLessonCount()),
                col("退费金额", "0.00", r -> r.refund().getAmount()),
                col("状态", null, r -> refundStatusLabel(r.refund().getStatus()))
        );
        writeSheet(response, "退费列表", "退费列表.xlsx", columns, rows);
    }

    /** 考级列表导出：支持关键字（学员/考级项目）与状态筛选 */
    public void exportExams(HttpServletResponse response, String keyword, Integer status) throws IOException {
        exportExams(response, keyword, status, null);
    }

    public void exportExams(HttpServletResponse response, String keyword, Integer status, Long examId) throws IOException {
        List<ExamRow> rows = new ArrayList<>();
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        if (!hasKeyword) {
            rows = queryExamRows(status, examId, null);
        } else {
            String kw = keyword.trim();
            List<Long> studentIds = toIdList(studentMapper.selectIdsByNameLikeIncludeDeleted(kw));
            List<Long> examIds = examLevelMapper.selectList(new LambdaQueryWrapper<ExamLevel>()
                            .and(w -> w.like(ExamLevel::getName, kw).or().like(ExamLevel::getLevelName, kw)))
                    .stream().map(ExamLevel::getId).filter(Objects::nonNull).collect(Collectors.toList());
            // 学员与考级项目均无匹配时导出空表（仍输出表头）
            if (!studentIds.isEmpty() || !examIds.isEmpty()) {
                rows = queryExamRows(status, examId, w -> {
                    boolean hasPrevious = false;
                    if (!studentIds.isEmpty()) {
                        w.in(ExamSignup::getStudentId, studentIds);
                        hasPrevious = true;
                    }
                    if (!examIds.isEmpty()) {
                        if (hasPrevious) w.or();
                        w.in(ExamSignup::getExamId, examIds);
                    }
                });
            }
        }
        writeSheet(response, "考级列表", "考级列表.xlsx", examColumns(), rows);
    }

    /** 查询考级报名并回填学员/项目/级别名称，按 id 倒序 */
    private List<ExamRow> queryExamRows(Integer status, Long examId,
                                        java.util.function.Consumer<LambdaQueryWrapper<ExamSignup>> keywordCondition) {
        LambdaQueryWrapper<ExamSignup> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(status != null, ExamSignup::getStatus, status);
        wrapper.eq(examId != null, ExamSignup::getExamId, examId);
        if (keywordCondition != null) {
            wrapper.and(keywordCondition);
        }
        wrapper.orderByDesc(ExamSignup::getId);
        List<ExamSignup> records = examSignupMapper.selectList(wrapper);
        assertExportRows(records.size(), "考级报名");
        if (records.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> studentIds = records.stream().map(ExamSignup::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = loadStudentNames(studentIds);
        Set<Long> examIds = records.stream().map(ExamSignup::getExamId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ExamLevel> levels = examIds.isEmpty() ? Collections.emptyMap()
                : examLevelMapper.selectBatchIds(examIds).stream()
                        .collect(Collectors.toMap(ExamLevel::getId, Function.identity(), (a, b) -> a));
        List<ExamRow> rows = new ArrayList<>(records.size());
        for (ExamSignup signup : records) {
            ExamLevel level = levels.get(signup.getExamId());
            rows.add(new ExamRow(signup,
                    level != null ? nvl(level.getName()) : "",
                    level != null ? nvl(level.getLevelName()) : "",
                    studentNames.getOrDefault(signup.getStudentId(), "")));
        }
        return rows;
    }

    private List<Column<ExamRow>> examColumns() {
        return List.of(
                col("学员", null, ExamRow::studentName),
                col("考级项目", null, ExamRow::examName),
                col("级别", null, ExamRow::levelName),
                col("成绩", "0.##", r -> r.signup().getScore()),
                col("证书状态", null, r -> examStatusLabel(r.signup().getStatus()))
        );
    }

    // ==================== 导出行模型（服务层内部使用） ====================

    private record Column<T>(String header, String numberFormat, Function<T, ?> extractor) {}

    private record EnrollmentRow(Enrollment enrollment, BigDecimal amount) {}

    private record RefundRow(RefundRecord refund, String courseName) {}

    private record ExamRow(ExamSignup signup, String examName, String levelName, String studentName) {}

    private static <T> Column<T> col(String header, String numberFormat, Function<T, ?> extractor) {
        return new Column<>(header, numberFormat, extractor);
    }

    // ==================== 通用写表（表头 + 数据 + 数值格式） ====================

    /**
     * 统一写出 xlsx：表头加粗，金额列 "0.00"、课时列 "0.##"；
     * 即使无数据也先写表头，保证空导出文件可被打开且列语义清晰。
     */
    private <T> void writeSheet(HttpServletResponse response, String sheetName, String filename,
                                List<Column<T>> columns, List<T> records) throws IOException {
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        try {
            Sheet sheet = wb.createSheet(sheetName);
            CellStyle headerStyle = headerStyle(wb);
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < columns.size(); i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(columns.get(i).header());
                cell.setCellStyle(headerStyle);
            }
            Map<String, CellStyle> styleCache = new HashMap<>();
            for (int i = 0; i < records.size(); i++) {
                Row row = sheet.createRow(i + 1);
                T record = records.get(i);
                for (int c = 0; c < columns.size(); c++) {
                    Column<T> column = columns.get(c);
                    writeCell(wb, row.createCell(c), column.numberFormat(),
                            column.extractor().apply(record), styleCache);
                }
            }
            wb.write(buf);
        } finally {
            wb.dispose();
        }
        flushWorkbook(response, buf.toByteArray(), filename);
    }

    private void writeCell(Workbook wb, Cell cell, String numberFormat, Object value,
                           Map<String, CellStyle> styleCache) {
        if (value == null) {
            cell.setCellValue("");
            return;
        }
        if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
            if (numberFormat != null && !numberFormat.isBlank()) {
                cell.setCellStyle(styleCache.computeIfAbsent(numberFormat, f -> numberStyle(wb, f)));
            }
            return;
        }
        cell.setCellValue(sanitize(value.toString()));
    }

    // ==================== 报名/退费/考级导出数据装配 ====================

    private void applyEnrollmentKeyword(LambdaQueryWrapper<Enrollment> wrapper, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return;
        }
        String kw = keyword.trim();
        List<Long> studentIds = toIdList(studentMapper.selectIdsByNameLikeIncludeDeleted(kw));
        List<Long> courseIds = toIdList(courseMapper.selectIdsByNameLikeIncludeDeleted(kw));
        if (studentIds.isEmpty() && courseIds.isEmpty()) {
            wrapper.apply("1 = 0");
            return;
        }
        wrapper.and(w -> {
            boolean hasPrevious = false;
            if (!studentIds.isEmpty()) {
                w.in(Enrollment::getStudentId, studentIds);
                hasPrevious = true;
            }
            if (!courseIds.isEmpty()) {
                if (hasPrevious) w.or();
                w.in(Enrollment::getCourseId, courseIds);
            }
        });
    }

    private void enrichEnrollmentNames(List<Enrollment> records) {
        if (records.isEmpty()) {
            return;
        }
        Set<Long> studentIds = records.stream().map(Enrollment::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> courseIds = records.stream().map(Enrollment::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> classIds = records.stream().map(Enrollment::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = loadStudentNames(studentIds);
        Map<Long, String> courseNames = loadCourseNames(courseIds);
        Map<Long, String> classNames = loadClassNames(classIds);
        for (Enrollment e : records) {
            e.setStudentName(studentNames.getOrDefault(e.getStudentId(), ""));
            e.setCourseName(courseNames.getOrDefault(e.getCourseId(), ""));
            e.setClassName(e.getClassId() != null ? classNames.getOrDefault(e.getClassId(), "") : "");
        }
    }

    /** 报名金额：优先取该报名下已收金额合计；无缴费记录时回退课程标价 */
    private Map<Long, BigDecimal> buildEnrollmentAmounts(List<Enrollment> records) {
        if (records.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> enrollmentIds = records.stream().map(Enrollment::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, BigDecimal> paid = new HashMap<>();
        if (!enrollmentIds.isEmpty()) {
            List<PaymentRecord> payments = paymentRecordMapper.selectList(
                    new LambdaQueryWrapper<PaymentRecord>().in(PaymentRecord::getEnrollmentId, enrollmentIds)
                            .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
            for (PaymentRecord p : payments) {
                if (p.getEnrollmentId() != null && p.getAmount() != null) {
                    paid.merge(p.getEnrollmentId(), p.getAmount(), BigDecimal::add);
                }
            }
        }
        Set<Long> courseIds = records.stream().map(Enrollment::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, BigDecimal> prices = loadCoursePrices(courseIds);
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Enrollment e : records) {
            BigDecimal amount = e.getId() != null ? paid.get(e.getId()) : null;
            if (amount == null) {
                amount = prices.getOrDefault(e.getCourseId(), BigDecimal.ZERO);
            }
            result.put(e.getId(), money(amount));
        }
        return result;
    }

    private Map<Long, String> resolveRefundCourseNames(List<RefundRecord> records) {
        if (records.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> enrollmentIds = records.stream().map(RefundRecord::getEnrollmentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> paymentIds = records.stream().map(RefundRecord::getPaymentRecordId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Long> courseByEnrollment = new HashMap<>();
        if (!enrollmentIds.isEmpty()) {
            for (Enrollment e : enrollmentMapper.selectBatchIds(enrollmentIds)) {
                courseByEnrollment.put(e.getId(), e.getCourseId());
            }
        }
        Map<Long, Long> courseByPayment = new HashMap<>();
        if (!paymentIds.isEmpty()) {
            for (PaymentRecord p : paymentRecordMapper.selectBatchIds(paymentIds)) {
                courseByPayment.put(p.getId(), p.getCourseId());
            }
        }
        Set<Long> courseIds = new HashSet<>();
        courseByEnrollment.values().forEach(id -> { if (id != null) courseIds.add(id); });
        courseByPayment.values().forEach(id -> { if (id != null) courseIds.add(id); });
        Map<Long, String> courseNames = loadCourseNames(courseIds);
        Map<Long, String> result = new HashMap<>();
        for (RefundRecord r : records) {
            Long courseId = r.getEnrollmentId() != null ? courseByEnrollment.get(r.getEnrollmentId()) : null;
            if (courseId == null && r.getPaymentRecordId() != null) {
                courseId = courseByPayment.get(r.getPaymentRecordId());
            }
            result.put(r.getId(), courseId != null ? courseNames.getOrDefault(courseId, "") : "");
        }
        return result;
    }

    // ==================== 名称/价格批量加载 ====================

    private Map<Long, String> loadStudentNames(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return studentMapper.selectNamesByIdsIncludeDeleted(ids).stream()
                .collect(Collectors.toMap(r -> ((Number) r.get("id")).longValue(),
                        r -> r.get("name") != null ? r.get("name").toString() : "", (a, b) -> a));
    }

    private Map<Long, String> loadCourseNames(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return courseMapper.selectNamesByIdsIncludeDeleted(ids).stream()
                .collect(Collectors.toMap(r -> ((Number) r.get("id")).longValue(),
                        r -> r.get("name") != null ? r.get("name").toString() : "", (a, b) -> a));
    }

    private Map<Long, String> loadClassNames(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return classGroupMapper.selectClassNamesByIdsIncludeDeleted(ids).stream()
                .collect(Collectors.toMap(r -> ((Number) r.get("id")).longValue(),
                        r -> r.get("class_name") != null ? r.get("class_name").toString() : "", (a, b) -> a));
    }

    private Map<Long, BigDecimal> loadCoursePrices(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Course course : courseMapper.selectBatchIds(ids)) {
            if (course.getId() != null) {
                result.put(course.getId(), course.getPrice() != null ? course.getPrice() : BigDecimal.ZERO);
            }
        }
        return result;
    }

    private List<Long> toIdList(List<Map<String, Object>> rows) {
        List<Long> ids = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Object id = row.get("id");
            if (id instanceof Number number) {
                ids.add(number.longValue());
            } else if (id != null) {
                ids.add(Long.valueOf(id.toString()));
            }
        }
        return ids;
    }

    // ==================== 展示文案与格式化 ====================

    private static String genderLabel(Integer gender) {
        if (gender == null) return "";
        return switch (gender) {
            case 1 -> "男";
            case 2 -> "女";
            default -> "";
        };
    }

    private static String studentStatusLabel(Integer status) {
        if (status == null) return "";
        return switch (status) {
            case 1 -> "在读";
            case 2 -> "停课";
            case 4 -> "已退班";
            default -> "";
        };
    }

    private static String contractStatusLabel(String status) {
        if (status == null) return "无合同";
        return switch (status) {
            case "PENDING" -> "待签署";
            case "SIGNED" -> "已签署";
            case "TERMINATED" -> "已终止";
            default -> "无合同";
        };
    }

    private static String classTypeLabel(Integer classType) {
        if (classType == null) return "";
        return switch (classType) {
            case 1 -> "1对1";
            case 2 -> "小班";
            case 3 -> "大班";
            default -> "";
        };
    }

    private static String classStatusLabel(Integer status) {
        if (status == null) return "";
        return status == 1 ? "启用" : "停用";
    }

    private static String enrollmentStatusLabel(Integer status) {        if (status == null) return "";
        return switch (status) {
            case 1 -> "待审核";
            case 2 -> "待缴费";
            case 3 -> "已完成";
            case 4 -> "已拒绝";
            case 5 -> "已失效";
            case 6 -> "已退费";
            default -> "";
        };
    }

    private static String refundStatusLabel(Integer status) {
        if (status == null) return "";
        return switch (status) {
            case 1 -> "待审核";
            case 2 -> "已通过";
            case 3 -> "已驳回";
            default -> "";
        };
    }

    private static String lessonStatusLabel(Integer status) {
        if (status == null) return "";
        return switch (status) {
            case 1 -> "待上课";
            case 2 -> "已完成";
            case 3 -> "已取消";
            case 4 -> "已调课";
            default -> "";
        };
    }

    private static String examStatusLabel(Integer status) {
        if (status == null) return "";
        return switch (status) {
            case 1 -> "已报名";
            case 2 -> "已考试";
            case 3 -> "已发证";
            default -> "";
        };
    }

    private static String timeRange(ScheduleLesson lesson) {
        String start = lesson.getStartTime() != null ? lesson.getStartTime().toString() : "";
        String end = lesson.getEndTime() != null ? lesson.getEndTime().toString() : "";
        if (start.isEmpty() && end.isEmpty()) {
            return "";
        }
        return start + "-" + end;
    }

    private static String formatDateTime(java.time.LocalDateTime time) {
        return time != null ? time.toString().replace('T', ' ') : "";
    }

    private static String nvl(String value) {
        return value != null ? value : "";
    }

    private static BigDecimal money(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private LocalDate parseDate(String value, String paramName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (java.time.format.DateTimeParseException e) {
            throw new com.pzhu.eduadmin.common.BusinessException(400,
                    paramName + " 日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    /**
     * 先缓冲再整体写出：必须显式声明 Content-Length。
     *
     * <p>原实现用 SXSSFWorkbook 直写 {@code response.getOutputStream()}，未设长度只能走
     * chunked，浏览器无法校验完整性——实测表现为导出停在 {@code .crdownload} 不收尾
     * （内容其实是完整的）。改后顺序固定为：设头 → 设长度 → 取流写出，
     * 一旦开始写流响应即提交，之后设 header 全部被丢弃。</p>
     */
    /**
     * INC-10 / INC-95：单次导出最大行数，两处口径统一为同一个常量。
     *
     * <p>此前本类用 {@code EXPORT_MAX_ROWS = 100_000} 作为分页 page size（静默截断：
     * 第 100001 行之后的数据既不导出也不告知），而 {@code assertExportRows} 又用
     * {@code MAX_EXPORT_ROWS = 50000} 拒绝，两个数字互相矛盾——真正生效的是「先按 10 万行拉数据、
     * 再由 5 万行的闸门拒绝」，既白拉一遍库又给出误导性的错误文案。统一为超限直接 400。</p>
     */
    private static final int MAX_EXPORT_ROWS = EXPORT_MAX_ROWS;

    /** INC-94：导出日期参数统一校验，非法值返回 400 而不是抛 DateTimeParseException 变 500。 */
    private LocalDate parseExportDate(String value, String paramName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception e) {
            throw new BusinessException(400, paramName + " 日期格式不正确，应为 yyyy-MM-dd，当前为「" + value + "」");
        }
    }

    /** 导出规模闸门：请求方需缩小时间范围/加筛选条件后再导。 */
    private void assertExportRows(int size, String what) {
        if (size > MAX_EXPORT_ROWS) {
            throw new BusinessException(400, what + "导出数据量过大（" + size + " 行，单次上限 "
                    + MAX_EXPORT_ROWS + " 行），请缩小时间范围或补充筛选条件后重试");
        }
    }

    private void flushWorkbook(HttpServletResponse response, byte[] bytes, String filename) throws IOException {
        setResponseHeader(response, filename);
        response.setContentLengthLong(bytes.length);
        try (OutputStream os = response.getOutputStream()) {
            os.write(bytes);
            os.flush();
        }
    }

    private void setResponseHeader(HttpServletResponse response, String filename) {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("UTF-8");
        // 同时给 ASCII 与 RFC 5987 两种形式：不支持 filename* 的客户端会退化成占位名「未确认 N」
        String ascii = "export.xlsx";
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + URLEncoder.encode(filename, StandardCharsets.UTF_8));
    }

    /** 数值格式：金额统一 0.00 两位小数，课时/比率用 0.## 去掉多余尾零 */
    private CellStyle numberStyle(Workbook wb, String pattern) {
        CellStyle style = wb.createCellStyle();
        style.setDataFormat(wb.createDataFormat().getFormat(pattern));
        return style;
    }

    private CellStyle headerStyle(SXSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    /** 校验日期字符串格式是否为 yyyy-MM-dd */
    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private void validateDateFormat(String dateStr, String paramName) {
        if (dateStr == null || dateStr.isBlank()) return;
        try {
            java.time.LocalDate.parse(dateStr, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (java.time.format.DateTimeParseException e) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, paramName + " 日期格式不正确，应为 yyyy-MM-dd");
        }
    }
}
