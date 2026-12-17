package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.excel.ExcelCellSanitizer;
import com.pzhu.eduadmin.common.excel.ExcelImportUtil;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Excel 导入工具：公式求值、错误值与行数上限")
class ExcelImportUtilTest {

    private static final List<String> HEADERS = List.of("姓名", "日期", "备注");

    private byte[] workbookWithRows(int dataRows, boolean formulaFeatures) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("数据");
            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) {
                header.createCell(i).setCellValue(HEADERS.get(i));
            }
            CellStyle dateStyle = wb.createCellStyle();
            dateStyle.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
            for (int r = 1; r <= dataRows; r++) {
                Row row = sheet.createRow(r);
                if (formulaFeatures && r == 1) {
                    row.createCell(0).setCellFormula("\"张\"&\"三\"");
                    Cell dateCell = row.createCell(1);
                    dateCell.setCellFormula("DATE(2026,12,20)");
                    dateCell.setCellStyle(dateStyle);
                    row.createCell(2).setCellFormula("1+1");
                } else {
                    row.createCell(0).setCellValue("学员" + r);
                    row.createCell(1).setCellValue("2026-12-20");
                    row.createCell(2).setCellValue("备注" + r);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    @DisplayName("公式单元格按计算结果读取，日期公式按 ISO 日期格式化")
    void formulaCellsEvaluated() throws Exception {
        List<ExcelImportUtil.RowData> rows = ExcelImportUtil.readRows(
                new ByteArrayInputStream(workbookWithRows(2, true)), HEADERS);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("姓名")).isEqualTo("张三");
        assertThat(rows.get(0).get("日期")).isEqualTo("2026-12-20");
        assertThat(rows.get(0).get("备注")).isEqualTo("2");
    }

    @Test
    @DisplayName("公式结果为错误值时明确返回 400")
    void formulaErrorRejected() throws Exception {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("数据");
            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) {
                header.createCell(i).setCellValue(HEADERS.get(i));
            }
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("张三");
            row.createCell(1).setCellValue("2026-12-20");
            row.createCell(2).setCellFormula("1/0");
            wb.write(out);
            bytes = out.toByteArray();
        }
        assertThatThrownBy(() -> ExcelImportUtil.readRows(new ByteArrayInputStream(bytes), HEADERS))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("错误值");
    }

    @Test
    @DisplayName("超过 MAX_ROWS 快速失败并提示上限")
    void tooManyRowsRejected() throws Exception {
        byte[] bytes = workbookWithRows(ExcelImportUtil.MAX_ROWS + 1, false);
        assertThatThrownBy(() -> ExcelImportUtil.readRows(new ByteArrayInputStream(bytes), HEADERS))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(String.valueOf(ExcelImportUtil.MAX_ROWS));
    }

    @Test
    @DisplayName("导出文本清洗：公式触发前缀前置单引号")
    void sanitizerPrefixesFormulaTriggers() {
        assertThat(ExcelCellSanitizer.sanitize("=SUM(1,2)")).isEqualTo("'=SUM(1,2)");
        assertThat(ExcelCellSanitizer.sanitize("+1")).isEqualTo("'+1");
        assertThat(ExcelCellSanitizer.sanitize("-1")).isEqualTo("'-1");
        assertThat(ExcelCellSanitizer.sanitize("@cmd")).isEqualTo("'@cmd");
        assertThat(ExcelCellSanitizer.sanitize("\t1")).isEqualTo("'\t1");
        assertThat(ExcelCellSanitizer.sanitize("正常备注")).isEqualTo("正常备注");
        assertThat(ExcelCellSanitizer.sanitize(null)).isEmpty();
    }
}