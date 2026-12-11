package com.pzhu.eduadmin.modules.risk.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 流失评分回测明细：一个「学员×班级」样本在基准日的重算结果。
 */
@Data
public class RiskBacktestItemVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 按风险分降序的排名（1 开始） */
    private int rank;

    private Long studentId;
    private String studentName;
    private Long classId;
    private String className;

    /** true=历史退班样本；false=当前在班对照样本 */
    private boolean churned;

    /** 重算基准日：退班样本=退班日；在班样本=今天 */
    private LocalDate referenceDate;

    private Integer riskScore;
    private String riskLevel;

    private Integer f1;
    private Integer f2;
    private Integer f3;
    private Integer f4;
    private Integer f5;

    private LocalDate lastAttendDate;
    private Integer scheduledCount;
    private Integer absentCount;
    private BigDecimal remainingLessons;
    private LocalDate expireDate;
}
