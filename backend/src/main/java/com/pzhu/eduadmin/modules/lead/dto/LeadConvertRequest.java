package com.pzhu.eduadmin.modules.lead.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 潜客一键转正请求体（POST /api/edu/leads/{id}/convert） */
@Data
public class LeadConvertRequest {

    /** 是否同步创建一条待审核报名（关联意向课程） */
    private Boolean createEnrollment = false;

    /** 报名意向班级（可选，createEnrollment=true 时生效） */
    private Long classId;

    /** 手机号匹配到多个家长账号时，由操作人明确指定的家长 user_id */
    private Long parentUserId;
}
