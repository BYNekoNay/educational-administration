package com.pzhu.eduadmin.modules.enrollment.dto;

import lombok.Data;

/** 家长在线阅读并签署电子合同。 */
@Data
public class ContractSignRequest {

    /** 签署人姓名，留空时取当前账号真实姓名/用户名 */
    private String signerName;

    /** 合同版本，留空时取合同已有版本或 v1.0 */
    private String contractVersion;
}
