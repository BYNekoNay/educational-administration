package com.pzhu.eduadmin.modules.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/** PUT /api/admin/menus/reorder 请求体：{"items":[{"id":1,"sortOrder":0}]}。 */
@Data
public class MenuReorderRequest {

    @Valid
    @NotEmpty(message = "排序列表不能为空")
    private List<MenuSortItem> items;
}
