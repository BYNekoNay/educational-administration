package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.course.service.CourseService;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.risk.service.RiskWarningService;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.statistics.controller.ExportController;
import com.pzhu.eduadmin.modules.statistics.service.ExportService;
import com.pzhu.eduadmin.modules.finance.service.FinanceReportService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.service.StudentService;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P1 新增导出接口测试：HTTP 200 / xlsx content-type / 表头存在 / 金额两位小数。
 *
 * <p>服务层使用 Mock 的 Mapper/Service，HTTP 层用 standalone MockMvc（不含鉴权拦截器），
 * 鉴权与 403 由 {@link ExportPermissionTest} 覆盖。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("P1 列表导出：学员/排课/报名/退费/考级")
class ExportListExportTest {

    private static final String XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Mock private PaymentRecordMapper paymentRecordMapper;
    @Mock private LessonFlowMapper lessonFlowMapper;
    @Mock private TeacherSalaryMapper teacherSalaryMapper;
    @Mock private RiskWarningService riskWarningService;
    @Mock private StudentService studentService;
    @Mock private ScheduleService scheduleService;
    @Mock private FinanceService financeService;
    @Mock private StudentMapper studentMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ExamSignupMapper examSignupMapper;
    @Mock private ExamLevelMapper examLevelMapper;
    @Mock private CourseService courseService;

    @InjectMocks
    private ExportService exportService;

