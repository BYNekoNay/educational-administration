package com.pzhu.eduadmin.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量操作统一结果：{successCount, failCount, failures:[{id,message}]}。
 * 逐条独立处理，单条失败不影响其他记录。
 */
@Data
public class BatchResult {

    private int successCount;

    private int failCount;

    private List<BatchFailure> failures = new ArrayList<>();

    public void success() {
        successCount++;
    }

    public void fail(Long id, String message) {
        failCount++;
        failures.add(new BatchFailure(id, message));
    }
}
