package com.pzhu.eduadmin.modules.system.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.system.entity.SysConfig;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 系统业务参数（V27）：复用机构配置权限，不新增菜单。
 */
@RestController
@RequestMapping("/api/admin/configs")
@RequiredArgsConstructor
public class SysConfigController {

    private final SysConfigService sysConfigService;

    @GetMapping
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    public Result<List<SysConfig>> list() {
        return Result.success(sysConfigService.listAll());
    }

    @PutMapping("/{key}")
    @RequireRole("SUPER_ADMIN")
    @RequirePermission("menu:organization")
    public Result<SysConfig> update(@PathVariable String key, @RequestBody Map<String, String> body) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(sysConfigService.updateValue(key, body.get("value"), operatorId));
    }
}
