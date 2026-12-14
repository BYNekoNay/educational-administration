package com.pzhu.eduadmin.modules.exam.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.exam.dto.CertificateVerifyVO;
import com.pzhu.eduadmin.modules.exam.service.CertificateVerifyService;
import com.pzhu.eduadmin.security.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 证书真伪校验公开接口。无需登录，已在 WebMvcConfig 中按具体路径放行；
 * 仅返回脱敏信息，编号无效/证书已撤销统一返回 valid=false。
 */
@RestController
@RequestMapping("/api/public/certificates")
@RequiredArgsConstructor
public class PublicCertificateController {

    private final CertificateVerifyService certificateVerifyService;
    private final RateLimitService rateLimitService;

    @GetMapping("/verify")
    public Result<CertificateVerifyVO> verify(@RequestParam(required = false) String certNo,
                                              HttpServletRequest request) {
        // 公开接口按 IP + 证书号前缀限频，避免被批量枚举证书编号
        String prefix = certNo != null && !certNo.isBlank() ? certNo.trim().substring(0, Math.min(4, certNo.trim().length())) : "empty";
        String key = "cert:verify:" + request.getRemoteAddr() + ":" + prefix;
        if (!rateLimitService.tryAcquire(key, 10)) {
            CertificateVerifyVO denied = new CertificateVerifyVO();
            denied.setValid(false);
            denied.setValidStatus("无效");
            return Result.success(denied);
        }
        return Result.success(certificateVerifyService.verify(certNo));
    }
}
