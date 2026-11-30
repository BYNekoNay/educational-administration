package com.pzhu.eduadmin.modules.schedule.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 教师请假单（V22）。
 *
 * <p>状态机：1-待审核 → 2-全部已安排 / 3-已驳回 / 4-部分已安排（可继续补派）/ 5-已关闭（教师撤销）。</p>
 */
@Data
@TableName("teacher_leave")
public class TeacherLeave {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teacherId;

    private LocalDate startDate;

    private LocalDate endDate;

    @Size(max = 500, message = "请假原因长度不能超过500")
    private String reason;

    /** 1=待审核, 2=全部已安排, 3=已驳回, 4=部分已安排, 5=已关闭 */
    private Integer status;

    /** 提交时受影响课次快照（逗号分隔，仅展示；审批时实时重查，不信任此字段） */
    private String snapshotLessonIds;

    private Integer totalLessonCount;

    private Integer resolvedLessonCount;

    private Long auditorId;

    @Size(max = 500, message = "审批备注长度不能超过500")
    private String auditRemark;

    private LocalDateTime lastResolvedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    /** 请假教师姓名（不持久化） */
    @TableField(exist = false)
    private String teacherName;
}
