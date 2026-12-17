package com.pzhu.eduadmin.modules.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.user.entity.Permission;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PermissionMapper extends BaseMapper<Permission> {

    /**
     * INC-132：删除菜单时回收该权限码在各角色上的授权行。
     * {@code role_permission} 没有对应实体（只有 {@code RolePermissionService} 走原生 SQL），
     * 因此这里用一条定向 DELETE，不引入新实体。
     */
    @Delete("DELETE FROM role_permission WHERE permission_code = #{permissionCode}")
    int deleteRolePermissionByCode(@Param("permissionCode") String permissionCode);

    /** 物理删除权限定义：表上有 UNIQUE(permission_code)，软删残留会导致同编码永久无法重建。 */
    @Delete("DELETE FROM permission WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);

    @Delete("DELETE FROM permission WHERE permission_code = #{permissionCode}")
    int physicalDeleteByCode(@Param("permissionCode") String permissionCode);

    /**
     * INC-147：删除授权行**之前**先取受影响角色，供回收后失效鉴权缓存使用
     * （{@code RoleServiceImpl.getRolePermissions} 有进程内缓存，不收口就会出现越权窗口）。
     */
    @Select("SELECT DISTINCT role_code FROM role_permission WHERE permission_code = #{permissionCode}")
    java.util.List<String> selectRoleCodesByPermissionCode(@Param("permissionCode") String permissionCode);
}
