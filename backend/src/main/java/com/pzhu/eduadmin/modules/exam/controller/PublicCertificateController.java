package com.pzhu.eduadmin.modules.exam.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.exam.dto.CertificateVerifyVO;
import com.pzhu.eduadmin.modules.exam.service.CertificateVerifyService;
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

    @GetMapping("/verify")
    public Result<CertificateVerifyVO> verify(@RequestParam(required = false) String certNo) {
        return Result.success(certificateVerifyService.verify(certNo));
    }
}
