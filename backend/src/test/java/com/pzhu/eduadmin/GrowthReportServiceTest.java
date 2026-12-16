package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportGenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.mapper.LearningRecordMapper;
import com.pzhu.eduadmin.modules.learning.mapper.StudentGrowthReportMapper;
import com.pzhu.eduadmin.modules.learning.service.GrowthReportServiceImpl;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 阶段成长报告服务测试：
 * 作业 score 三分类、重算不覆盖总评、CAS 409、软删唯一键复用、家长仅见已发布。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("阶段成长报告服务")
class GrowthReportServiceTest {

    private static final Long STUDENT_ID = 5L;
    private static final Long TEACHER_ID = 4L;
    private static final LocalDate START = LocalDate.of(2026, 9, 1);
    private static final LocalDate END = LocalDate.of(2026, 9, 30);

    @Mock private StudentGrowthReportMapper reportMapper;
    @Mock private AttendanceMapper attendanceMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private LessonFlowMapper lessonFlowMapper;
    @Mock private ExamSignupMapper examSignupMapper;
    @Mock private LearningRecordMapper learningRecordMapper;
    @Mock private HomeworkMapper homeworkMapper;
    @Mock private HomeworkSubmissionMapper homeworkSubmissionMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    private GrowthReportServiceImpl service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, StudentGrowthReport.class);
        TableInfoHelper.initTableInfo(asst, Attendance.class);
        TableInfoHelper.initTableInfo(asst, LessonFlow.class);
        TableInfoHelper.initTableInfo(asst, com.pzhu.eduadmin.modules.exam.entity.ExamSignup.class);
        TableInfoHelper.initTableInfo(asst, LearningRecord.class);
        TableInfoHelper.initTableInfo(asst, com.pzhu.eduadmin.modules.learning.entity.Homework.class);
        TableInfoHelper.initTableInfo(asst, HomeworkSubmission.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
    }

    @BeforeEach
    void setUp() {
        service = new GrowthReportServiceImpl(reportMapper, attendanceMapper, scheduleLessonMapper,
                lessonFlowMapper, examSignupMapper, learningRecordMapper, homeworkMapper,
                homeworkSubmissionMapper, classStudentMapper, classGroupMapper, studentMapper,
                objectMapper, operationLogService);
    }

    // ==================== 作业 score 三分类 ====================

    @Test
    @DisplayName("生成报告 — 数字/等级/文字三分类统计，样本>=3 才出趋势")
    void generate_ScoreClassification() throws Exception {
        Student student = new Student();
        student.setId(STUDENT_ID);
        student.setName("刘小小");
        when(studentMapper.selectById(STUDENT_ID)).thenReturn(student);

        ClassStudent membership = new ClassStudent();
        membership.setClassId(1L);
        membership.setStudentId(STUDENT_ID);
        membership.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(membership));

        ScheduleLesson l1 = lesson(10L, 1L, LocalDate.of(2026, 9, 5));
        ScheduleLesson l2 = lesson(11L, 1L, LocalDate.of(2026, 9, 12));
        ScheduleLesson l3 = lesson(12L, 1L, LocalDate.of(2026, 9, 19));
        when(scheduleLessonMapper.selectBatchIds(any())).thenReturn(List.of(l1, l2, l3));
        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(l1, l2, l3));

        when(attendanceMapper.selectList(any())).thenReturn(List.of(
                attendance(10L, 1), attendance(11L, 2), attendance(12L, 4)));
        // V43：纳入 source_type=3 回冲（正值）后按净额统计消课：1.0 + 1.5 - 0.5 = 2.0
        when(lessonFlowMapper.selectList(any())).thenReturn(List.of(
                flow("-1.0"), flow("-1.5"), flow("0.5")));
        when(examSignupMapper.selectCount(any())).thenReturn(1L);
        when(learningRecordMapper.selectList(any())).thenReturn(List.of(
                record("色彩感强"), record("控笔进步")));
        when(homeworkMapper.selectCount(any())).thenReturn(3L);
        when(homeworkSubmissionMapper.selectList(any())).thenReturn(List.of(
                submission("92", 2, "2026-09-06"), submission("88", 2, "2026-09-13"),
                submission("95", 2, "2026-09-20"), submission("A", 2, "2026-09-21"),
                submission("B+", 2, "2026-09-22"), submission("优秀", 2, "2026-09-23"),
                submission(null, 1, "2026-09-24")));

        when(reportMapper.selectByPeriodIncludeDeleted(STUDENT_ID, 1, START)).thenReturn(null);
        AtomicReference<StudentGrowthReport> inserted = new AtomicReference<>();
        when(reportMapper.insert(any(StudentGrowthReport.class))).thenAnswer(inv -> {
            StudentGrowthReport report = inv.getArgument(0, StudentGrowthReport.class);
            report.setId(1L);
            inserted.set(report);
            return 1;
        });
        when(reportMapper.selectById(1L)).thenAnswer(inv -> inserted.get());

        GrowthReportGenerateRequest request = new GrowthReportGenerateRequest();
        request.setStudentId(STUDENT_ID);
        request.setPeriodType(1);
        request.setPeriodStart(START);
        request.setPeriodEnd(END);

        StudentGrowthReport report = service.generate(request, TEACHER_ID);

        assertThat(report.getId()).isEqualTo(1L);
        assertThat(report.getVersion()).isEqualTo(1);
        assertThat(report.getStatus()).isEqualTo(1);
        assertThat(report.getTeacherId()).isEqualTo(TEACHER_ID);

        Map<String, Object> stats = objectMapper.readValue(report.getStatsJson(),
                new TypeReference<Map<String, Object>>() { });
        Map<String, Object> attendance = castMap(stats.get("attendance"));
        assertThat(attendance.get("total")).isEqualTo(3);
        assertThat(attendance.get("present")).isEqualTo(2);
        assertThat(attendance.get("rate")).isEqualTo(0.67);
        // V43：消课净额（含回冲）1.0 + 1.5 - 0.5 = 2.0
        assertThat(stats.get("lessonConsumed")).isEqualTo(2.0);
        assertThat(stats.get("certificateCount")).isEqualTo(1);
        List<String> tags = objectMapper.convertValue(stats.get("growthTags"),
                new TypeReference<List<String>>() { });
        assertThat(tags).containsExactly("色彩感强", "控笔进步");

        Map<String, Object> homework = castMap(stats.get("homework"));
        // V43：中文等级「优秀」纳入折算（90 + 82 + 95）/ 3 = 89.0，不再计入 otherCount
        assertThat(homework.get("numericCount")).isEqualTo(3);
        assertThat(homework.get("gradeCount")).isEqualTo(3);
        assertThat(homework.get("otherCount")).isEqualTo(0);
        assertThat(homework.get("ungradedCount")).isEqualTo(1);
        assertThat(homework.get("numericAvg")).isEqualTo(91.7);
        assertThat(homework.get("gradeAvg")).isEqualTo(89.0);
        assertThat(homework.get("gradeNote")).isEqualTo("等级折算，仅供参考");
        List<?> trend = (List<?>) homework.get("trend");
        assertThat(trend).hasSize(3);
        assertThat(castMap(trend.get(0)).get("date")).isEqualTo("2026-09-06");
        Map<String, Object> distribution = castMap(homework.get("gradeDistribution"));
        assertThat(distribution).containsEntry("A", 1).containsEntry("B+", 1).containsEntry("优秀", 1);
    }

    // ==================== 重算不覆盖总评 + CAS ====================

    @Test
    @DisplayName("重算 — SET 片段不含 teacher_comment/teacher_id，version+1")
    void regenerate_DoesNotOverwriteComment() {
        // INC-135：已发布报告不再允许直接重算（原实现会把家长已看到的版本静默打回草稿），
        // 因此这里改用草稿态报告验证「重算不动总评」的核心断言
        StudentGrowthReport report = report(1L, 3, 1, "已写好的总评", TEACHER_ID);
        when(reportMapper.selectById(1L)).thenReturn(report);
        when(classStudentMapper.selectList(any())).thenReturn(List.of());
        when(attendanceMapper.selectList(any())).thenReturn(List.of());
        when(lessonFlowMapper.selectList(any())).thenReturn(List.of());
        when(examSignupMapper.selectCount(any())).thenReturn(0L);
        when(learningRecordMapper.selectList(any())).thenReturn(List.of());
        when(homeworkSubmissionMapper.selectList(any())).thenReturn(List.of());
        when(reportMapper.update(any(), any())).thenReturn(1);

        service.regenerate(1L, 3);

        ArgumentCaptor<LambdaUpdateWrapper> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(reportMapper).update(eq(null), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertThat(sqlSet).contains("stats_json=").contains("version = version + 1");
        assertThat(sqlSet).doesNotContain("teacher_comment").doesNotContain("teacher_id");
    }

    @Test
    @DisplayName("重算 — 已发布报告一律 409，须先撤销发布（INC-135）")
    void regenerate_rejectsPublishedReport() {
        StudentGrowthReport published = report(2L, 1, 2, "已发布总评", TEACHER_ID);
        when(reportMapper.selectById(2L)).thenReturn(published);

        BusinessException ex = org.junit.jupiter.api.Assertions
                .assertThrows(BusinessException.class, () -> service.regenerate(2L, 3));
        assertThat(ex.getCode()).isEqualTo(409);
        verify(reportMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("重算 — 版本不匹配 CAS 返回 409")
    void regenerate_CasConflictReturns409() {
        StudentGrowthReport report = report(1L, 3, 2, "总评", TEACHER_ID);
        when(reportMapper.selectById(1L)).thenReturn(report);
        when(classStudentMapper.selectList(any())).thenReturn(List.of());
        when(attendanceMapper.selectList(any())).thenReturn(List.of());
        when(lessonFlowMapper.selectList(any())).thenReturn(List.of());
        when(examSignupMapper.selectCount(any())).thenReturn(0L);
        when(learningRecordMapper.selectList(any())).thenReturn(List.of());
        when(homeworkSubmissionMapper.selectList(any())).thenReturn(List.of());
        when(reportMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.regenerate(1L, 2))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(409));
    }

    // ==================== 软删唯一键复用 ====================

    @Test
    @DisplayName("生成 — 命中逻辑删除行时先恢复再更新，不 insert")
    void generate_RestoresSoftDeletedRow() {
        Student student = new Student();
        student.setId(STUDENT_ID);
        student.setName("刘小小");
        when(studentMapper.selectById(STUDENT_ID)).thenReturn(student);
        when(classStudentMapper.selectList(any())).thenReturn(List.of());
        when(attendanceMapper.selectList(any())).thenReturn(List.of());
        when(lessonFlowMapper.selectList(any())).thenReturn(List.of());
        when(examSignupMapper.selectCount(any())).thenReturn(0L);
        when(learningRecordMapper.selectList(any())).thenReturn(List.of());
        when(homeworkSubmissionMapper.selectList(any())).thenReturn(List.of());

        StudentGrowthReport deleted = report(9L, 2, 1, "历史总评", TEACHER_ID);
        deleted.setIsDeleted(1);
        when(reportMapper.selectByPeriodIncludeDeleted(STUDENT_ID, 1, START)).thenReturn(deleted);
        when(reportMapper.restoreDeleted(9L)).thenReturn(1);
        when(reportMapper.update(any(), any())).thenReturn(1);
        when(reportMapper.selectById(9L)).thenReturn(deleted);

        GrowthReportGenerateRequest request = new GrowthReportGenerateRequest();
        request.setStudentId(STUDENT_ID);
        request.setPeriodType(1);
        request.setPeriodStart(START);
        request.setPeriodEnd(END);

        StudentGrowthReport saved = service.generate(request, TEACHER_ID);

        assertThat(saved.getId()).isEqualTo(9L);
        verify(reportMapper).restoreDeleted(9L);
        verify(reportMapper, never()).insert(any(StudentGrowthReport.class));
        // 恢复后保留历史总评，重算只更新快照
        assertThat(saved.getTeacherComment()).isEqualTo("历史总评");
    }

    // ==================== 家长可见性 ====================

    @Test
    @DisplayName("家长端查询 — 只带 status=2 条件")
    void listByStudent_PublishedOnly() {
        when(reportMapper.selectList(any())).thenReturn(List.of());

        service.listByStudent(STUDENT_ID, true);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper> queryCaptor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(reportMapper).selectList(queryCaptor.capture());
        assertThat(queryCaptor.getValue().getSqlSegment()).contains("status");
        assertThat(queryCaptor.getValue().getParamNameValuePairs().containsValue(2)).isTrue();
    }

    // ==================== 夹具 ====================

    private StudentGrowthReport report(Long id, int version, int status, String comment, Long teacherId) {
        StudentGrowthReport report = new StudentGrowthReport();
        report.setId(id);
        report.setStudentId(STUDENT_ID);
        report.setPeriodType(1);
        report.setPeriodStart(START);
        report.setPeriodEnd(END);
        report.setVersion(version);
        report.setStatus(status);
        report.setTeacherComment(comment);
        report.setTeacherId(teacherId);
        return report;
    }

    private ScheduleLesson lesson(Long id, Long classId, LocalDate date) {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(id);
        lesson.setClassId(classId);
        lesson.setLessonDate(date);
        return lesson;
    }

    private Attendance attendance(Long lessonId, int status) {
        Attendance attendance = new Attendance();
        attendance.setLessonId(lessonId);
        attendance.setStudentId(STUDENT_ID);
        attendance.setStatus(status);
        return attendance;
    }

    private LessonFlow flow(String amount) {
        LessonFlow flow = new LessonFlow();
        flow.setStudentId(STUDENT_ID);
        flow.setSourceType(2);
        flow.setChangeType(2);
        flow.setChangeAmount(new BigDecimal(amount));
        flow.setCreateTime(LocalDateTime.of(2026, 9, 10, 10, 0));
        return flow;
    }

    private LearningRecord record(String tag) {
        LearningRecord record = new LearningRecord();
        record.setStudentId(STUDENT_ID);
        record.setGrowthTag(tag);
        record.setCreateTime(LocalDateTime.of(2026, 9, 10, 10, 0));
        return record;
    }

    private HomeworkSubmission submission(String score, int status, String date) {
        HomeworkSubmission submission = new HomeworkSubmission();
        submission.setStudentId(STUDENT_ID);
        submission.setScore(score);
        submission.setStatus(status);
        submission.setSubmittedAt(LocalDateTime.parse(date + "T19:00:00"));
        return submission;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