    private ByteArrayOutputStream baos;
    private MockMvc mockMvc;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, PaymentRecord.class);
        TableInfoHelper.initTableInfo(asst, ExamSignup.class);
        TableInfoHelper.initTableInfo(asst, ExamLevel.class);
    }

    @BeforeEach
    void setUp() {
        baos = new ByteArrayOutputStream();
        mockMvc = MockMvcBuilders.standaloneSetup(
                new ExportController(exportService, mock(FinanceReportService.class))).build();
    }

    // ==================== HTTP 200 / content-type / 表头 ====================

    @Test
    @DisplayName("GET /api/export/students：200 + xlsx + 表头")
    void studentsEndpoint() throws Exception {
        when(studentService.pageStudents(anyInt(), anyInt(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new Page<Student>());
        assertEndpoint("/api/export/students", "学号");
    }

    @Test
    @DisplayName("GET /api/export/schedules：200 + xlsx + 表头")
    void schedulesEndpoint() throws Exception {
        when(scheduleService.pageScheduleLessons(anyInt(), anyInt(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any())).thenReturn(new Page<ScheduleLesson>());
        assertEndpoint("/api/export/schedules", "日期");
    }

    @Test
    @DisplayName("GET /api/export/enrollments：200 + xlsx + 表头")
    void enrollmentsEndpoint() throws Exception {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of());
        assertEndpoint("/api/export/enrollments", "学员");
    }

    @Test
    @DisplayName("GET /api/export/refunds：200 + xlsx + 表头")
    void refundsEndpoint() throws Exception {
        when(financeService.pageRefundRecords(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(new Page<RefundRecord>());
        assertEndpoint("/api/export/refunds", "学员");
    }

    @Test
    @DisplayName("GET /api/export/classes：200 + xlsx + 表头")
    void classesEndpoint() throws Exception {
        when(courseService.pageClassGroups(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(new Page<com.pzhu.eduadmin.modules.course.entity.ClassGroup>());
        assertEndpoint("/api/export/classes", "班级");
    }

    @Test
    @DisplayName("GET /api/export/exams：200 + xlsx + 表头")
    void examsEndpoint() throws Exception {
        when(examSignupMapper.selectList(any())).thenReturn(List.of());
        assertEndpoint("/api/export/exams", "学员");
    }

    private void assertEndpoint(String url, String firstHeader) throws Exception {
        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.parseMediaType(XLSX)))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''")))
                .andReturn();
        try (Workbook wb = new XSSFWorkbook(
                new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo(firstHeader);
        }
    }

    // ==================== 表头完整性 + 空数据也输出表头 ====================

    @Test
    @DisplayName("学员导出无数据仍输出完整表头")
    void exportStudents_emptyStillHasHeaders() throws IOException {
        when(studentService.pageStudents(anyInt(), anyInt(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new Page<Student>());
        exportService.exportStudents(mockResponse(), "张三", 1, 2L, 3L);
        assertThat(headerRow()).containsExactly(
                "学号", "姓名", "性别", "学校", "联系电话", "状态",
                "剩余课时", "欠课时", "最近上课", "合同状态");
    }

    @Test
    @DisplayName("排课导出无数据仍输出完整表头")
    void exportSchedules_emptyStillHasHeaders() throws IOException {
        when(scheduleService.pageScheduleLessons(anyInt(), anyInt(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any())).thenReturn(new Page<ScheduleLesson>());
        exportService.exportSchedules(mockResponse(), "2026-01-01", "2026-12-31", 1L, 2L, 1, "钢琴");
        assertThat(headerRow()).containsExactly(
                "日期", "时间", "课程", "班级", "教师", "教室", "状态");
    }

    @Test
    @DisplayName("报名导出无数据仍输出完整表头")
    void exportEnrollments_emptyStillHasHeaders() throws IOException {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of());
        exportService.exportEnrollments(mockResponse(), 1, "张三");
        assertThat(headerRow()).containsExactly(
                "学员", "课程", "班级", "报名时间", "状态", "金额");
    }

    @Test
    @DisplayName("退费导出无数据仍输出完整表头")
    void exportRefunds_emptyStillHasHeaders() throws IOException {
        when(financeService.pageRefundRecords(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(new Page<RefundRecord>());
        exportService.exportRefunds(mockResponse(), 1, "张三");
        assertThat(headerRow()).containsExactly(
                "学员", "课程", "申请时间", "退费课时", "退费金额", "状态");
    }

    @Test
    @DisplayName("考级导出无数据仍输出完整表头")
    void exportExams_emptyStillHasHeaders() throws IOException {
        when(examSignupMapper.selectList(any())).thenReturn(List.of());
        exportService.exportExams(mockResponse(), null, 1);
        assertThat(headerRow()).containsExactly(
                "学员", "考级项目", "级别", "成绩", "证书状态");
    }

    // ==================== 金额两位小数 ====================

    @Test
    @DisplayName("报名导出金额按 0.00 显示（已收金额合计优先）")
    void exportEnrollments_moneyTwoDecimals() throws IOException {
        Enrollment e = new Enrollment();
        e.setId(1L);
        e.setStudentId(10L);
        e.setCourseId(20L);
        e.setStatus(3);
        e.setCreateTime(LocalDateTime.of(2026, 1, 2, 9, 30));
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(e));

        Map<String, Object> student = new HashMap<>();
        student.put("id", 10L);
        student.put("name", "张三");
        when(studentMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of(student));
        Map<String, Object> course = new HashMap<>();
        course.put("id", 20L);
        course.put("name", "钢琴");
        when(courseMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of(course));
        when(courseMapper.selectBatchIds(any())).thenReturn(List.of());

        PaymentRecord payment = new PaymentRecord();
        payment.setId(5L);
        payment.setEnrollmentId(1L);
        payment.setAmount(new BigDecimal("1234.5"));
        when(paymentRecordMapper.selectList(any())).thenReturn(List.of(payment));

        exportService.exportEnrollments(mockResponse(), null, null);

        assertThat(cellText(1, 0)).isEqualTo("张三");
        assertThat(cellText(1, 1)).isEqualTo("钢琴");
        assertThat(cellText(1, 4)).isEqualTo("已完成");
        assertThat(cellText(1, 5)).isEqualTo("1234.50");
    }

    @Test
    @DisplayName("退费导出金额按 0.00 显示，课时按 0.##")
    void exportRefunds_moneyTwoDecimals() throws IOException {
        RefundRecord refund = new RefundRecord();
        refund.setId(7L);
        refund.setStudentId(10L);
        refund.setEnrollmentId(30L);
        refund.setStudentName("李四");
        refund.setLessonCount(new BigDecimal("3"));
        refund.setAmount(new BigDecimal("100.5"));
        refund.setStatus(2);
        refund.setCreateTime(LocalDateTime.of(2026, 2, 3, 10, 0));
        when(financeService.pageRefundRecords(anyInt(), anyInt(), any(), any(), any(), any()))
                .thenReturn(pageOf(refund));

        Enrollment enrollment = new Enrollment();
        enrollment.setId(30L);
        enrollment.setCourseId(20L);
        when(enrollmentMapper.selectBatchIds(any())).thenReturn(List.of(enrollment));
        Map<String, Object> course = new HashMap<>();
        course.put("id", 20L);
        course.put("name", "古筝");
        when(courseMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of(course));

        exportService.exportRefunds(mockResponse(), null, null);

        assertThat(cellText(1, 1)).isEqualTo("古筝");
        assertThat(cellText(1, 3)).isEqualTo("3");
        assertThat(cellText(1, 4)).isEqualTo("100.50");
        assertThat(cellText(1, 5)).isEqualTo("已通过");
    }

    @Test
    @DisplayName("考级导出含学员/项目/级别/成绩/证书状态")
    void exportExams_rowContent() throws IOException {
        ExamSignup signup = new ExamSignup();
        signup.setId(9L);
        signup.setStudentId(10L);
        signup.setExamId(1L);
        signup.setScore(new BigDecimal("95.5"));
        signup.setStatus(3);
        when(examSignupMapper.selectList(any())).thenReturn(List.of(signup));

        Map<String, Object> student = new HashMap<>();
        student.put("id", 10L);
        student.put("name", "王五");
        when(studentMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of(student));

        ExamLevel level = new ExamLevel();
        level.setId(1L);
        level.setName("钢琴考级");
        level.setLevelName("八级");
        when(examLevelMapper.selectBatchIds(any())).thenReturn(List.of(level));

        exportService.exportExams(mockResponse(), null, null);

        assertThat(cellText(1, 0)).isEqualTo("王五");
        assertThat(cellText(1, 1)).isEqualTo("钢琴考级");
        assertThat(cellText(1, 2)).isEqualTo("八级");
        assertThat(cellText(1, 3)).isEqualTo("95.5");
        assertThat(cellText(1, 4)).isEqualTo("已发证");
    }

    // ==================== 辅助 ====================

    private HttpServletResponse mockResponse() throws IOException {
        HttpServletResponse response = mock(HttpServletResponse.class);
        ServletOutputStream sos = new ServletOutputStream() {
            @Override public void write(int b) { baos.write(b); }
            @Override public boolean isReady() { return true; }
            @Override public void setWriteListener(jakarta.servlet.WriteListener listener) {}
        };
        when(response.getOutputStream()).thenReturn(sos);
        return response;
    }

    private static <T> Page<T> pageOf(T record) {
        Page<T> page = new Page<>();
        page.setRecords(List.of(record));
        return page;
    }

    private List<String> headerRow() throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(baos.toByteArray()))) {
            Row row = wb.getSheetAt(0).getRow(0);
            List<String> headers = new ArrayList<>();
            for (int i = 0; i < row.getLastCellNum(); i++) {
                headers.add(row.getCell(i).getStringCellValue());
            }
            return headers;
        }
    }

    private String cellText(int rowIndex, int colIndex) throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(baos.toByteArray()))) {
            return new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(rowIndex).getCell(colIndex));
        }
    }
}
