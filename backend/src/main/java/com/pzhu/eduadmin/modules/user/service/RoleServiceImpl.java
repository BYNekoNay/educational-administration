package com.pzhu.eduadmin.modules.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.user.entity.Permission;
import com.pzhu.eduadmin.modules.user.entity.Role;
import com.pzhu.eduadmin.modules.user.entity.RolePermission;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.PermissionMapper;
import com.pzhu.eduadmin.modules.user.mapper.RoleMapper;
import com.pzhu.eduadmin.modules.user.mapper.RolePermissionMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RoleServiceImpl implements RoleService {

    private final RoleMapper roleMapper;
    private final PermissionMapper permissionMapper;
    private final RolePermissionMapper rolePermissionMapper;
    private final OperationLogService operationLogService;
    private final UserMapper userMapper;

    /** 可选依赖：权限变更递增该角色所有用户 version 后，断开他们的 SSE 长连接。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService;

    private void disconnectRoleUsers(String roleCode) {
        if (notificationService == null || roleCode == null) {
            return;
        }
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .select(User::getId)
                .eq(User::getRoleCode, roleCode));
        if (users == null) {
            return;
        }
        for (User user : users) {
            if (user != null && user.getId() != null) {
                notificationService.disconnect(user.getId());
            }
        }
    }

    /** 角色 → 权限码集合的进程内缓存（初始化过的 final 字段不会被 Lombok 纳入构造器） */
    private final Map<String, Set<String>> permissionCache = new ConcurrentHashMap<>();

    @Override
    public List<Role> listRoles() {
        return roleMapper.selectList(new LambdaQueryWrapper<>());
    }

    @Override
    public Role getRoleById(Long id) {
        Role role = roleMapper.selectById(id);
        if (role == null) {
            throw new BusinessException(404, "角色不存在(id=" + id + ")");
        }
        return role;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Role createRole(String roleCode, String roleName) {
        // 校验角色编码唯一性
        Long count = roleMapper.selectCount(
                new LambdaQueryWrapper<Role>().eq(Role::getRoleCode, roleCode));
        if (count > 0) {
            throw new BusinessException(400, "角色编码 " + roleCode + " 已存在");
        }

        Role role = new Role();
        role.setRoleCode(roleCode);
        role.setRoleName(roleName);
        try {
            roleMapper.insert(role);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(400, "角色编码 " + roleCode + " 已存在");
        }

        // 操作日志
        operationLogService.log("权限管理", "新增角色 " + roleCode + "(" + roleName + ")");

        return role;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateRole(Long id, String roleName) {
        Role role = getRoleById(id);

        // 保护系统内置角色不可修改名称
        if (isSystemRole(role.getRoleCode())) {
            throw new BusinessException(400, "系统内置角色 " + role.getRoleCode() + " 不可修改");
        }

        role.setRoleName(roleName);
        roleMapper.updateById(role);

        // 操作日志
        operationLogService.log("权限管理", "编辑角色 " + role.getRoleCode() + " 名称为 " + roleName);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(Long id) {
        Role role = getRoleById(id);

        // 保护系统内置角色（SUPER_ADMIN / EDU_ADMIN / FINANCE / TEACHER / PARENT）
        if (isSystemRole(role.getRoleCode())) {
            throw new BusinessException(400, "系统内置角色 " + role.getRoleCode() + " 不可删除");
        }

        // 检查角色下是否还有关联用户
        Long userCount = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getRoleCode, role.getRoleCode()));
        if (userCount > 0) {
            throw new BusinessException(409, "该角色下仍有 " + userCount + " 个用户，请先迁移用户后再删除");
        }

        // 级联清除该角色的权限关联
        rolePermissionMapper.delete(new LambdaQueryWrapper<RolePermission>()
                .eq(RolePermission::getRoleCode, role.getRoleCode()));

        // 物理删除角色（绕过 @TableLogic 避免 role_code 唯一键冲突）
        roleMapper.realDeleteByRoleCode(role.getRoleCode());
        // 删除角色后立即清除其权限缓存，避免同名角色重建或旧缓存残留
        permissionCache.remove(role.getRoleCode());

        // 操作日志
        operationLogService.log("权限管理", "删除角色 " + role.getRoleCode() + "(" + role.getRoleName() + ")");
    }

    /** 判断是否为系统内置角色（受保护不可删除） */
    private boolean isSystemRole(String roleCode) {
        return "SUPER_ADMIN".equals(roleCode)
                || "EDU_ADMIN".equals(roleCode)
                || "FINANCE".equals(roleCode)
                || "TEACHER".equals(roleCode)
                || "PARENT".equals(roleCode)
                || "ADMIN".equals(roleCode);
    }

    @Override
    public List<String> getRolePermissions(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return List.of();
        }
        // 角色权限是高频只读数据（每个请求都要校验权限码），用进程内缓存避免逐请求查库。
        // 变更入口唯一（updateRolePermissions），在那里显式失效即可保证"收回权限立即生效"。
        Set<String> cached = permissionCache.get(roleCode);
        if (cached == null) {
            cached = rolePermissionMapper.selectList(
                            new LambdaQueryWrapper<RolePermission>().eq(RolePermission::getRoleCode, roleCode))
                    .stream()
                    .map(RolePermission::getPermissionCode)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toUnmodifiableSet());
            permissionCache.put(roleCode, cached);
        }
        return List.copyOf(cached);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateRolePermissions(String roleCode, List<String> permissionCodes) {
        // 防止 null 导致后续 for 循环 NPE
        if (permissionCodes == null) {
            permissionCodes = java.util.Collections.emptyList();
        }
        // 校验角色是否存在
        Long roleCount = roleMapper.selectCount(
                new LambdaQueryWrapper<Role>().eq(Role::getRoleCode, roleCode));
        if (roleCount == 0) {
            throw new BusinessException(404, "角色 " + roleCode + " 不存在");
        }
        // 校验权限码是否存在于 permission 表
        // 先去重（保序），避免重复权限码导致 validCount<size 误报"权限码不存在"，
        // 以及插入循环产生重复 role_permission 行触发唯一键冲突
        if (permissionCodes != null && !permissionCodes.isEmpty()) {
            permissionCodes = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(permissionCodes));
            Long validCount = permissionMapper.selectCount(
                    new LambdaQueryWrapper<Permission>().in(Permission::getPermissionCode, permissionCodes));
            if (validCount < permissionCodes.size()) {
                throw new BusinessException(400, "部分权限码不存在");
            }
        }
        // 先物理删除旧权限（绕过 @TableLogic，避免逻辑删除行持续占用唯一键导致重建时 409）
        rolePermissionMapper.realDeleteByRoleCode(roleCode);
        // 再批量插入新权限
        for (String code : permissionCodes) {
            RolePermission rp = new RolePermission();
            rp.setRoleCode(roleCode);
            rp.setPermissionCode(code);
            rolePermissionMapper.insert(rp);
        }

        // 权限缓存必须立即失效：否则"收回权限"后下一次请求仍会用旧缓存放行（越权窗口）
        permissionCache.remove(roleCode);

        // 权限变更后递增该角色所有用户的 version，使旧 Token 失效
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getRoleCode, roleCode)
                .setSql("version = version + 1"));
        disconnectRoleUsers(roleCode);

        // 操作日志：修改角色权限
        operationLogService.log("权限管理", "修改角色" + roleCode + "权限，权限数量：" + permissionCodes.size());
    }

    /**
     * INC-147：与 {@link #updateRolePermissions} 共用同一套失效语义（清缓存 + bump token version），
     * 供「删除菜单回收孤儿权限」等绕过本服务直接改 {@code role_permission} 的入口调用。
     */
    @Override
    public int invalidatePermissions(java.util.Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String roleCode : roleCodes) {
            if (roleCode == null || roleCode.isBlank()) {
                continue;
            }
            permissionCache.remove(roleCode);
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getRoleCode, roleCode)
                    .setSql("version = version + 1"));
            disconnectRoleUsers(roleCode);
            count++;
        }
        return count;
    }
}
