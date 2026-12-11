package com.pzhu.eduadmin.modules.exam.dto;

import lombok.Data;

import java.util.List;

/**
 * 考级批量发证请求体：{"signupIds":[1,2]}。
 */
@Data
public class ExamBatchCertificateRequest {

    private List<Long> signupIds;
}
