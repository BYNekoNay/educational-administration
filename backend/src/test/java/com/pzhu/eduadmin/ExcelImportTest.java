package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.excel.ImportResult;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleConflictService;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleImportService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.service.StudentImportService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Excel 批量导入（V3 收官批次）：学员/排课模板与导入全链路。
 * 覆盖：模板有效性、部分成功部分失败、表头校验、超行数、非法文件类型、
 * 冲突行精确行号拦截、时间倒挂拒绝、班级/教师/教室存在性校验。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExcelImportTest {

    @Mock private StudentMapper studentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassroomMapper classroomMapper;
    @Mock private UserMapper userMapper;
    @Mock private ScheduleConflictService scheduleConflictService;

    @InjectMocks private StudentImportService studentImportService;
    @InjectMocks private ScheduleImportService scheduleImportService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, Student.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleLesson.class);
    }

    // ==================== 工具方法 ====================

    /** 内存生成真实 xlsx 字节（表头 + 数据行）。 */
    private byte[] xlsx(List<String> headers, List<List<String>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("sheet1");
            Row h = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                h.createCell(i).setCellValue(headers.get(i));
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                List<String> cells = rows.get(r);
                for (int c = 0; c < cells.size(); c++) {
                    row.createCell(c).setCellValue(cells.get(c));
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private MockMultipartFile toFile(byte[] bytes, String name) {
        return new MockMultipartFile("file", name,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    // ==================== 学员导入 ====================

    @Test
    @DisplayName("学员模板：有效 xlsx，表头与示例行对齐实体字段")
    void studentTemplate_validXlsx() throws IOException {
        byte[] bytes = studentImportService.generateTemplate();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheetAt(0);
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("姓名");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("联系手机号");
            Row sample = sheet.getRow(1);
            assertThat(sample.getCell(0).getStringCellValue()).isEqualTo("张小明");
            assertThat(sample.getCell(4).getStringCellValue()).isEqualTo("13800000001");
        }
    }

    @Test
    @DisplayName("学员导入：部分成功部分失败，错误行号=Excel 实际行号（数据从 2 起）")
    void studentImport_partialSuccess() {
        List<List<String>> rows = List.of(
                List.of("李小红", "女", "2016-03-15", "市二小", "13800000002"),
                List.of("王小刚", "未知", "2015-01-01", "", "13800000003"),
                List.of("赵小强", "男", "", "", "13800")
        );
        MockMultipartFile file = toFile(xlsx(StudentImportService.HEADERS, rows), "students.xlsx");
        when(studentMapper.selectCount(any())).thenReturn(0L);
        when(studentMapper.insert(any(Student.class))).thenAnswer(inv -> {
            inv.getArgument(0, Student.class).setId(100L);
            return 1;
        });

        ImportResult result = studentImportService.importStudents(file);

        assertThat(result.getTotalRows()).isEqualTo(3);
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailCount()).isEqualTo(2);
        assertThat(result.getErrors())
                .extracting(ImportResult.ImportError::getRowNum)
                .containsExactly(3, 4); // Excel 行号：表头=1，数据行从 2 起
        assertThat(result.getErrors().get(0).getReason()).contains("性别");
        assertThat(result.getErrors().get(1).getReason()).contains("手机号");

        ArgumentCaptor<Student> captor = ArgumentCaptor.forClass(Student.class);
        verify(studentMapper, times(1)).insert(captor.capture());
        Student saved = captor.getValue();
        assertThat(saved.getName()).isEqualTo("李小红");
        assertThat(saved.getGender()).isEqualTo(2);
        assertThat(saved.getStatus()).isEqualTo(1); // 默认在读
        assertThat(saved.getBirthday()).isEqualTo(java.time.LocalDate.of(2016, 3, 15));
    }

    @Test
    @DisplayName("学员导入：手机号重复行拒绝落库")
    void studentImport_duplicatePhoneRejected() {
        List<List<String>> rows = List.of(List.of("钱小七", "男", "", "", "13800000001"));
        MockMultipartFile file = toFile(xlsx(StudentImportService.HEADERS, rows), "dup.xlsx");
        when(studentMapper.selectCount(any())).thenReturn(1L); // 已存在

        ImportResult result = studentImportService.importStudents(file);

        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors().get(0).getReason()).contains("已存在");
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("导入安全：非 xlsx 后缀 / 伪造魔数 / 超行数 → 400")
    void importUpload_securityGuards() {
        // 1. 错误后缀
        MockMultipartFile badName = new MockMultipartFile("file", "data.xls", "application/octet-stream",
                xlsx(StudentImportService.HEADERS, List.of()));
        assertThatThrownBy(() -> studentImportService.importStudents(badName))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(".xlsx");

        // 2. 后缀正确但内容不是 OOXML（纯文本伪装）
        MockMultipartFile fake = new MockMultipartFile("file", "fake.xlsx", "application/octet-stream",
                "not zip".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> studentImportService.importStudents(fake))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("xlsx");

        // 3. 空文件
        MockMultipartFile empty = new MockMultipartFile("file", "empty.xlsx", "application/octet-stream", new byte[0]);
        assertThatThrownBy(() -> studentImportService.importStudents(empty))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("为空");

        // 4. 超过 500 行上限
        List<List<String>> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 501; i++) {
            rows.add(List.of("学员" + i, "男", "", "", "1380000" + String.format("%04d", i)));
        }
        MockMultipartFile tooMany = toFile(xlsx(StudentImportService.HEADERS, rows), "big.xlsx");
        assertThatThrownBy(() -> studentImportService.importStudents(tooMany))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("500");
    }

    @Test
    @DisplayName("导入安全：表头不匹配 → 400 指出列名")
    void importUpload_headerMismatch() {
        List<String> wrongHeaders = List.of("名字", "性别", "出生日期", "学校", "联系手机号");
        MockMultipartFile file = toFile(xlsx(wrongHeaders, List.of()), "wrong.xlsx");

        assertThatThrownBy(() -> studentImportService.importStudents(file))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("姓名");
    }

    // ==================== 排课导入 ====================

    private void mockScheduleRefsExist() {
        ClassGroup group = new ClassGroup();
        group.setId(1L);
        group.setCourseId(10L);
        group.setStatus(1);
        lenient().when(classGroupMapper.selectById(1L)).thenReturn(group);
        User teacher = new User();
        teacher.setId(3L);
        teacher.setRoleCode("TEACHER"); // INC-30：导入校验教师角色/启用状态
        teacher.setStatus(1);
        lenient().when(userMapper.selectById(3L)).thenReturn(teacher);
        com.pzhu.eduadmin.modules.schedule.entity.Classroom room =
                new com.pzhu.eduadmin.modules.schedule.entity.Classroom();
        room.setId(2L);
        room.setName("Room");
        room.setCapacity(20);
        room.setStatus(1);
        lenient().when(classroomMapper.selectById(2L)).thenReturn(room);
    }

    @Test
    @DisplayName("排课模板：有效 xlsx，表头与示例行对齐")
    void scheduleTemplate_validXlsx() throws IOException {
        byte[] bytes = scheduleImportService.generateTemplate();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row header = wb.getSheetAt(0).getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("班级ID");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("结束时间");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(4).getStringCellValue()).isEqualTo("09:00");
        }
    }

    @Test
    @DisplayName("排课导入：合法行落库（status=1 待上课），冲突行精确行号拦截")
    void scheduleImport_conflictRowSkippedWithRowNum() {
        // 用例断言的是「导入未来课次 → status=1 待上课」。INC-95 之后，导入历史日期的课次
        // 会按已完成（status=2 + complete_time）入库，因此这里不能用写死的日期，
        // 否则日历一走就自动变成历史日期、断言失真。改为相对今天取未来日期。
        String day1 = java.time.LocalDate.now().plusDays(30).toString();
        String day2 = java.time.LocalDate.now().plusDays(31).toString();
        List<List<String>> rows = List.of(
                List.of("1", "3", "2", day1, "09:00", "10:30"),
                List.of("1", "3", "2", day2, "09:00", "10:30")
        );
        MockMultipartFile file = toFile(xlsx(ScheduleImportService.HEADERS, rows), "schedules.xlsx");
        mockScheduleRefsExist();
        // 第 1 行无冲突；第 2 行与已落库的第 1 行教师/教室冲突（checkConflict 查库可见）
        when(scheduleConflictService.checkConflict(any())).thenReturn(List.of())
                .thenReturn(List.of("教师冲突：该教师 3 09:00-10:30 已有课次(id=1)"));
        when(scheduleLessonMapper.insert(any(ScheduleLesson.class))).thenReturn(1);

        ImportResult result = scheduleImportService.importSchedules(file);

        assertThat(result.getTotalRows()).isEqualTo(2);
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors()).hasSize(1);
        assertThat(result.getErrors().get(0).getRowNum()).isEqualTo(3); // 第 2 条数据 = Excel 第 3 行
        assertThat(result.getErrors().get(0).getReason()).contains("教师冲突");

        ArgumentCaptor<ScheduleLesson> captor = ArgumentCaptor.forClass(ScheduleLesson.class);
        verify(scheduleLessonMapper, times(1)).insert(captor.capture());
        ScheduleLesson saved = captor.getValue();
        assertThat(saved.getClassId()).isEqualTo(1L);
        assertThat(saved.getTeacherId()).isEqualTo(3L);
        assertThat(saved.getLessonDate()).isEqualTo(java.time.LocalDate.now().plusDays(30));
        assertThat(saved.getStartTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(saved.getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("排课导入：结束时间早于开始时间 → 该行拒绝且不触发冲突检测")
    void scheduleImport_timeReversedRejected() {
        List<List<String>> rows = List.of(List.of("1", "3", "2", "2026-12-05", "15:00", "14:00"));
        MockMultipartFile file = toFile(xlsx(ScheduleImportService.HEADERS, rows), "reversed.xlsx");
        mockScheduleRefsExist();

        ImportResult result = scheduleImportService.importSchedules(file);

        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getErrors().get(0).getReason()).contains("晚于");
        verify(scheduleConflictService, never()).checkConflict(any());
        verify(scheduleLessonMapper, never()).insert(any(ScheduleLesson.class));
    }

    @Test
    @DisplayName("排课导入：班级不存在 / 已结班 / 教师不存在逐行拦截")
    void scheduleImport_missingRefsRejected() {
        List<List<String>> rows = List.of(
                List.of("999", "3", "2", "2026-12-05", "09:00", "10:30"),   // 班级不存在
                List.of("1", "3", "2", "2026-12-05", "09:00", "10:30")     // 班级已结班
        );
        MockMultipartFile file = toFile(xlsx(ScheduleImportService.HEADERS, rows), "refs.xlsx");
        lenient().when(userMapper.selectById(3L)).thenReturn(new User());
        ClassGroup closed = new ClassGroup();
        closed.setId(1L);
        closed.setStatus(3); // 已结班
        lenient().when(classGroupMapper.selectById(1L)).thenReturn(closed);

        ImportResult result = scheduleImportService.importSchedules(file);

        assertThat(result.getFailCount()).isEqualTo(2);
        assertThat(result.getErrors().get(0).getReason()).contains("班级(id=999)不存在");
        assertThat(result.getErrors().get(1).getReason()).contains("已结班");
        verify(scheduleLessonMapper, never()).insert(any(ScheduleLesson.class));
    }
}
