package com.pzhu.eduadmin.modules.evaluation.controller;

import com.pzhu.eduadmin.common.IpUtil;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.evaluation.dto.PublicScheduleShareVO;
import com.pzhu.eduadmin.modules.evaluation.service.ScheduleShareService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 免登录课表分享访问（JwtInterceptor 已排除该路径）。 */
@RestController
@RequestMapping("/api/public/schedule-shares")
@RequiredArgsConstructor
public class PublicScheduleShareController {

    private final ScheduleShareService shareService;

    @GetMapping("/{token}")
    public Result<PublicScheduleShareVO> view(@PathVariable String token, HttpServletRequest request) {
        return Result.success(shareService.publicView(token, IpUtil.getClientIp(request)));
    }
}
