package com.pzhu.eduadmin.common.dto;

import lombok.Data;

import java.util.List;

/**
 * 通用批量操作请求体：{"ids":[1,2,3]}。
 */
@Data
public class BatchIdsRequest {

    private List<Long> ids;
}
