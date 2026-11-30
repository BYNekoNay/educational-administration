package com.pzhu.eduadmin.modules.risk.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 跟进状态更新请求（V26 增加结果归因与下次回访）。
 */
@Data
public class FollowUpRequest {

    /** 0-待跟进，1-已跟进，2-暂不跟进 */
    @NotNull(message = "跟进状态不能为空")
    private Integer status;

    /** 跟进备注（可选） */
    private String remark;

    /** 结果归因：RENEWED/OBSERVING/TRANSFERRED/REFUNDED/LOST/OTHER（可选） */
    private String resultType;

    /** 下次回访时间（可选） */
    private LocalDateTime nextFollowUpAt;
}
