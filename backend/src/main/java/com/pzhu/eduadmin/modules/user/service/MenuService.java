package com.pzhu.eduadmin.modules.user.service;

import com.pzhu.eduadmin.modules.user.dto.MenuSortItem;
import com.pzhu.eduadmin.modules.user.entity.Menu;

import java.util.List;

public interface MenuService {

    /** 返回树形菜单列表 */
    List<Menu> treeList();

    Menu getById(Long id);

    Menu create(Menu menu);

    Menu update(Menu menu);

    /** 拖拽排序：逐条更新 sort_order 并记录操作日志 */
    void reorder(List<MenuSortItem> items);

    void delete(Long id);
}
