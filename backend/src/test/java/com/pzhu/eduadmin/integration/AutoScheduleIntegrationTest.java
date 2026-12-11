package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleRequest;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleResultVO;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 集成测试：智能排课（真实 DB + schedule_lock 行锁 + 教师单日上限约束）。
 * 验证"星期集合逐日生成""容量筛选""教师单日课次上限跳过候选日"等规则的真实落库行为。
 */
@DisplayName("集成测试：智能排课（真实 DB）")
class AutoScheduleIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private ScheduleService scheduleService;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private ClassroomMapper classroomMapper;

    private Long givenTeacher() {
        User teacher = new User();
        teacher.setUsername("it-teacher-" + System.nanoTime());
        teacher.setPassword("not-used");
        teacher.setRealName("集成教师");
        teacher.setRoleCode("TEACHER");
        teacher.setStatus(1);
        userMapper.insert(teacher);
        return teacher.getId();
    }

    private Long givenClassroom(String name, int capacity) {
        Classroom room = new Classroom();
        room.setName(name);
        room.setCapacity(capacity);
        room.setStatus(1);
        classroomMapper.insert(room);
        return room.getId();
    }

    private AutoScheduleRequest baseRequest(Long classId, Long teacherId, LocalDate firstDay) {
        AutoScheduleRequest request = new AutoScheduleRequest();
        request.setClassId(classId);
        request.setTeacherId(teacherId);
        request.setStartDate(firstDay);
        request.setEndDate(firstDay.plusWeeks(3));
        request.setStartTime(LocalTime.of(10, 0));
        request.setEndTime(LocalTime.of(11, 0));
        request.setWeekdays(List.of(1)); // 每周一
        return request;
    }

    @Test
    @DisplayName("按星期集合逐日生成课次：3 个周一各 1 节，全部落库为待上课")
    void autoScheduleGeneratesLessonsOnMatchingWeekdays() {
        Course course = givenCourse("集成课程-排课", 10, "1500.00");
        ClassGroup classGroup = givenClassGroup(course.getId(), 8);
        Long teacherId = givenTeacher();
        givenClassroom("集成教室-A", 10);

        LocalDate firstMonday = LocalDate.now().plusWeeks(1).with(DayOfWeek.MONDAY);
        AutoScheduleRequest request = baseRequest(classGroup.getId(), teacherId, firstMonday);
        request.setLessonCount(3);

        AutoScheduleResultVO result = scheduleService.autoSchedule(request);
        List<ScheduleLesson> generated = result.getItems().stream()
                .map(AutoScheduleResultVO.Item::getLesson).toList();

        assertThat(result.getRequestedCount()).isEqualTo(3);
        assertThat(result.getGeneratedCount()).isEqualTo(3);
        assertThat(generated).hasSize(3);
        assertThat(generated).extracting(ScheduleLesson::getLessonDate)
                .containsExactly(firstMonday, firstMonday.plusWeeks(1), firstMonday.plusWeeks(2));
        assertThat(generated).allSatisfy(lesson -> assertThat(lesson.getStatus()).isEqualTo(1));
        // 排课依据：容量最省教室 + 无冲突
        assertThat(result.getItems()).allSatisfy(item -> {
            assertThat(item.getReason()).contains("容量最省").contains("集成教室-A").contains("无冲突");
            assertThat(item.getReason()).doesNotContain("顺延");
        });

        // 真实落库：仅本班级 3 条课次
        assertThat(scheduleLessonMapper.selectCount(new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getClassId, classGroup.getId()))).isEqualTo(3);
    }

    @Test
    @DisplayName("教师单日课次上限：已达上限的候选日被跳过，课次顺延到下一个可用日期")
    void autoScheduleRespectsTeacherDailyCap() {
        Course course = givenCourse("集成课程-限排", 10, "1500.00");
        ClassGroup classGroup = givenClassGroup(course.getId(), 8);
        Long teacherId = givenTeacher();
        Long roomId = givenClassroom("集成教室-B", 10);

        LocalDate firstMonday = LocalDate.now().plusWeeks(1).with(DayOfWeek.MONDAY);
        // 教师在该周一已有一节课（其他班级），达到单日上限 1
        ScheduleLesson existing = new ScheduleLesson();
        existing.setClassId(999L);
        existing.setTeacherId(teacherId);
        existing.setClassroomId(roomId);
        existing.setLessonDate(firstMonday);
        existing.setStartTime(LocalTime.of(9, 0));
        existing.setEndTime(LocalTime.of(10, 0));
        existing.setStatus(1);
        scheduleLessonMapper.insert(existing);

        AutoScheduleRequest request = baseRequest(classGroup.getId(), teacherId, firstMonday);
        request.setLessonCount(1);
        request.setMaxLessonsPerDay(1);

        AutoScheduleResultVO result = scheduleService.autoSchedule(request);

        assertThat(result.getItems()).hasSize(1);
        ScheduleLesson generated = result.getItems().get(0).getLesson();
        assertThat(generated.getLessonDate()).isEqualTo(firstMonday.plusWeeks(1));
        // 三种原因之一：教师单日上限顺延
        assertThat(result.getItems().get(0).getReason())
                .contains("教师单日上限已满，顺延1个候选日");
    }

    @Test
    @DisplayName("排课依据：最小教室冲突时自动改选次小教室并给出避开冲突原因")
    void autoScheduleSkipsConflictingRoomAndExplains() {
        Course course = givenCourse("集成课程-避冲突", 10, "1500.00");
        ClassGroup classGroup = givenClassGroup(course.getId(), 8);
        Long teacherId = givenTeacher();
        Long smallRoomId = givenClassroom("集成小教室", 8);
        Long largeRoomId = givenClassroom("集成大教室", 12);

        LocalDate firstMonday = LocalDate.now().plusWeeks(1).with(DayOfWeek.MONDAY);
        // 小教室同一时段已被其他教师/班级占用（只触发教室冲突）
        Long otherTeacherId = givenTeacher();
        ClassGroup otherClass = givenClassGroup(givenCourse("集成课程-占用", 10, "1000.00").getId(), 5);
        ScheduleLesson occupied = new ScheduleLesson();
        occupied.setClassId(otherClass.getId());
        occupied.setTeacherId(otherTeacherId);
        occupied.setClassroomId(smallRoomId);
        occupied.setLessonDate(firstMonday);
        occupied.setStartTime(LocalTime.of(10, 0));
        occupied.setEndTime(LocalTime.of(11, 0));
        occupied.setStatus(1);
        scheduleLessonMapper.insert(occupied);

        AutoScheduleRequest request = baseRequest(classGroup.getId(), teacherId, firstMonday);
        request.setLessonCount(1);

        AutoScheduleResultVO result = scheduleService.autoSchedule(request);

        assertThat(result.getItems()).hasSize(1);
        ScheduleLesson generated = result.getItems().get(0).getLesson();
        assertThat(generated.getClassroomId()).isEqualTo(largeRoomId);
        // 三种原因之一：避开 N 个冲突
        assertThat(result.getItems().get(0).getReason())
                .contains("避开").contains("冲突")
                .contains("集成大教室");
    }
}