package com.pzhu.eduadmin.modules.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pzhu.eduadmin.modules.user.entity.Permission;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PermissionMapper extends BaseMapper<Permission> {

    /**
     * INC-132：删除菜单时回收该权限码在各角色上的授权行。
     * {@code role_permission} 没有对应实体（只有 {@code RolePermissionService} 走原生 SQL），
     * 因此这里用一条定向 DELETE，不引入新实体。
     */
    @Delete("DELETE FROM role_permission WHERE permission_code = #{permissionCode}")
    int deleteRolePermissionByCode(@Param("permissionCode") String permissionCode);
}
