package com.pzhu.eduadmin.modules.user.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 菜单拖拽排序的单项：菜单 ID 与目标排序值。 */
@Data
public class MenuSortItem {

    @NotNull(message = "菜单ID不能为空")
    private Long id;

    @NotNull(message = "排序值不能为空")
    @Min(value = 0, message = "排序值不能为负数")
    private Integer sortOrder;
}
