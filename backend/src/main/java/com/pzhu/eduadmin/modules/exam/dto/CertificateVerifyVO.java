package com.pzhu.eduadmin.modules.exam.dto;

import lombok.Data;

import java.time.LocalDate;

/**
 * 证书真伪校验公开响应（仅脱敏信息，不返回学员ID/证书文件等敏感字段）。
 */
@Data
public class CertificateVerifyVO {

    /** 是否为有效证书（状态=已发证且记录存在） */
    private boolean valid;

    /** 有效状态文案：有效 / 无效 */
    private String validStatus;

    /** 学员姓名（脱敏，如 张*明） */
    private String studentName;

    /** 考级项目名称 */
    private String examName;

    /** 考级级别 */
    private String levelName;

    /** 发证日期 */
    private LocalDate issueDate;
}
