package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.IpUtil;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.dto.MenuSortItem;
import com.pzhu.eduadmin.modules.user.entity.Menu;
import com.pzhu.eduadmin.modules.user.entity.Permission;
import com.pzhu.eduadmin.modules.user.mapper.MenuMapper;
import com.pzhu.eduadmin.modules.user.mapper.PermissionMapper;
import com.pzhu.eduadmin.modules.user.service.MenuServiceImpl;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("菜单服务 Mock 单元测试")
class MenuServiceMockTest {

    @Mock private MenuMapper menuMapper;
    @Mock private PermissionMapper permissionMapper;
    @Mock private OperationLogService operationLogService;
    @Mock private EntityNameResolver nameResolver;

    @InjectMocks
    private MenuServiceImpl menuService;

    private MockedStatic<IpUtil> ipUtilMock;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Menu.class);
        TableInfoHelper.initTableInfo(asst, Permission.class);
    }

    @BeforeEach
    void setUp() {
        CurrentUserHolder.set(new LoginUser(1L, "admin", "SUPER_ADMIN"));
        ipUtilMock = mockStatic(IpUtil.class);
        ipUtilMock.when(IpUtil::getCurrentIp).thenReturn("127.0.0.1");
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
        if (ipUtilMock != null) ipUtilMock.close();
    }

    @Test
    @DisplayName("获取菜单树列表")
    void treeList_Success() {
        Menu m1 = new Menu();
        m1.setId(1L);
        m1.setMenuName("首页");
        m1.setParentId(0L);
        when(menuMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(m1));

        List<Menu> result = menuService.treeList();

        assertThat(result).hasSize(1);
    }

    @Test
    @DisplayName("按 ID 查询菜单")
    void getById_Found() {
        Menu m = new Menu();
        m.setId(1L);
        m.setMenuName("首页");
        when(menuMapper.selectById(1L)).thenReturn(m);

        assertThat(menuService.getById(1L).getMenuName()).isEqualTo("首页");
    }

    @Test
    @DisplayName("查询不存在的菜单 — 抛出 404")
    void getById_NotFound() {
        when(menuMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> menuService.getById(999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("菜单不存在");
    }

    @Test
    @DisplayName("创建菜单权限码不存在 — 抛出 400")
    void create_PermissionCodeNotFound() {
        Menu m = new Menu();
        m.setMenuName("新菜单");
        m.setPermissionCode("nonexistent");
        when(permissionMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);

        assertThatThrownBy(() -> menuService.create(m))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("权限码不存在");
    }

    @Test
    @DisplayName("创建菜单成功 — 默认值填充并写日志")
    void create_Success() {
        Menu m = new Menu();
        m.setMenuName("新菜单");
        doAnswer(inv -> { inv.getArgument(0, Menu.class).setId(100L); return 1; })
                .when(menuMapper).insert(any(Menu.class));

        Menu result = menuService.create(m);

        assertThat(result.getId()).isEqualTo(100L);
        assertThat(result.getParentId()).isEqualTo(0L);
        assertThat(result.getSortOrder()).isEqualTo(0);
        assertThat(result.getVisible()).isEqualTo(1);
        verify(operationLogService).log(anyString(), anyString());
    }

    @Test
    @DisplayName("更新菜单权限码变更校验")
    void update_PermissionCodeChanged() {
        Menu existing = new Menu();
        existing.setId(10L);
        existing.setMenuName("旧菜单");
        existing.setPermissionCode("old:code");
        when(menuMapper.selectById(10L)).thenReturn(existing);

        Menu m = new Menu();
        m.setId(10L);
        m.setMenuName("新菜单");
        m.setPermissionCode("new:code");
        when(permissionMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(menuMapper.updateById(any(Menu.class))).thenReturn(1);


        Menu result = menuService.update(m);

        assertThat(result.getMenuName()).isEqualTo("旧菜单");
    }

    @Test
    @DisplayName("拖拽排序：逐条更新 sort_order 并记录操作日志")
    void reorder_updatesEachItemAndLogs() {
        Menu m1 = new Menu();
        m1.setId(1L);
        Menu m2 = new Menu();
        m2.setId(2L);
        when(menuMapper.selectById(1L)).thenReturn(m1);
        when(menuMapper.selectById(2L)).thenReturn(m2);
        when(menuMapper.update(any(), any())).thenReturn(1);

        MenuSortItem i1 = new MenuSortItem();
        i1.setId(1L);
        i1.setSortOrder(0);
        MenuSortItem i2 = new MenuSortItem();
        i2.setId(2L);
        i2.setSortOrder(1);

        menuService.reorder(List.of(i1, i2));

        verify(menuMapper, times(2)).update(eq(null),
                any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
        verify(operationLogService).log(eq("菜单管理"), contains("拖拽排序菜单：2 项"));
    }

    @Test
    @DisplayName("拖拽排序：菜单不存在时 404，不产生任何更新")
    void reorder_notFound() {
        when(menuMapper.selectById(99L)).thenReturn(null);
        MenuSortItem item = new MenuSortItem();
        item.setId(99L);
        item.setSortOrder(0);

        assertThatThrownBy(() -> menuService.reorder(List.of(item)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("菜单不存在");
        verify(menuMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("拖拽排序：空列表 400")
    void reorder_emptyRejected() {
        assertThatThrownBy(() -> menuService.reorder(List.of()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("排序列表不能为空");
    }

    @Test
    @DisplayName("删除菜单递归删除子节点并写日志")
    void delete_Success() {
        Menu m = new Menu();
        m.setId(1L);
        m.setMenuName("菜单A");
        when(menuMapper.selectById(1L)).thenReturn(m);

        // deleteChildren: first call returns children, second recursion returns empty
        Menu child = new Menu();
        child.setId(2L);
        when(menuMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(child))
                .thenReturn(Collections.emptyList());
        when(menuMapper.deleteById(anyLong())).thenReturn(1);


        menuService.delete(1L);

        verify(menuMapper, times(2)).deleteById(anyLong());
        verify(operationLogService).log(anyString(), anyString());
    }

    /**
     * INC-133：删除菜单时，已无任何角色绑定的孤儿权限码应回收授权并随返回值提示。
     */
    @Test
    @DisplayName("删除菜单 — 回收孤儿权限并返回提示")
    void delete_reclaimsOrphanPermission() {
        Menu m = new Menu();
        m.setId(5L);
        m.setMenuName("家长评价");
        m.setPermissionCode("menu:evaluation");
        when(menuMapper.selectById(5L)).thenReturn(m);
        when(menuMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());
        when(menuMapper.deleteById(anyLong())).thenReturn(1);
        // 权限表存在该码（第 1 次查询），删除菜单后已无任何角色绑定（第 2 次查询）
        when(permissionMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L, 0L);

        java.util.Map<String, Object> result = menuService.delete(5L);

        verify(permissionMapper).deleteRolePermissionByCode("menu:evaluation");
        assertThat(result.get("revokedPermissionCodes")).isEqualTo(List.of("menu:evaluation"));
        assertThat(String.valueOf(result.get("warning"))).contains("接口鉴权");
    }

    /**
     * INC-147：回收孤儿权限是绕过 updateRolePermissions 直接 DELETE role_permission 的，
     * 若不通知角色服务失效缓存，JwtInterceptor 会在缓存命中期间继续放行已回收的接口。
     */
    @Test
    @DisplayName("INC-147：回收孤儿权限后失效角色权限缓存")
    void delete_reclaimedPermission_invalidatesRoleCache() {
        Menu m = new Menu();
        m.setId(7L);
        m.setMenuName("排课模板");
        m.setPermissionCode("menu:schedule-template");
        when(menuMapper.selectById(7L)).thenReturn(m);
        when(menuMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());
        when(menuMapper.deleteById(anyLong())).thenReturn(1);
        // 权限表存在该码（第 1 次查询），已无其它菜单引用（第 2 次查询）
        when(permissionMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L, 0L);
        when(permissionMapper.selectRoleCodesByPermissionCode("menu:schedule-template"))
                .thenReturn(List.of("EDU_ADMIN", "TEACHER"));

        com.pzhu.eduadmin.modules.user.service.RoleService roleService =
                mock(com.pzhu.eduadmin.modules.user.service.RoleService.class);
        when(roleService.invalidatePermissions(any())).thenReturn(2);
        org.springframework.test.util.ReflectionTestUtils.setField(menuService, "roleService", roleService);

        java.util.Map<String, Object> result = menuService.delete(7L);

        org.mockito.ArgumentCaptor<java.util.Collection<String>> captor =
                org.mockito.ArgumentCaptor.forClass(java.util.Collection.class);
        verify(roleService).invalidatePermissions(captor.capture());
        assertThat(captor.getValue()).containsExactlyInAnyOrder("EDU_ADMIN", "TEACHER");
        assertThat(result.get("revokedRoles")).isEqualTo(List.of("EDU_ADMIN", "TEACHER"));
        assertThat(String.valueOf(result.get("warning"))).contains("已回收");
    }

    @Test
    @DisplayName("创建菜单无权限码 — 跳过校验")
    void create_NoPermissionCode() {        Menu m = new Menu();
        m.setMenuName("无权限菜单");
        doAnswer(inv -> { inv.getArgument(0, Menu.class).setId(100L); return 1; })
                .when(menuMapper).insert(any(Menu.class));

        Menu result = menuService.create(m);

        assertThat(result.getId()).isEqualTo(100L);
        verify(permissionMapper, never()).selectCount(any());
    }
}
