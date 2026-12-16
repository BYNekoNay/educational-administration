package com.pzhu.eduadmin.modules.exam.dto;

import lombok.Data;

import java.util.List;

/**
 * 考级批量发证请求体：{"signupIds":[1,2],"certificateFileUrl":"/api/files/xxx"}。
 */
@Data
public class ExamBatchCertificateRequest {

    private List<Long> signupIds;

    /**
     * INC-143：批量入口允许传入一个统一的证书电子文件（本系统 /api/files/ 上传路径）。
     *
     * <p>原批量入口第三个参数恒为 null，即「只发编号、不发文件」，但家长通知文案却承诺
     * 「可查看或下载电子证书」，家长点进去必然 404。现在两种形态都支持：
     * 传了文件就按「证书已可下载」通知，没传就按「证书编号已生成、电子文件待上传」通知。</p>
     */
    private String certificateFileUrl;
}
