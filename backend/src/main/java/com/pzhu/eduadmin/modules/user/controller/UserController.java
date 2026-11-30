package com.pzhu.eduadmin.modules.user.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.user.dto.CreateUserRequest;
import com.pzhu.eduadmin.modules.user.dto.UpdateUserRequest;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.service.UserService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 用户增删改查、启用禁用。对应 docs/11-后端开发详细文档.md §2。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN"})
@RequirePermission({"menu:user"})
public class UserController {

    private final UserService userService;

    @GetMapping
    public Result<PageResult<User>> list(PageQuery query) {
        return Result.success(PageResult.of(userService.pageUsers(
                (int) query.getPageNum(), (int) query.getPageSize(), query.getKeyword(),
                query.getSortField(), query.getSortOrder())));
    }

    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        if (status != 0 && status != 1) {
            throw new BusinessException(400, "状态值仅支持 0-禁用 或 1-启用");
        }
        userService.updateUserStatus(id, status);
        return Result.success();
    }

    /**
     * 解除登录失败锁定（清 Redis 用户维度计数，超管专用）。
     * 类级 @RequireRole 已限定 SUPER_ADMIN。
     */
    @PutMapping("/{id}/unlock")
    public Result<Boolean> unlock(@PathVariable Long id) {
        return Result.success(userService.unlockLoginLock(id));
    }

    @PostMapping
    public Result<User> create(@Valid @RequestBody CreateUserRequest request) {
        return Result.success(userService.createUser(request));
    }

    @PutMapping("/{id}")
    public Result<User> update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request) {
        return Result.success(userService.updateUser(id, request));
    }

    @PutMapping("/{id}/password")
    public Result<Void> resetPassword(@PathVariable Long id, @RequestBody java.util.Map<String, String> body) {
        String newPassword = body.get("newPassword");
        if (newPassword == null || newPassword.isBlank()) {
            throw new BusinessException(400, "新密码不能为空");
        }
        userService.resetPassword(id, newPassword);
        return Result.success();
    }

    /**
     * 显式声明不支持删除（「停用即删除」口径，见 docs/09-接口规范.md §2）。
     * 无此方法时 Spring 返回 405「请使用 [PUT]」，业务语义不清且验收反复撞线；
     * 显式 400 提示让接口自解释。
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        throw new BusinessException(400, "用户不支持删除，请使用启用/停用功能（PUT /" + id + "/status）");
    }
}
