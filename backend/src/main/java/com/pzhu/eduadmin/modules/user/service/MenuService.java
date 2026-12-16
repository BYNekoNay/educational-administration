package com.pzhu.eduadmin.modules.user.service;

import com.pzhu.eduadmin.modules.user.dto.MenuSortItem;
import com.pzhu.eduadmin.modules.user.entity.Menu;

import java.util.List;
import java.util.Map;

public interface MenuService {

    /** 返回树形菜单列表 */
    List<Menu> treeList();

    Menu getById(Long id);

    Menu create(Menu menu);

    Menu update(Menu menu);

    /** 拖拽排序：逐条更新 sort_order 并记录操作日志 */
    void reorder(List<MenuSortItem> items);

    /**
     * INC-132 / INC-133：删除菜单（含全部子节点）并回收孤儿权限码。
     *
     * @return 回收明细与被删菜单名，含给前端展示的「删菜单不等于收回接口权限」提示
     */
    Map<String, Object> delete(Long id);
}
