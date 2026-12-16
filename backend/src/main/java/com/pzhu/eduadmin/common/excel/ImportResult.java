package com.pzhu.eduadmin.common.excel;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Excel 批量导入统一汇总报告（学员导入 / 排课导入共用）。
 * <p>语义：逐行校验，合法行落库、非法行跳过并收集行号与原因；部分成功是预期行为。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImportResult {

    /** 读取到的有效数据行数（不含表头与空白行） */
    private int totalRows;

    /** 成功落库行数 */
    private int successCount;

    /** 失败跳过行数 */
    private int failCount;

    /** 失败明细：rowNum 为 Excel 实际行号（表头=1，数据从 2 起） */
    private List<ImportError> errors = new ArrayList<>();

    /**
     * 逐行回执（INC-93）：成功行也可能带有需要教务知晓的说明，
     * 例如历史日期按「已完成」入库、未指定教室等，避免导入后只看到「成功 N 行」而无从核对。
     */
    private List<ImportNotice> notices = new ArrayList<>();

    public static ImportResult of(int totalRows) {
        ImportResult r = new ImportResult();
        r.setTotalRows(totalRows);
        r.setErrors(new ArrayList());
        r.setNotices(new ArrayList());
        return r;
    }

    public void addError(int rowNum, String reason) {
        errors.add(new ImportError(rowNum, reason));
        failCount++;
    }

    public void addNotice(int rowNum, String note) {
        notices.add(new ImportNotice(rowNum, note));
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ImportNotice {
        /** Excel 实际行号 */
        private int rowNum;
        /** 成功入库但需要知晓的处理说明 */
        private String note;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ImportError {
        /** Excel 实际行号（表头=1，数据从 2 起） */
        private int rowNum;
        /** 失败原因（首个原因，多个冲突时用分号连接） */
        private String reason;
    }
}
