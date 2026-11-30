package com.pzhu.eduadmin.modules.risk.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 风险跟进历史流水（V26）：每次跟进追加一行，保留当时的风险档位/分数快照与结果归因。
 */
@Data
@TableName("student_risk_followup_log")
public class StudentRiskFollowupLog {

    public static final String RESULT_RENEWED = "RENEWED";
    public static final String RESULT_OBSERVING = "OBSERVING";
    public static final String RESULT_TRANSFERRED = "TRANSFERRED";
    public static final String RESULT_REFUNDED = "REFUNDED";
    public static final String RESULT_LOST = "LOST";
    public static final String RESULT_OTHER = "OTHER";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private String riskLevel;

    private Integer riskScore;

    /** 0-待跟进，1-已跟进，2-暂不跟进 */
    private Integer followUpStatus;

    /** RENEWED/OBSERVING/TRANSFERRED/REFUNDED/LOST/OTHER */
    private String resultType;

    private String remark;

    private Long operatorId;

    private LocalDateTime nextFollowUpAt;

    private LocalDateTime createTime;
}
