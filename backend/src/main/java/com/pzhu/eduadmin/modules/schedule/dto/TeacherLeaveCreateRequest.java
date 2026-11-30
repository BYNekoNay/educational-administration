package com.pzhu.eduadmin.modules.schedule.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 教师提交请假单（V22）。 */
@Data
public class TeacherLeaveCreateRequest {

    @NotNull(message = "请假开始日期不能为空")
    private LocalDate startDate;

    @NotNull(message = "请假结束日期不能为空")
    private LocalDate endDate;

    @NotBlank(message = "请假原因不能为空")
    @Size(max = 500, message = "请假原因长度不能超过500")
    private String reason;
}
