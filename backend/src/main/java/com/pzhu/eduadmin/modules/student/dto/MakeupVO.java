package com.pzhu.eduadmin.modules.student.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 补课安排展示 VO（管理端分页 / 家长端列表 / 家长通知共用） */
@Data
public class MakeupVO {

    private Long id;

    private Long leaveRequestId;

    private Long studentId;

    private String studentName;

    private String courseName;

    /** 目标课次信息 */
    private Long targetScheduleId;

    private Long classId;

    private String className;

    private String teacherName;

    private Long classroomId;

    private String classroomName;

    private LocalDate targetDate;

    private LocalTime startTime;

    private LocalTime endTime;

    /** 0-已预约待补课，1-已完成补课，2-已取消 */
    private Integer status;

    private String remark;

    private LocalDateTime completedAt;

    /** 完成补课操作人（教师/教务 ID） */
    private Long completedBy;

    /** 原请假日期（教师点名页展示用） */
    private LocalDate originalLessonDate;

    private LocalDateTime createdAt;
}
