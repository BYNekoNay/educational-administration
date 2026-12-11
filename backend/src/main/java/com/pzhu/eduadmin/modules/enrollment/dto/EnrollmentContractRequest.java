package com.pzhu.eduadmin.modules.enrollment.dto;

import lombok.Data;

/** 报名合同上传/关联与状态变更请求。 */
@Data
public class EnrollmentContractRequest {

    /** 上传接口返回的受保护文件地址 */
    private String fileUrl;

    /** 展示文件名，留空时从文件归属记录取原始文件名 */
    private String fileName;

    private String remark;

    /** 合同版本（上传时可选，默认 v1.0） */
    private String contractVersion;

    /** 仅状态变更使用：1-待签署，2-已签署，3-已归档 */
    private Integer status;
}
