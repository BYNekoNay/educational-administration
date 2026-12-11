package com.pzhu.eduadmin.common.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 批量操作中单条失败明细。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BatchFailure {

    private Long id;

    private String message;
}
