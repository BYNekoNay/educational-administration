package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.dto.MakeupCreateRequest;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.service.MakeupServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 补课安排（V18）单元测试：请假校验/重复预约/跨课程/过期课次/冲突检测/流转/越权。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("请假后补课预约闭环")
class MakeupServiceTest {

    @Mock private MakeupLessonMapper makeupLessonMapper;
    @Mock private LeaveRequestMapper leaveRequestMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassroomMapper classroomMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private EntityNameResolver nameResolver;

    private MakeupServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, MakeupLesson.class);
        TableInfoHelper.initTableInfo(asst, LeaveRequest.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, ClassGroup.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, Classroom.class);
    }

    @BeforeEach
    void setUp() {
        service = new MakeupServiceImpl(makeupLessonMapper, leaveRequestMapper,
                scheduleLessonMapper, classGroupMapper, classroomMapper,
                classStudentMapper, parentStudentMapper, nameResolver,
                org.mockito.Mockito.mock(com.pzhu.eduadmin.modules.statistics.service.OperationLogService.class));
        lenient().when(nameResolver.getStudentName(5L)).thenReturn("刘子轩");
        lenient().when(nameResolver.getCourseName(7L)).thenReturn("主持表演");
        lenient().when(nameResolver.getUserDisplayName(18L)).thenReturn("主持老师");

        // 已批准请假：学员 5，关联课次 10（班级 100 → 课程 7）
        LeaveRequest leave = new LeaveRequest();
        leave.setId(1L);
        leave.setStudentId(5L);
        leave.setScheduleId(10L);
        leave.setStatus(2);
        lenient().when(leaveRequestMapper.selectById(1L)).thenReturn(leave);
        // 原课次 → 班级 100 → 课程 7
        ScheduleLesson original = new ScheduleLesson();
        original.setId(10L);
        original.setClassId(100L);
        lenient().when(scheduleLessonMapper.selectById(10L)).thenReturn(original);
        ClassGroup originalClass = new ClassGroup();
        originalClass.setId(100L);
        originalClass.setCourseId(7L);
        lenient().when(classGroupMapper.selectById(100L)).thenReturn(originalClass);
        // 目标课次 50：班级 200 → 课程 7，未来待上课
        ScheduleLesson target = new ScheduleLesson();
        target.setId(50L);
        target.setClassId(200L);
        target.setLessonDate(LocalDate.now().plusDays(5));
        target.setStartTime(LocalTime.of(14, 0));
        target.setEndTime(LocalTime.of(15, 30));
        target.setStatus(1);
        target.setClassroomId(3L);
        lenient().when(scheduleLessonMapper.selectById(50L)).thenReturn(target);
        ClassGroup targetClass = new ClassGroup();
        targetClass.setId(200L);
        targetClass.setCourseId(7L);
        targetClass.setClassName("主持B班");
        targetClass.setTeacherId(18L);
        lenient().when(classGroupMapper.selectById(200L)).thenReturn(targetClass);
        Classroom room = new Classroom();
        room.setId(3L);
        room.setName("主持教室");
        lenient().when(classroomMapper.selectById(3L)).thenReturn(room);
        // 无有效补课
        lenient().when(makeupLessonMapper.selectCount(any())).thenReturn(0L);
        // 学员在班：班级 100（源班，排除目标班 200）
        ClassStudent active = new ClassStudent();
        active.setClassId(100L);
        active.setStudentId(5L);
        active.setStatus(1);
        lenient().when(classStudentMapper.selectList(any())).thenReturn(List.of(active));
        // 无其他班冲突课次
        lenient().when(scheduleLessonMapper.selectList(any())).thenReturn(List.of());
        lenient().when(makeupLessonMapper.insert(any(MakeupLesson.class))).thenReturn(1);
    }

    private MakeupCreateRequest request() {
        MakeupCreateRequest r = new MakeupCreateRequest();
        r.setLeaveRequestId(1L);
        r.setTargetScheduleId(50L);
        return r;
    }

    // ==================== 安排补课 ====================

    @Test
    @DisplayName("安排补课成功：落库待补课（status=0）并返回候选课次信息")
    void createMakeup_success() {
        MakeupVO vo = service.createMakeup(request(), 2L);

        verify(makeupLessonMapper).insert(any(MakeupLesson.class));
        assertThat(vo.getStatus()).isEqualTo(0);
        assertThat(vo.getTargetDate()).isEqualTo(LocalDate.now().plusDays(5));
        assertThat(vo.getClassName()).isEqualTo("主持B班");
        assertThat(vo.getTeacherName()).isEqualTo("主持老师");
        assertThat(vo.getClassroomName()).isEqualTo("主持教室");
    }

    @Test
    @DisplayName("未批准的请假（待审核）：409")
    void createMakeup_rejectUnapprovedLeave() {
        LeaveRequest pending = new LeaveRequest();
        pending.setId(1L);
        pending.setStudentId(5L);
        pending.setStatus(1);
        when(leaveRequestMapper.selectById(1L)).thenReturn(pending);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已批准的请假记录");
    }

    @Test
    @DisplayName("已存在待补课安排（重复预约）：409 且不落库")
    void createMakeup_rejectDuplicateActive() {
        when(makeupLessonMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已存在待补课安排");
        verify(makeupLessonMapper, never()).insert(any(MakeupLesson.class));
    }

    @Test
    @DisplayName("同一请假已完成补课：再次安排 409")
    void createMakeup_rejectCompleted() {
        // 第一次 count 查待补课=0，第二次 count 查已完成=1
        when(makeupLessonMapper.selectCount(any())).thenReturn(0L, 1L);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该请假已完成补课，不可重复安排");
        verify(makeupLessonMapper, never()).insert(any(MakeupLesson.class));
    }

    @Test
    @DisplayName("目标课次跨课程：409")
    void createMakeup_rejectCrossCourse() {
        ClassGroup otherCourse = new ClassGroup();
        otherCourse.setId(200L);
        otherCourse.setCourseId(99L);
        when(classGroupMapper.selectById(200L)).thenReturn(otherCourse);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("同一课程");
    }

    @Test
    @DisplayName("目标课次已过期：409")
    void createMakeup_rejectPastTarget() {
        ScheduleLesson past = new ScheduleLesson();
        past.setId(50L);
        past.setClassId(200L);
        past.setLessonDate(LocalDate.now().minusDays(1));
        past.setStatus(1);
        when(scheduleLessonMapper.selectById(50L)).thenReturn(past);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未来课次");
    }

    @Test
    @DisplayName("目标课次为今天且开始时间已过：400（A1 时间公共件，INC-60）")
    void createMakeup_rejectTargetStartedToday() {
        ScheduleLesson target = new ScheduleLesson();
        target.setId(50L);
        target.setClassId(200L);
        target.setLessonDate(LocalDate.now());
        target.setStartTime(LocalTime.of(0, 0)); // 当天凌晨已过 → 课已上完
        target.setEndTime(LocalTime.of(1, 30));
        target.setStatus(1);
        target.setClassroomId(3L);
        when(scheduleLessonMapper.selectById(50L)).thenReturn(target);

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("目标课次的开始时间已过");
        verify(makeupLessonMapper, never()).insert(any(MakeupLesson.class));
    }

    @Test
    @DisplayName("学员其他班级时段冲突：409 且不落库")
    void createMakeup_rejectConflict() {
        ScheduleLesson conflicting = new ScheduleLesson();
        conflicting.setId(600L);
        conflicting.setClassId(100L);
        conflicting.setLessonDate(LocalDate.now().plusDays(5));
        conflicting.setStartTime(LocalTime.of(14, 30));
        conflicting.setEndTime(LocalTime.of(16, 0));
        conflicting.setStatus(1);
        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(conflicting));

        assertThatThrownBy(() -> service.createMakeup(request(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("时段与学员其他班级课次冲突");
        verify(makeupLessonMapper, never()).insert(any(MakeupLesson.class));
    }

    // ==================== 完成与取消 ====================

    @Test
    @DisplayName("标记完成：CAS 0→1，不做课时增减（请假口径不扣课）")
    void completeMakeup_success() {
        MakeupLesson makeup = new MakeupLesson();
        makeup.setId(9L);
        makeup.setStudentId(5L);
        makeup.setCourseId(7L);
        makeup.setTargetScheduleId(50L);
        makeup.setStatus(0);
        when(makeupLessonMapper.selectById(9L)).thenReturn(makeup);
        when(makeupLessonMapper.update(any(), any())).thenReturn(1);
        // INC-57：完成前置校验要求目标课次已开始 + 学员仍在读
        ScheduleLesson target = new ScheduleLesson();
        target.setId(50L);
        target.setClassId(100L);
        target.setLessonDate(LocalDate.now().minusDays(1));
        when(scheduleLessonMapper.selectById(50L)).thenReturn(target);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        MakeupVO vo = service.completeMakeup(9L, 2L);

        assertThat(vo.getStatus()).isEqualTo(1);
        assertThat(vo.getCompletedAt()).isNotNull();
        assertThat(vo.getCompletedBy()).isEqualTo(2L);
        // 不触发任何课时账户写入（无 lessonAccountMapper 依赖即证明）
    }

    @Test
    @DisplayName("非待补课记录不可标记完成：409")
    void completeMakeup_rejectNotPending() {
        MakeupLesson done = new MakeupLesson();
        done.setId(9L);
        done.setStatus(1);
        when(makeupLessonMapper.selectById(9L)).thenReturn(done);

        assertThatThrownBy(() -> service.completeMakeup(9L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅待补课记录可标记完成");
    }

    @Test
    @DisplayName("取消补课：CAS 0→2")
    void cancelMakeup_success() {
        MakeupLesson makeup = new MakeupLesson();
        makeup.setId(9L);
        makeup.setStudentId(5L);
        makeup.setCourseId(7L);
        makeup.setTargetScheduleId(50L);
        makeup.setStatus(0);
        when(makeupLessonMapper.selectById(9L)).thenReturn(makeup);
        when(makeupLessonMapper.update(any(), any())).thenReturn(1);

        MakeupVO vo = service.cancelMakeup(9L, 2L);
        assertThat(vo.getStatus()).isEqualTo(2);
    }

    // ==================== 家长端 ====================

    @Test
    @DisplayName("家长查补课安排：非绑定家长越权 403")
    void parentMakeups_forbidden() {
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.getParentMakeups(99L, 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问");
    }

    @Test
    @DisplayName("候选课次：返回同课程未来课次（含班级/教师/教室标注）")
    void candidates_returnsFutureLessons() {
        // candidates 用 classGroupMapper.selectList（同课程班级）而非 selectById
        ClassGroup group200 = new ClassGroup();
        group200.setId(200L);
        group200.setCourseId(7L);
        group200.setClassName("主持B班");
        group200.setTeacherId(18L);
        when(classGroupMapper.selectList(any())).thenReturn(List.of(group200));
        ScheduleLesson future = new ScheduleLesson();
        future.setId(50L);
        future.setClassId(200L);
        future.setLessonDate(LocalDate.now().plusDays(5));
        future.setStartTime(LocalTime.of(14, 0));
        future.setEndTime(LocalTime.of(15, 30));
        future.setStatus(1);
        future.setClassroomId(3L);
        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(future));

        List<MakeupVO> vos = service.candidates(1L);

        assertThat(vos).hasSize(1);
        assertThat(vos.get(0).getTargetScheduleId()).isEqualTo(50L);
        assertThat(vos.get(0).getTargetDate()).isEqualTo(LocalDate.now().plusDays(5));
        assertThat(vos.get(0).getClassName()).isEqualTo("主持B班");
    }
}
