package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 公开分享课表的单节课（脱敏视图，INC-44）。
 *
 * <p>只暴露家长转给他人「看时间安排」所需的最小字段：日期、起止时间、班级/课程名称。
 * 刻意<b>不包含</b>：leaveStatus（是否请假属于家庭安排隐私）、teacherId/teacherName（原实现
 * 用班级任课教师拼的，代课/调课后会张冠李戴）、classroomId、内部主键 id、考勤待办标记。
 */
@Data
public class PublicScheduleItem {

    private LocalDate lessonDate;

    private LocalTime startTime;

    private LocalTime endTime;

    /** 1待上课 / 2已完成 / 3已取消 / 4已调课：家长需要知道这节还上不上。 */
    private Integer status;

    private String className;

    private String courseName;
}