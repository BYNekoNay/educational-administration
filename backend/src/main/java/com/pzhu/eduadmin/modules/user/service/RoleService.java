package com.pzhu.eduadmin.modules.user.service;

import com.pzhu.eduadmin.modules.user.entity.Permission;
import com.pzhu.eduadmin.modules.user.entity.Role;

import java.util.List;

public interface RoleService {

    List<Role> listRoles();

    Role getRoleById(Long id);

    Role createRole(String roleCode, String roleName);

    void updateRole(Long id, String roleName);

    void deleteRole(Long id);

    List<String> getRolePermissions(String roleCode);

    void updateRolePermissions(String roleCode, List<String> permissionCodes);

    /**
     * INC-147：外部（如删除菜单回收孤儿权限）直接改动 {@code role_permission} 后，
     * 必须调用本方法让 {@code getRolePermissions} 的进程内缓存失效并递增该角色用户的
     * token version，否则 {@code JwtInterceptor} 在缓存 TTL 内仍按旧权限放行（越权窗口）。
     *
     * @return 实际被回收的角色数
     */
    int invalidatePermissions(java.util.Collection<String> roleCodes);
}
