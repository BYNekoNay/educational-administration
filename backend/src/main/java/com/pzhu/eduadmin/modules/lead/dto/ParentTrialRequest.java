package com.pzhu.eduadmin.modules.lead.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 家长 H5 试听预约请求体（POST /api/parent/trials） */
@Data
public class ParentTrialRequest {

    @NotNull(message = "试听课程不能为空")
    private Long courseId;

    @NotBlank(message = "学员姓名不能为空")
    @Size(max = 50, message = "学员姓名长度不能超过50")
    private String studentName;

    /** 家长姓名（缺省取登录家长实名） */
    @Size(max = 50, message = "家长姓名长度不能超过50")
    private String parentName;

    /** 联系电话（缺省取登录家长登记手机号） */
    private String parentPhone;

    /** 期望试听日期 */
    private LocalDate preferredDate;

    @Size(max = 255, message = "备注长度不能超过255")
    private String remark;
}
