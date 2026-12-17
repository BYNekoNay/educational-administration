package com.pzhu.eduadmin.common.excel;

/**
 * Excel 文本单元格输出清洗，防公式注入（CSV/Excel Injection）。
 *
 * <p>用户可控文本（姓名、备注、作废原因等）若以 {@code = + - @} 或前导
 * {@code \t} / {@code \r} 开头，Excel 打开时可能被当作公式执行。统一前置单引号
 * 使其按普通文本展示。</p>
 */
public final class ExcelCellSanitizer {

    private ExcelCellSanitizer() {
    }

    /** null 归一为空串；命中公式触发前缀时前置单引号。 */
    public static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return value == null ? "" : value;
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }
}