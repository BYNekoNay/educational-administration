package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.schedule.dto.AffectedLessonVO;
import com.pzhu.eduadmin.modules.schedule.dto.LeaveDispatchResult;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveCreateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveDispatchRequest;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.Period;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.PeriodMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.TeacherLeaveMapper;
import com.pzhu.eduadmin.modules.schedule.service.SubstituteAssignmentService;
import com.pzhu.eduadmin.modules.schedule.service.TeacherLeaveServiceImpl;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.TeacherCourse;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.TeacherCourseMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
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

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** 教师请假与批量代课（V22）单元测试。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("教师请假与批量代课")
class TeacherLeaveServiceTest {

    @Mock private TeacherLeaveMapper teacherLeaveMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private PeriodMapper periodMapper;
    @Mock private ClassroomMapper classroomMapper;
    @Mock private UserMapper userMapper;
    @Mock private TeacherCourseMapper teacherCourseMapper;
    @Mock private SubstituteAssignmentService substituteAssignmentService;
    @Mock private OperationLogService operationLogService;

    private TeacherLeaveServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, TeacherLeave.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, ScheduleAdjustRequest.class);
        TableInfoHelper.initTableInfo(asst, ClassGroup.class);
        TableInfoHelper.initTableInfo(asst, Course.class);
        TableInfoHelper.initTableInfo(asst, Period.class);
        TableInfoHelper.initTableInfo(asst, Classroom.class);
        TableInfoHelper.initTableInfo(asst, User.class);
        TableInfoHelper.initTableInfo(asst, TeacherCourse.class);
    }

    @BeforeEach
    void setUp() {
        service = new TeacherLeaveServiceImpl(teacherLeaveMapper, scheduleLessonMapper,
                scheduleAdjustRequestMapper, classGroupMapper, courseMapper, periodMapper,
                classroomMapper, userMapper, teacherCourseMapper, substituteAssignmentService,
                operationLogService);
        lenient().when(teacherLeaveMapper.update(any(), any())).thenReturn(1);
        lenient().when(scheduleAdjustRequestMapper.selectCount(any())).thenReturn(0L);
        lenient().when(scheduleLessonMapper.selectCount(any())).thenReturn(0L);
        lenient().when(scheduleAdjustRequestMapper.selectList(any())).thenReturn(List.of());
    }

    // ==================== 工具 ====================

    private TeacherLeave leave(Long id, Long teacherId, Integer status) {
        TeacherLeave l = new TeacherLeave();
        l.setId(id);
        l.setTeacherId(teacherId);
        l.setStartDate(LocalDate.of(2026, 12, 5));
        l.setEndDate(LocalDate.of(2026, 12, 6));
        l.setReason("家中有事");
        l.setStatus(status);
        return l;
    }

    private ScheduleLesson lesson(Long id, Long teacherId) {
        ScheduleLesson l = new ScheduleLesson();
        l.setId(id);
        l.setClassId(1L);
        l.setTeacherId(teacherId);
        l.setClassroomId(1L);
        l.setLessonDate(LocalDate.of(2026, 12, 5));
        l.setStartTime(LocalTime.of(9, 0));
        l.setEndTime(LocalTime.of(10, 30));
        l.setStatus(1);
        return l;
    }

    private ScheduleLesson newLesson(Long id) {
        ScheduleLesson l = new ScheduleLesson();
        l.setId(id);
        l.setStatus(1);
        l.setSourceLessonId(10L);
        return l;
    }

    private ScheduleAdjustRequest resolvedRecord(Long lessonId) {
        ScheduleAdjustRequest r = new ScheduleAdjustRequest();
        r.setLessonId(lessonId);
        r.setLeaveId(1L);
        r.setStatus(2);
        return r;
    }

    private TeacherLeaveDispatchRequest dispatchRequest(Long... lessonTeacherPairs) {
        TeacherLeaveDispatchRequest req = new TeacherLeaveDispatchRequest();
        List<TeacherLeaveDispatchRequest.Assignment> assignments = new java.util.ArrayList<>();
        for (int i = 0; i < lessonTeacherPairs.length; i += 2) {
            TeacherLeaveDispatchRequest.Assignment a = new TeacherLeaveDispatchRequest.Assignment();
            a.setLessonId(lessonTeacherPairs[i]);
            a.setTargetTeacherId(lessonTeacherPairs[i + 1]);
            assignments.add(a);
        }
        req.setAssignments(assignments);
        return req;
    }

    // ==================== 提交 / 撤销 ====================

    @Test
    @DisplayName("提交请假：快照受影响待上课次并记录总数")
    void create_snapshotsAffectedLessons() {
        when(scheduleLessonMapper.selectList(any()))
                .thenReturn(List.of(lesson(10L, 4L), lesson(11L, 4L)));

        TeacherLeaveCreateRequest req = new TeacherLeaveCreateRequest();
        req.setStartDate(LocalDate.of(2026, 12, 5));
        req.setEndDate(LocalDate.of(2026, 12, 6));
        req.setReason("  家中有事  ");

        service.create(req, 4L);

        ArgumentCaptor<TeacherLeave> captor = ArgumentCaptor.forClass(TeacherLeave.class);
        verify(teacherLeaveMapper).insert(captor.capture());
        TeacherLeave saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(1);
        assertThat(saved.getSnapshotLessonIds()).isEqualTo("10,11");
        assertThat(saved.getTotalLessonCount()).isEqualTo(2);
        assertThat(saved.getResolvedLessonCount()).isZero();
        assertThat(saved.getReason()).isEqualTo("家中有事");
    }

    @Test
    @DisplayName("提交请假：结束日期早于开始日期 → 400")
    void create_rejectsInvalidRange() {
        TeacherLeaveCreateRequest req = new TeacherLeaveCreateRequest();
        req.setStartDate(LocalDate.of(2026, 12, 6));
        req.setEndDate(LocalDate.of(2026, 12, 5));
        req.setReason("家中有事");

        assertThatThrownBy(() -> service.create(req, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能早于");
        verify(teacherLeaveMapper, never()).insert(any(TeacherLeave.class));
    }

    @Test
    @DisplayName("撤销：仅本人待审请假可撤销（1→5）")
    void cancel_onlyOwnPending() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));

        TeacherLeave cancelled = service.cancel(1L, 4L);
        assertThat(cancelled.getStatus()).isEqualTo(5);

        when(teacherLeaveMapper.selectById(2L)).thenReturn(leave(2L, 5L, 1));
        assertThatThrownBy(() -> service.cancel(2L, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("本人");

        when(teacherLeaveMapper.selectById(3L)).thenReturn(leave(3L, 4L, 4));
        assertThatThrownBy(() -> service.cancel(3L, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("待审核");
    }

    // ==================== 审批 / 补派 ====================

    @Test
    @DisplayName("审批全部成功 → status=2，resolvedCount=total")
    void approve_allResolved_setsStatusTwo() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));
        when(scheduleLessonMapper.selectById(10L)).thenReturn(lesson(10L, 4L));
        when(scheduleLessonMapper.selectById(11L)).thenReturn(lesson(11L, 4L));
        when(substituteAssignmentService.assign(any(), any(), anyLong(), anyLong()))
                .thenReturn(newLesson(1001L), newLesson(1002L));
        when(scheduleAdjustRequestMapper.selectList(any()))
                .thenReturn(List.of(resolvedRecord(10L), resolvedRecord(11L)));

        LeaveDispatchResult result = service.approve(1L,
                dispatchRequest(10L, 16L, 11L, 16L), 2L);

        assertThat(result.getResolvedCount()).isEqualTo(2);
        assertThat(result.getSkippedCount()).isZero();
        assertThat(result.getFailedCount()).isZero();
        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getTotalLessonCount()).isEqualTo(2);
        assertThat(result.getResolvedLessonCount()).isEqualTo(2);
        assertThat(result.getDetails()).extracting(LeaveDispatchResult.Detail::getResult)
                .containsOnly("RESOLVED");
        verify(operationLogService).log(eq("教师请假"), contains("已安排=2"));
    }

    @Test
    @DisplayName("部分成功/已有待审调课/非法课次 → 200 三段式结果 + status=4")
    void approve_partialResult_setsStatusFour() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));
        when(scheduleLessonMapper.selectById(10L)).thenReturn(lesson(10L, 4L));
        when(scheduleLessonMapper.selectById(11L)).thenReturn(lesson(11L, 4L));
        // 课次 12 不属于请假教师 → 直接 FAILED（不会查询待审调课）
        when(scheduleLessonMapper.selectById(12L)).thenReturn(lesson(12L, 5L));
        // 课次 10 无待审调课；课次 11 有待审调课 → 跳过
        when(scheduleAdjustRequestMapper.selectCount(any())).thenReturn(0L, 1L);
        when(substituteAssignmentService.assign(any(), any(), anyLong(), anyLong()))
                .thenReturn(newLesson(1001L));
        when(scheduleAdjustRequestMapper.selectList(any()))
                .thenReturn(List.of(resolvedRecord(10L)));
        // 仍有 1 节待上课未解决
        when(scheduleLessonMapper.selectCount(any())).thenReturn(1L);

        LeaveDispatchResult result = service.approve(1L,
                dispatchRequest(10L, 16L, 11L, 16L, 12L, 16L), 2L);

        assertThat(result.getResolvedCount()).isEqualTo(1);
        assertThat(result.getSkippedCount()).isEqualTo(1);
        assertThat(result.getFailedCount()).isEqualTo(1);
        assertThat(result.getStatus()).isEqualTo(4);
        assertThat(result.getTotalLessonCount()).isEqualTo(2);
        assertThat(result.getResolvedLessonCount()).isEqualTo(1);
        assertThat(result.getDetails()).extracting(LeaveDispatchResult.Detail::getResult)
                .containsExactly("RESOLVED", "SKIPPED", "FAILED");
    }

    @Test
    @DisplayName("部分已安排（status=4）继续补派 → 全部解决置 status=2")
    void dispatch_supplement_setsStatusTwo() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 4));
        when(scheduleLessonMapper.selectById(13L)).thenReturn(lesson(13L, 4L));
        when(substituteAssignmentService.assign(any(), any(), anyLong(), anyLong()))
                .thenReturn(newLesson(1003L));
        when(scheduleAdjustRequestMapper.selectList(any()))
                .thenReturn(List.of(resolvedRecord(10L), resolvedRecord(13L)));
        when(scheduleLessonMapper.selectCount(any())).thenReturn(0L);

        LeaveDispatchResult result = service.dispatch(1L, dispatchRequest(13L, 17L), 2L);

        assertThat(result.getResolvedCount()).isEqualTo(1);
        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getTotalLessonCount()).isEqualTo(2);
        verify(operationLogService).log(eq("教师请假"), contains("补派"));
    }

    @Test
    @DisplayName("驳回：1→3 并记录审批人；操作日志异常不影响结果")
    void reject_setsStatusThree_andLogFailureIsolated() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));
        doThrow(new RuntimeException("log down"))
                .when(operationLogService).log(any(), any());

        TeacherLeave rejected = service.reject(1L, 2L, "教学任务冲突");

        assertThat(rejected.getStatus()).isEqualTo(3);
        assertThat(rejected.getAuditorId()).isEqualTo(2L);
        assertThat(rejected.getAuditRemark()).isEqualTo("教学任务冲突");
    }

    @Test
    @DisplayName("审批时操作日志异常不影响已安排的代课结果")
    void approve_logFailureIsolated() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));
        when(scheduleLessonMapper.selectById(10L)).thenReturn(lesson(10L, 4L));
        when(substituteAssignmentService.assign(any(), any(), anyLong(), anyLong()))
                .thenReturn(newLesson(1001L));
        when(scheduleAdjustRequestMapper.selectList(any()))
                .thenReturn(List.of(resolvedRecord(10L)));
        doThrow(new RuntimeException("log down"))
                .when(operationLogService).log(any(), any());

        LeaveDispatchResult result = service.approve(1L, dispatchRequest(10L, 16L), 2L);

        assertThat(result.getResolvedCount()).isEqualTo(1);
        assertThat(result.getStatus()).isEqualTo(2);
    }

    // ==================== 三级候选池 ====================

    @Test
    @DisplayName("候选教师池三级降级：精确课程 → 同学科 → 兜底，排除原教师")
    void affectedLessons_tierDegrade() {
        when(teacherLeaveMapper.selectById(1L)).thenReturn(leave(1L, 4L, 1));
        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(lesson(10L, 4L)));

        User t4 = user(4L, "张老师");
        User t5 = user(5L, "李老师");
        User t16 = user(16L, "周老师");
        User t18 = user(18L, "郑老师");
        when(userMapper.selectList(any())).thenReturn(List.of(t4, t5, t16, t18));

        TeacherCourse tc16 = teacherCourse(16L, 1L);
        TeacherCourse tc18 = teacherCourse(18L, 11L);
        TeacherCourse tc5 = teacherCourse(5L, 2L);
        TeacherCourse tc4 = teacherCourse(4L, 1L);
        when(teacherCourseMapper.selectList(any())).thenReturn(List.of(tc16, tc18, tc5, tc4));

        ClassGroup cg = new ClassGroup();
        cg.setId(1L);
        cg.setCourseId(1L);
        cg.setClassName("美术周末A班");
        when(classGroupMapper.selectBatchIds(any())).thenReturn(List.of(cg));

        Course art = new Course();
        art.setId(1L);
        art.setName("少儿美术启蒙班");
        art.setCategory("美术");
        Course sketch = new Course();
        sketch.setId(11L);
        sketch.setName("素描基础班");
        sketch.setCategory("美术");
        when(courseMapper.selectBatchIds(any())).thenReturn(List.of(art));
        // 按 category=美术 查询仅返回美术类课程（钢琴课程不应出现在同学科集合）
        when(courseMapper.selectList(any())).thenReturn(List.of(art, sketch));

        List<AffectedLessonVO> affected = service.affectedLessons(1L);

        assertThat(affected).hasSize(1);
        List<AffectedLessonVO.CandidateTeacherVO> candidates = affected.get(0).getCandidates();
        assertThat(candidates).extracting(AffectedLessonVO.CandidateTeacherVO::getTeacherId)
                .doesNotContain(4L);
        assertThat(candidates).extracting(AffectedLessonVO.CandidateTeacherVO::getTier)
                .containsExactly(1, 2, 3);
        assertThat(candidates.get(0).getTeacherId()).isEqualTo(16L);
        assertThat(candidates.get(0).getMatchedCourseName()).isEqualTo("少儿美术启蒙班");
        assertThat(candidates.get(1).getTeacherId()).isEqualTo(18L);
        assertThat(candidates.get(1).getTierLabel()).contains("同学科");
        assertThat(candidates.get(2).getTeacherId()).isEqualTo(5L);
        assertThat(candidates.get(2).getTierLabel()).contains("谨慎指定");
    }

    private User user(Long id, String name) {
        User u = new User();
        u.setId(id);
        u.setRealName(name);
        u.setUsername("teacher" + id);
        u.setRoleCode("TEACHER");
        u.setStatus(1);
        return u;
    }

    private TeacherCourse teacherCourse(Long userId, Long courseId) {
        TeacherCourse tc = new TeacherCourse();
        tc.setUserId(userId);
        tc.setCourseId(courseId);
        return tc;
    }
}
