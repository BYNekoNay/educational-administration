package com.pzhu.eduadmin.modules.user.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.user.dto.MenuReorderRequest;
import com.pzhu.eduadmin.modules.user.entity.Menu;
import com.pzhu.eduadmin.modules.user.service.MenuService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 系统菜单树管理。仅超级管理员可操作。
 */
@RestController
@RequestMapping("/api/admin/menus")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN"})
@RequirePermission({"menu:menu"})
public class MenuController {

    private final MenuService menuService;

    /** 返回树形结构：顶级节点包含 children */
    @GetMapping("/tree")
    public Result<List<Map<String, Object>>> tree() {
        List<Menu> all = menuService.treeList();
        // 构建树形结构
        Map<Long, List<Map<String, Object>>> childrenMap = new HashMap<>();
        List<Map<String, Object>> topNodes = new ArrayList<>();

        for (Menu m : all) {
            Map<String, Object> node = toMap(m);
            // null parentId 归入顶层（0）
            Long pid = m.getParentId() == null ? 0L : m.getParentId();
            childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(node);
        }

        for (Map.Entry<Long, List<Map<String, Object>>> entry : childrenMap.entrySet()) {
            for (Map<String, Object> node : entry.getValue()) {
                Long id = ((Number) node.get("id")).longValue();
                List<Map<String, Object>> children = childrenMap.get(id);
                if (children != null) {
                    node.put("children", children);
                }
            }
        }

        return Result.success(childrenMap.getOrDefault(0L, Collections.emptyList()));
    }

    @GetMapping("/{id}")
    public Result<Menu> getById(@PathVariable Long id) {
        // 不存在时返回 404 而非 200/null
        Menu menu = menuService.getById(id);
        if (menu == null) {
            throw new BusinessException(404, "菜单不存在");
        }
        return Result.success(menu);
    }

    @PostMapping
    public Result<Menu> create(@Valid @RequestBody Menu menu) {
        // Mass assignment protection: strip server-controlled fields
        menu.setId(null);
        menu.setIsDeleted(null);
        menu.setCreateTime(null);
        menu.setUpdateTime(null);
        return Result.success(menuService.create(menu));
    }

    @PutMapping("/{id}")
    public Result<Menu> update(@PathVariable Long id, @Valid @RequestBody Menu menu) {
        menu.setId(id);
        // Mass assignment protection: strip server-controlled fields
        menu.setIsDeleted(null);
        menu.setCreateTime(null);
        menu.setUpdateTime(null);
        return Result.success(menuService.update(menu));
    }

    /** 拖拽排序：批量更新 sort_order，权限与菜单 CRUD 一致（menu:menu）。 */
    @PutMapping("/reorder")
    public Result<Void> reorder(@Valid @RequestBody MenuReorderRequest request) {
        menuService.reorder(request == null ? null : request.getItems());
        return Result.success();
    }

    @DeleteMapping("/{id}")
    public Result<Map<String, Object>> delete(@PathVariable Long id) {
        // INC-133：把回收结果与「删菜单 ≠ 收回接口权限」的提示回给前端，
        // 避免运营把删除入口当成收权手段、留下无声的越权面
        return Result.success(menuService.delete(id));
    }

    private Map<String, Object> toMap(Menu m) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", m.getId());
        map.put("parentId", m.getParentId());
        map.put("menuName", m.getMenuName());
        map.put("icon", m.getIcon());
        map.put("path", m.getPath());
        map.put("permissionCode", m.getPermissionCode());
        map.put("sortOrder", m.getSortOrder());
        map.put("visible", m.getVisible());
        return map;
    }
}
