package com.pzhu.eduadmin.modules.exam.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("exam_level")
public class ExamLevel {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String levelName;

    private LocalDate examDate;

    /**
     * 考级报名费：INC-142 定性为「纯登记参考字段」。
     *
     * <p>该值不会生成应收单、不会进入 payment_record / 财务报表，也不参与任何欠费计算——
     * 本期考级业务上就是不收费，费用字段只为兼容历史数据保留。若将来考级真要收费，
     * 必须另走财务模块（应收/缴费/退费）而不是直接读这里，否则必然出现「系统账上没有这笔钱」的漏单。</p>
     */
    private BigDecimal fee;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
