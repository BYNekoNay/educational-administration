package com.pzhu.eduadmin.modules.enrollment.dto;

import lombok.Data;

/** 管理端终止合同。 */
@Data
public class ContractTerminateRequest {

    /** 终止原因（写入备注并留痕） */
    private String reason;
}
