package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestServiceImpl;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("请假服务 Mock 单元测试")
class LeaveRequestServiceMockTest {

    @Mock private LeaveRequestMapper leaveRequestMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private AttendanceMapper attendanceMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    /** INC-162：撤销审批会写严格审计，缺这个 mock 时构造注入拿到 null 直接 NPE。 */
    @Mock private com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    @InjectMocks
    private LeaveRequestServiceImpl leaveRequestService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), LeaveRequest.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), Student.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), ParentStudent.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), Attendance.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), ScheduleLesson.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), ClassStudent.class);
        // INC-162：撤销审批前查补课安排，wrapper 需要 MakeupLesson 的列缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""),
                com.pzhu.eduadmin.modules.student.entity.MakeupLesson.class);
    }

    // ============ audit ============

    @Test
    @DisplayName("V52：请假审批插考勤撞唯一键且回读为空时抛 409，不静默漏处理")
    void audit_duplicateAttendanceAndNullConflict_returns409() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(50L);
        lr.setStudentId(10L);
        lr.setScheduleId(100L);
        lr.setStatus(1);
        lr.setLessonDate(LocalDate.now().plusDays(2));
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(100L);
        lesson.setClassId(30L);
        lesson.setTeacherId(101L);
        lesson.setLessonDate(LocalDate.now().plusDays(2));
        lesson.setStartTime(java.time.LocalTime.of(14, 0));
        lesson.setEndTime(java.time.LocalTime.of(15, 0));
        lesson.setStatus(1);

        when(leaveRequestMapper.selectById(50L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(scheduleLessonMapper.selectById(100L)).thenReturn(lesson);
        when(classStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(attendanceMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        when(attendanceMapper.insert(any(Attendance.class)))
                .thenThrow(new DuplicateKeyException("uk_attendance_lesson_student"));

        assertThatThrownBy(() -> leaveRequestService.audit(50L, 2, 1L, "同意"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("考勤状态已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(409));
    }

    // ============ submitLeaveRequest ============

    @Test
    @DisplayName("正常提交请假 — 学员存在、有绑定关系、无重复")
    void submit_Success() {
        Student student = new Student();
        student.setId(10L);
        student.setName("张三");
        when(studentMapper.selectById(10L)).thenReturn(student);
        when(parentStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(leaveRequestMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        doAnswer(inv -> { inv.getArgument(0, LeaveRequest.class).setId(100L); return 1; })
                .when(leaveRequestMapper).insert(any(LeaveRequest.class));

        LeaveRequest result = leaveRequestService.submitLeaveRequest(1L, 10L,
                LocalDate.now().plusDays(7), "身体不适");

        assertThat(result.getId()).isEqualTo(100L);
        assertThat(result.getStudentId()).isEqualTo(10L);
        assertThat(result.getParentUserId()).isEqualTo(1L);
        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getReason()).isEqualTo("身体不适");
    }

    @Test
    @DisplayName("学员不存在 — 抛出 404")
    void submit_StudentNotFound() {
        when(studentMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> leaveRequestService.submitLeaveRequest(1L, 999L,
                LocalDate.now().plusDays(7), "原因"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("学员不存在");
    }

    @Test
    @DisplayName("家长与学员无绑定关系 — 抛出 403")
    void submit_NoBinding() {
        Student student = new Student();
        student.setId(10L);
        when(studentMapper.selectById(10L)).thenReturn(student);
        when(parentStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);

        assertThatThrownBy(() -> leaveRequestService.submitLeaveRequest(1L, 10L,
                LocalDate.now().plusDays(7), "原因"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("没有绑定关系");
    }

    @Test
    @DisplayName("同一天已有待审核请假 — 抛出 409")
    void submit_DuplicatePending() {
        Student student = new Student();
        student.setId(10L);
        when(studentMapper.selectById(10L)).thenReturn(student);
        when(parentStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(leaveRequestMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> leaveRequestService.submitLeaveRequest(1L, 10L,
                LocalDate.now().plusDays(7), "原因"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已有请假申请");
    }

    @Test
    @DisplayName("同一天已有已通过请假 — 抛出 409")
    void submit_DuplicateApproved() {
        Student student = new Student();
        student.setId(10L);
        when(studentMapper.selectById(10L)).thenReturn(student);
        when(parentStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        // selectCount 返回 >0 表示已存在 status=1 或 2 的请假
        when(leaveRequestMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> leaveRequestService.submitLeaveRequest(1L, 10L,
                LocalDate.now().plusDays(7), "原因"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已有请假申请");
    }

    // ============ getByParent ============

    @Test
    @DisplayName("按家长查询请假列表 — 含学员名称填充")
    void getByParent_Success() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        lr.setStatus(1);
        // 不传 studentId 时也按当前仍绑定学员过滤
        ParentStudent binding = new ParentStudent();
        binding.setStudentId(10L);
        when(parentStudentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(binding));
        when(leaveRequestMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(lr));
        when(studentMapper.selectNamesByIdsIncludeDeleted(anySet()))
                .thenReturn(List.of(Map.of("id", 10L, "name", "张三")));

        List<LeaveRequest> result = leaveRequestService.getByParent(1L, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStudentName()).isEqualTo("张三");
    }

    @Test
    @DisplayName("按家长和学员过滤查询")
    void getByParent_WithStudentId() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        // V43：按学员查询需校验家长绑定关系
        when(parentStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(leaveRequestMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(lr));
        when(studentMapper.selectNamesByIdsIncludeDeleted(anySet()))
                .thenReturn(List.of(Map.of("id", 10L, "name", "张三")));

        List<LeaveRequest> result = leaveRequestService.getByParent(1L, 10L);

        assertThat(result).hasSize(1);
    }

    // ============ pageAll ============

    @Test
    @DisplayName("分页查询无关键词 — 返回含名称填充的分页结果")
    void pageAll_NoKeyword() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        Page<LeaveRequest> mockPage = new Page<>(1, 10);
        mockPage.setRecords(List.of(lr));
        when(leaveRequestMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                .thenReturn(mockPage);
        when(studentMapper.selectNamesByIdsIncludeDeleted(anySet()))
                .thenReturn(Collections.emptyList());

        Page<LeaveRequest> result = leaveRequestService.pageAll(1, 10, null);

        assertThat(result.getRecords()).hasSize(1);
    }

    @Test
    @DisplayName("按关键词搜索 — 匹配原因或学员名")
    void pageAll_WithKeyword() {
        Student s = new Student();
        s.setId(10L);
        s.setName("张三");
        when(studentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(s));

        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        Page<LeaveRequest> mockPage = new Page<>(1, 10);
        mockPage.setRecords(List.of(lr));
        when(leaveRequestMapper.selectPage(any(Page.class), any(LambdaQueryWrapper.class)))
                .thenReturn(mockPage);
        when(studentMapper.selectNamesByIdsIncludeDeleted(anySet()))
                .thenReturn(List.of(Map.of("id", 10L, "name", "张三")));

        Page<LeaveRequest> result = leaveRequestService.pageAll(1, 10, "张三");

        assertThat(result.getRecords()).hasSize(1);
    }

    // ============ audit ============

    @Test
    @DisplayName("审核通过 — status 变为 2 并自动创建考勤记录")
    void audit_Approve() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        lr.setLessonDate(LocalDate.now().plusDays(7));
        lr.setStatus(1);
        when(leaveRequestMapper.selectById(1L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        // 自动创建考勤：查找学员班级
        ClassStudent cs = new ClassStudent();
        cs.setClassId(5L);
        when(classStudentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(cs));
        when(classStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

        // 查找课次
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(50L);
        lesson.setClassId(5L);
        lesson.setStatus(1);
        lesson.setLessonDate(LocalDate.now().plusDays(7));
        lesson.setStartTime(java.time.LocalTime.of(10, 0));
        when(scheduleLessonMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(lesson));

        // 无已有考勤
        when(attendanceMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        doAnswer(inv -> { inv.getArgument(0, Attendance.class).setId(200L); return 1; })
                .when(attendanceMapper).insert(any(Attendance.class));

        LeaveRequest result = leaveRequestService.audit(1L, 2, 99L, "同意");

        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getAuditUserId()).isEqualTo(99L);
        assertThat(result.getAuditRemark()).isEqualTo("同意");
        assertThat(result.getScheduleId()).isEqualTo(50L);
        verify(attendanceMapper).insert(any(Attendance.class));
    }

    /**
     * INC-150：班级停用后课次被批量置 3-已取消，此前审批请假只校验「课次未开始」，
     * 已取消的课次照样写一条请假考勤，把考勤/到课率带偏，撤销请假还会去回冲不存在的扣减。
     */
    @Test
    @DisplayName("INC-150：已取消课次审批请假应被拒绝且不写考勤")
    void audit_Approve_rejectsCancelledLesson() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(2L);
        lr.setStudentId(10L);
        lr.setLessonDate(LocalDate.now().plusDays(7));
        lr.setStatus(1);
        when(leaveRequestMapper.selectById(2L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        ClassStudent cs = new ClassStudent();
        cs.setClassId(5L);
        when(classStudentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(cs));

        ScheduleLesson cancelled = new ScheduleLesson();
        cancelled.setId(51L);
        cancelled.setClassId(5L);
        cancelled.setStatus(3); // 已取消
        cancelled.setLessonDate(LocalDate.now().plusDays(7));
        cancelled.setStartTime(java.time.LocalTime.of(10, 0));
        when(scheduleLessonMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(cancelled));

        assertThatThrownBy(() -> leaveRequestService.audit(2L, 2, 99L, "同意"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已取消");

        verify(attendanceMapper, never()).insert(any(Attendance.class));
    }

    @Test
    @DisplayName("INC-162：撤销批准时若仍有补课安排（待补课/已完成）— 抛出 409")
    void revoke_Approve_blockedByActiveMakeup() {
        com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupMapper =
                org.mockito.Mockito.mock(com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper.class);
        ReflectionTestUtils.setField(leaveRequestService, "makeupLessonMapper", makeupMapper);

        LeaveRequest lr = new LeaveRequest();
        lr.setId(6L);
        lr.setStudentId(10L);
        lr.setStatus(2); // 已通过
        lr.setLessonDate(LocalDate.now().plusDays(2));
        when(leaveRequestMapper.selectById(6L)).thenReturn(lr);
        when(makeupMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);

        assertThatThrownBy(() -> leaveRequestService.revokeApproval(6L, 99L, "误批"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请先取消补课安排");

        // 撤销动作本身不能落库
        verify(leaveRequestMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("INC-162：无补课安排时撤销审批照常放行（不回归）")
    void revoke_Approve_passesWhenNoMakeup() {
        com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupMapper =
                org.mockito.Mockito.mock(com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper.class);
        ReflectionTestUtils.setField(leaveRequestService, "makeupLessonMapper", makeupMapper);

        LeaveRequest lr = new LeaveRequest();
        lr.setId(7L);
        lr.setStudentId(10L);
        lr.setStatus(2);
        lr.setScheduleId(71L);
        lr.setLessonDate(LocalDate.now().minusDays(1));
        when(leaveRequestMapper.selectById(7L)).thenReturn(lr);
        when(makeupMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        ScheduleLesson past = new ScheduleLesson();
        past.setId(71L);
        past.setStatus(2);
        past.setLessonDate(LocalDate.now().minusDays(1));
        when(scheduleLessonMapper.selectById(71L)).thenReturn(past);

        LeaveRequest result = leaveRequestService.revokeApproval(7L, 99L, "误批");

        assertThat(result.getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("审核驳回 — status 变为 3，不创建考勤")
    void audit_Reject() {        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        lr.setStatus(1);
        when(leaveRequestMapper.selectById(1L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        LeaveRequest result = leaveRequestService.audit(1L, 3, 99L, "不同意");

        assertThat(result.getStatus()).isEqualTo(3);
        verify(attendanceMapper, never()).insert(any(Attendance.class));
    }

    @Test
    @DisplayName("审核状态非法 — 抛出 400")
    void audit_InvalidStatus() {
        assertThatThrownBy(() -> leaveRequestService.audit(1L, 1, 99L, "备注"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("审核状态只能为2");
    }

    @Test
    @DisplayName("请假记录不存在 — 抛出 404")
    void audit_NotFound() {
        when(leaveRequestMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> leaveRequestService.audit(999L, 2, 99L, "备注"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请假记录不存在");
    }

    @Test
    @DisplayName("请假已审核不可重复操作 — 抛出 409")
    void audit_AlreadyAudited() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStatus(2); // 已通过
        when(leaveRequestMapper.selectById(1L)).thenReturn(lr);

        assertThatThrownBy(() -> leaveRequestService.audit(1L, 2, 99L, "备注"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已审核");
    }

    @Test
    @DisplayName("审核通过但学员已不在班 — 拒绝审批而非静默跳过（INC-114）")
    void audit_ApproveNoEnrollment() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        lr.setScheduleId(500L);
        lr.setLessonDate(LocalDate.now().plusDays(7));
        lr.setStatus(1);
        when(leaveRequestMapper.selectById(1L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(classStudentMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(scheduleLessonMapper.selectById(500L)).thenReturn(lesson(500L, 5L, LocalDate.now().plusDays(7)));

        // INC-114 口径变更：学员已不在该班时不再「静默跳过考勤创建但仍标记通过」，
        // 而是直接拒绝审批 —— 原行为会让家长收到「已通过」却没有任何请假考勤与课时回冲，
        // 且单据已成终态无法重审，这门课永久按已扣课时挂着。
        assertThatThrownBy(() -> leaveRequestService.audit(1L, 2, 99L, "同意"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已不在此班级");

        verify(attendanceMapper, never()).insert(any(Attendance.class));
        verify(scheduleLessonMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("审核通过但当天无排课 — 不创建考勤")
    void audit_ApproveNoLesson() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(1L);
        lr.setStudentId(10L);
        lr.setLessonDate(LocalDate.now().plusDays(7));
        lr.setStatus(1);
        when(leaveRequestMapper.selectById(1L)).thenReturn(lr);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        ClassStudent cs = new ClassStudent();
        cs.setClassId(5L);
        when(classStudentMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(cs));
        when(scheduleLessonMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> leaveRequestService.audit(1L, 2, 99L, "同意"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未绑定具体课次");
        verify(attendanceMapper, never()).insert(any(Attendance.class));
    }

    private ScheduleLesson lesson(Long id, Long classId, LocalDate date) {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(id);
        lesson.setClassId(classId);
        lesson.setStatus(1);
        lesson.setLessonDate(date);
        lesson.setStartTime(java.time.LocalTime.of(10, 0));
        return lesson;
    }
}
