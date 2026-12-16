package com.pzhu.eduadmin.modules.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.user.dto.MenuSortItem;
import com.pzhu.eduadmin.modules.user.entity.Menu;
import com.pzhu.eduadmin.modules.user.entity.Permission;
import com.pzhu.eduadmin.modules.user.mapper.MenuMapper;
import com.pzhu.eduadmin.modules.user.mapper.PermissionMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MenuServiceImpl implements MenuService {

    private final MenuMapper menuMapper;
    private final PermissionMapper permissionMapper;
    private final OperationLogService operationLogService;

    /**
     * INC-147：回收角色授权后需要失效 {@code RoleServiceImpl} 的权限缓存，
     * 这里用可选注入（既有单测以 {@code @InjectMocks} 构造本类，缺该 bean 时跳过失效）。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RoleService roleService;

    @Override
    public List<Menu> treeList() {
        // 一次查全表
        List<Menu> all = menuMapper.selectList(
                new LambdaQueryWrapper<Menu>().orderByAsc(Menu::getSortOrder));
        // 按 parentId 分组
        Map<Long, List<Menu>> childrenMap = all.stream()
                .filter(m -> m.getParentId() != null && m.getParentId() > 0)
                .collect(Collectors.groupingBy(Menu::getParentId));
        // 只返回顶级节点，子节点挂在 children 里需要在返回后由前端构建
        // 这里直接返回全部列表，前端通过 parentId 自行构建树
        return all;
    }

    @Override
    public Menu getById(Long id) {
        Menu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BusinessException(404, "菜单不存在(id=" + id + ")");
        }
        return menu;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Menu create(Menu menu) {
        // 若有权限码，校验在 permission 表中存在
        if (menu.getPermissionCode() != null && !menu.getPermissionCode().isBlank()) {
            Long count = permissionMapper.selectCount(
                    new LambdaQueryWrapper<Permission>()
                            .eq(Permission::getPermissionCode, menu.getPermissionCode()));
            if (count == 0) {
                throw new BusinessException(400, "权限码不存在：" + menu.getPermissionCode());
            }
        }
        if (menu.getParentId() == null) menu.setParentId(0L);
        if (menu.getSortOrder() == null) menu.setSortOrder(0);
        if (menu.getVisible() == null) menu.setVisible(1);
        // H1/校验父菜单合法性（存在性 + 非自引用）
        validateParentId(menu.getId(), menu.getParentId());
        menuMapper.insert(menu);

        operationLogService.log("菜单管理", "新增菜单：" + menu.getMenuName());

        return menu;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Menu update(Menu menu) {
        Menu existing = getById(menu.getId());
        if (menu.getPermissionCode() != null && !menu.getPermissionCode().isBlank()
                && !menu.getPermissionCode().equals(existing.getPermissionCode())) {
            Long count = permissionMapper.selectCount(
                    new LambdaQueryWrapper<Permission>()
                            .eq(Permission::getPermissionCode, menu.getPermissionCode()));
            if (count == 0) {
                throw new BusinessException(400, "权限码不存在：" + menu.getPermissionCode());
            }
        }
        // H1/仅在请求携带 parentId 时校验（部分更新不传则不变更父节点），
        // 防止自引用/移到自身子树下形成环（环上菜单从所有侧边栏消失且 delete 递归 StackOverflow 永久无法删除）
        if (menu.getParentId() != null) {
            validateParentId(menu.getId(), menu.getParentId());
        }
        menuMapper.updateById(menu);

        operationLogService.log("菜单管理", "编辑菜单：" + menu.getMenuName());

        return getById(menu.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reorder(List<MenuSortItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(400, "排序列表不能为空");
        }
        if (items.size() > 500) {
            throw new BusinessException(400, "单次排序不能超过500条");
        }
        Set<Long> seen = new HashSet<>();
        for (MenuSortItem item : items) {
            if (item == null || item.getId() == null) {
                throw new BusinessException(400, "菜单ID不能为空");
            }
            if (item.getSortOrder() == null) {
                throw new BusinessException(400, "排序值不能为空");
            }
            if (item.getSortOrder() < 0) {
                throw new BusinessException(400, "排序值不能为负数");
            }
            if (!seen.add(item.getId())) {
                throw new BusinessException(400, "菜单ID重复：" + item.getId());
            }
            if (menuMapper.selectById(item.getId()) == null) {
                throw new BusinessException(404, "菜单不存在(id=" + item.getId() + ")");
            }
        }
        for (MenuSortItem item : items) {
            menuMapper.update(null, new LambdaUpdateWrapper<Menu>()
                    .eq(Menu::getId, item.getId())
                    .set(Menu::getSortOrder, item.getSortOrder())
                    .set(Menu::getUpdateTime, java.time.LocalDateTime.now()));
        }
        operationLogService.log("菜单管理", "拖拽排序菜单：" + items.size() + " 项");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> delete(Long id) {
        Menu menu = getById(id);
        // 递归删除所有子节点，顺带收集被删节点占用的权限码
        Set<String> touchedCodes = new LinkedHashSet<>();
        if (menu.getPermissionCode() != null && !menu.getPermissionCode().isBlank()) {
            touchedCodes.add(menu.getPermissionCode().trim());
        }
        deleteChildren(menu.getId(), new HashSet<>(), touchedCodes);
        // 删除自身
        menuMapper.deleteById(id);

        // INC-132：回收「只被本次删除的菜单引用、且没有其它菜单在用」的权限行与其角色授权。
        // create 强制权限码必须先在 permission 表存在，delete 却只删 sys_menu ——
        // 于是每删一个菜单就留下一批孤儿码（V13 做过一次性清理，但代码缺陷原样保留，仍在持续堆积）。
        Set<String> affectedRoles = new LinkedHashSet<>();
        List<String> revokedCodes = reclaimOrphanPermissions(touchedCodes, affectedRoles);

        // INC-147：role_permission 是在本类里直接 DELETE 的，绕过了 updateRolePermissions 的收口，
        // 而 JwtInterceptor 读的是 RoleServiceImpl 的进程内权限缓存（无 TTL）。不显式失效就会出现
        // 「菜单已删、权限码已回收，接口在缓存命中期间仍放行」的越权窗口，且 token version 不变，
        // 旧 token 继续可用。这里复用角色权限页同一套失效语义（清缓存 + bump version）。
        int invalidatedRoles = 0;
        if (roleService != null && !affectedRoles.isEmpty()) {
            invalidatedRoles = roleService.invalidatePermissions(affectedRoles);
        }

        operationLogService.log("菜单管理", "删除菜单：" + menu.getMenuName()
                + "（含子节点；回收孤儿权限码 " + revokedCodes.size() + " 个"
                + (revokedCodes.isEmpty() ? "" : "：" + String.join(",", revokedCodes))
                + (affectedRoles.isEmpty() ? "" : "，失效角色 " + invalidatedRoles + " 个：" + String.join(",", affectedRoles))
                + "）");
        // INC-133：把「删菜单 ≠ 收回接口权限」这一事实回传给前端展示。
        // 接口鉴权读的是 role_permission，与 sys_menu 完全解耦；本方法只回收「不再被任何菜单引用」的孤儿码，
        // 一个权限码若还被其它菜单挂着（或本来就没菜单挂），对应角色的后端接口依然全通。
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("menuName", menu.getMenuName());
        result.put("revokedPermissionCodes", revokedCodes);
        result.put("revokedRoles", new ArrayList<>(affectedRoles));
        result.put("warning", revokedCodes.isEmpty()
                ? "接口鉴权读的是角色权限表，删菜单只隐藏了入口；该权限码仍被其它菜单引用，对应角色的接口依然可调用，"
                        + "如需收权请到「角色权限」页取消勾选。"
                : "已回收 " + revokedCodes.size() + " 个不再被任何菜单引用的权限码及其角色授权；"
                        + "其余未被回收的，接口鉴权读的是角色权限表而非菜单表，请到「角色权限」页确认并取消勾选。");
        return result;
    }

    /**
     * INC-132：回收孤儿权限。只处理本次删除后不再被任何菜单引用的码，
     * 且跳过目录型/接口型之外的共用码，避免误伤其它功能。
     */
    private List<String> reclaimOrphanPermissions(Set<String> candidateCodes, Set<String> affectedRoles) {
        List<String> revoked = new ArrayList<>();
        if (candidateCodes == null || candidateCodes.isEmpty()) {
            return revoked;
        }
        for (String code : candidateCodes) {
            Long stillUsed = menuMapper.selectCount(new LambdaQueryWrapper<Menu>()
                    .eq(Menu::getPermissionCode, code));
            if (stillUsed != null && stillUsed > 0) {
                continue; // 还有别的菜单在用，不能回收
            }
            Long permRows = permissionMapper.selectCount(new LambdaQueryWrapper<Permission>()
                    .eq(Permission::getPermissionCode, code));
            if (permRows == null || permRows == 0) {
                continue; // 权限表里本来就没有这个码
            }
            permissionMapper.delete(new LambdaQueryWrapper<Permission>()
                    .eq(Permission::getPermissionCode, code));
            revokeRoleGrants(code, affectedRoles);
            revoked.add(code);
        }
        return revoked;
    }

    /** 删除该权限码在各角色上的授权行（role_permission 无实体时按表名直删）。 */
    private void revokeRoleGrants(String permissionCode, Set<String> affectedRoles) {
        try {
            // INC-147：删除前先记下受影响角色，供调用方统一失效鉴权缓存
            if (affectedRoles != null) {
                List<String> roles = permissionMapper.selectRoleCodesByPermissionCode(permissionCode);
                if (roles != null) {
                    roles.stream().filter(java.util.Objects::nonNull).forEach(affectedRoles::add);
                }
            }
            permissionMapper.deleteRolePermissionByCode(permissionCode);
        } catch (Exception e) {
            throw new BusinessException(500, "回收角色授权失败：" + e.getMessage());
        }
    }

    /**
     * H1/校验父菜单合法性。
     * - parentId 为 null/0 视为根节点，放行；
     * - 不允许以自身为父（自引用）；
     * - 父菜单必须存在（selectById 遵循 @TableLogic，逻辑删除的父视为不存在）；
     * - 从候选父节点向上回溯，若经过 menuId 本身，说明是把菜单移到自己的子树下，会形成循环引用，拒绝。
     */
    private void validateParentId(Long menuId, Long parentId) {
        if (parentId == null || parentId == 0L) {
            return;
        }
        if (menuId != null && parentId.equals(menuId)) {
            throw new BusinessException(400, "父菜单不能是菜单自身");
        }
        Menu parent = menuMapper.selectById(parentId);
        if (parent == null) {
            throw new BusinessException(400, "父菜单不存在(id=" + parentId + ")");
        }
        if (menuId != null) {
            Set<Long> visited = new HashSet<>();
            Long cur = parentId;
            while (cur != null && cur != 0L) {
                if (cur.equals(menuId)) {
                    throw new BusinessException(400, "不能将菜单移动到自身或其子菜单下（会形成循环引用）");
                }
                if (!visited.add(cur)) {
                    break; // 安全阀：历史脏数据已成环时避免无限回溯
                }
                Menu m = menuMapper.selectById(cur);
                if (m == null) {
                    break;
                }
                cur = m.getParentId();
            }
        }
    }

    /** 递归删除指定 parentId 的所有子节点（visited 集防止历史脏数据成环导致栈溢出） */
    private void deleteChildren(Long parentId, Set<Long> visited, Set<String> collectedCodes) {
        List<Menu> children = menuMapper.selectList(
                new LambdaQueryWrapper<Menu>().eq(Menu::getParentId, parentId));
        for (Menu child : children) {
            if (!visited.add(child.getId())) continue;
            deleteChildren(child.getId(), visited, collectedCodes);
            if (child.getPermissionCode() != null && !child.getPermissionCode().isBlank()) {
                collectedCodes.add(child.getPermissionCode().trim());
            }
            menuMapper.deleteById(child.getId());
        }
    }
}
