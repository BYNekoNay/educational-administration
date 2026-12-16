package com.pzhu.eduadmin.modules.enrollment.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("enrollment")
public class Enrollment {

    @TableId(type = IdType.AUTO)
    private Long id;

    @NotNull(message = "学员ID不能为空")
    private Long studentId;

    private Long parentUserId;

    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    private Long classId;

    /**
     * 1=待审核, 2=待缴费, 3=已完成, 4=已拒绝, 5=已失效(超时/超期未审核自动关闭), 6=已退费,
     * 7=已撤回(家长主动撤回，INC-71)。
     * 4/5/6/7 为终态：不占班级名额，也不挡住同一学员重新报名。
     */
    private Integer status;

    private Long auditorId;

    private String auditRemark;

    private LocalDateTime holdExpireTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 关联名称（不存库）----
    @TableField(exist = false)
    private String studentName;

    @TableField(exist = false)
    private String parentName;

    @TableField(exist = false)
    private String courseName;

    @TableField(exist = false)
    private String className;

    @TableField(exist = false)
    private String auditorName;

    /** 合同状态（不存库）：SIGNED/PENDING/TERMINATED/NONE，由列表查询批量回填 */
    @TableField(exist = false)
    private String contractStatus;
}
