package com.pzhu.eduadmin.modules.schedule.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 教师请假审批/补派请求：逐节指定代课教师（V22）。 */
@Data
public class TeacherLeaveDispatchRequest {

    @NotEmpty(message = "请至少为1节课次指定代课教师")
    @Valid
    private List<Assignment> assignments;

    /** 审批备注（选填） */
    private String remark;

    @Data
    public static class Assignment {

        @NotNull(message = "课次ID不能为空")
        private Long lessonId;

        @NotNull(message = "代课教师不能为空")
        private Long targetTeacherId;
    }
}
