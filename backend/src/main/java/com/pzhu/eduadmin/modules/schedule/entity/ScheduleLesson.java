package com.pzhu.eduadmin.modules.schedule.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Data
@TableName("schedule_lesson")
public class ScheduleLesson {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Long teacherId;

    private Long classroomId;

    private LocalDate lessonDate;

    private LocalTime startTime;

    private LocalTime endTime;

    private Integer status;

    /** 结课时间（V38；撤销结课时清空） */
    private LocalDateTime completeTime;

    /** 结课考勤待补录：0-否 1-是 */
    private Integer attendancePending;

    private Long sourceLessonId;

    /** 课节时段ID（半封闭模式），null 表示自由时间排课 */
    private Long periodId;

    /** 连堂数（1-8），仅 periodId 非空时生效 */
    @Min(value = 1, message = "连堂数不能小于1")
    @Max(value = 8, message = "连堂数不能超过8")
    private Integer periodCount;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 关联名称（不存库）----
    @TableField(exist = false)
    private String className;

    @TableField(exist = false)
    private String teacherName;

    @TableField(exist = false)
    private String classroomName;

    @TableField(exist = false)
    private String courseName;

    /** 请假状态（null=无请假, 1=请假中, 2=已通过） */
    @TableField(exist = false)
    private Integer leaveStatus;

    /** 课程ID（从 class_group.course_id 回查，前端按此分组） */
    @TableField(exist = false)
    private Long courseId;

    /** 时段名称（仅 periodId 非空时填充） */
    @TableField(exist = false)
    private String periodName;
}
