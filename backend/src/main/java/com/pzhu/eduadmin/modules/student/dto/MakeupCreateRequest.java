package com.pzhu.eduadmin.modules.student.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 补课安排请求体（POST /api/edu/makeups） */
@Data
public class MakeupCreateRequest {

    /** 已批准的请假记录 */
    @NotNull(message = "请假记录ID不能为空")
    private Long leaveRequestId;

    /** 插班补课的目标课次（同课程未来课次） */
    @NotNull(message = "目标课次ID不能为空")
    private Long targetScheduleId;

    @Size(max = 255, message = "备注长度不能超过255")
    private String remark;
}
