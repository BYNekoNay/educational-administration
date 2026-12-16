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

    /**
     * INC-135（批量生成成长报告专用）：本周期内已处于「已发布」状态的报告条数。
     * 已发布报告不会被批量生成静默撤回，前端据此数量做二次确认；其他批量接口不设置该字段（恒为 0）。
     */
    private int publishedCount;

    private List<BatchFailure> failures = new ArrayList<>();

    public void success() {
        successCount++;
    }

    public void fail(Long id, String message) {
        failCount++;
        failures.add(new BatchFailure(id, message));
    }
}
