package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 阶梯课时包（V23）。 */
@Data
@TableName("course_package")
public class CoursePackage {

    @TableId(type = IdType.AUTO)
    private Long id;

    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    @Size(max = 50, message = "套餐名称不能超过50字")
    private String name;

    /** 购买课时（不含赠课） */
    @NotNull(message = "购买课时不能为空")
    @DecimalMin(value = "0.01", message = "购买课时必须大于0")
    private BigDecimal lessonCount;

    @NotNull(message = "套餐价格不能为空")
    @DecimalMin(value = "0.01", message = "套餐价格必须大于0")
    private BigDecimal price;

    /** 包内固定赠课 */
    @DecimalMin(value = "0", message = "赠送课时不能为负数")
    private BigDecimal giftLessons;

    /** 1-在售，0-停售 */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    /** 课程名称（不持久化） */
    @TableField(exist = false)
    private String courseName;
}
