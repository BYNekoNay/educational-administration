package com.pzhu.eduadmin.common.excel;

import com.pzhu.eduadmin.common.BusinessException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Excel 批量导入通用工具（仅 .xlsx）。
 * <p>安全边界：后缀 .xlsx + ZIP/OOXML 魔数（PK\x03\x04）+ 单文件 ≤5MB + 单次 ≤500 有效数据行；
 * 表头与约定不一致直接 400（防止列错位静默写入脏数据）。</p>
 */
public final class ExcelImportUtil {

    public static final int MAX_FILE_SIZE = 5 * 1024 * 1024;
    public static final int MAX_ROWS = 500;
    public static final String XLSX_SUFFIX = ".xlsx";
    private static final byte[] ZIP_MAGIC = {'P', 'K', 0x03, 0x04};

    // DataFormatter 非线程安全，不能在静态字段共享；每次调用在方法内创建局部实例

    private ExcelImportUtil() {
    }

    /** 上传安全校验：后缀、魔数、大小。不通过抛 400。 */
    public static void validateUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "上传文件为空，请选择 .xlsx 文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(400, "文件超过 5MB 上限，请拆分后分批导入");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!name.endsWith(XLSX_SUFFIX)) {
            throw new BusinessException(400, "仅支持 .xlsx 格式文件");
        }
        try (InputStream in = file.getInputStream()) {
            byte[] head = new byte[ZIP_MAGIC.length];
            int read = in.readNBytes(head, 0, head.length);
            if (read < head.length || !java.util.Arrays.equals(head, ZIP_MAGIC)) {
                throw new BusinessException(400, "文件内容不是有效的 xlsx（OOXML）格式");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            throw new BusinessException(400, "文件读取失败：" + e.getMessage());
        }
    }

    /**
     * 打开 workbook 并按表头读取全部有效数据行。
     *
     * @param expectedHeaders 约定表头（顺序一致才允许解析）
     * @return 按表头名 → 单元格文本的行映射列表；rowNum 为 Excel 实际行号（表头=1，数据从 2 起）
     */
    public static List<RowData> readRows(InputStream in, List<String> expectedHeaders) {
        try (XSSFWorkbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet == null || sheet.getRow(0) == null) {
                throw new BusinessException(400, "Excel 缺少表头行，请使用标准模板");
            }
            FormulaEvaluator evaluator = wb.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter();
            validateHeader(sheet, expectedHeaders, formatter, evaluator);

            List<RowData> rows = new ArrayList<>();
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null || isBlankRow(row, expectedHeaders.size(), formatter, evaluator)) {
                    continue;
                }
                Map<String, String> values = new LinkedHashMap<>();
                for (int c = 0; c < expectedHeaders.size(); c++) {
                    values.put(expectedHeaders.get(c), cellText(row, c, formatter, evaluator));
                }
                rows.add(new RowData(r + 1, values));
                if (rows.size() > MAX_ROWS) {
                    throw new BusinessException(400, "单次最多导入 " + MAX_ROWS + " 行数据，请分批导入");
                }
            }
            return rows;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(400, "Excel 解析失败：" + e.getMessage());
        }
    }

    /** 表头逐列比对（去空格后必须完全一致且顺序一致）。 */
    private static void validateHeader(Sheet sheet, List<String> expectedHeaders,
                                       DataFormatter formatter, FormulaEvaluator evaluator) {
        Row header = sheet.getRow(0);
        for (int c = 0; c < expectedHeaders.size(); c++) {
            String actual = cellText(header, c, formatter, evaluator);
            if (!expectedHeaders.get(c).equals(actual)) {
                throw new BusinessException(400,
                        "表头不匹配：第 " + (c + 1) + " 列应为「" + expectedHeaders.get(c)
                                + "」，实际为「" + actual + "」。请下载标准模板后填写");
            }
        }
    }

    /** 生成标准模板：加粗表头 + 1 条示例数据，返回 xlsx 字节流。 */
    public static byte[] buildTemplate(String[] headers, String[] sample) {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("导入模板");
            Font bold = wb.createFont();
            bold.setBold(true);
            org.apache.poi.ss.usermodel.CellStyle headerStyle = wb.createCellStyle();
            headerStyle.setFont(bold);
            org.apache.poi.ss.usermodel.CellStyle textStyle = wb.createCellStyle();
            textStyle.setDataFormat(wb.createDataFormat().getFormat("@")); // 文本格式，防手机号变科学计数

            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, 18 * 256);
            }
            Row sampleRow = sheet.createRow(1);
            for (int i = 0; i < sample.length; i++) {
                Cell cell = sampleRow.createCell(i);
                cell.setCellValue(sample[i]);
                cell.setCellStyle(textStyle);
                // 整列设为文本格式，用户从第 2 行起录入日期/时间/手机号也不会被 Excel 转成数值
                sheet.setDefaultColumnStyle(i, textStyle);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException(500, "模板生成失败：" + e.getMessage());
        }
    }

    private static boolean isBlankRow(Row row, int columns,
                                      DataFormatter formatter, FormulaEvaluator evaluator) {
        for (int c = 0; c < columns; c++) {
            if (!cellText(row, c, formatter, evaluator).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** 单元格统一按显示文本读取（数字/日期/公式皆可），去掉首尾空白。 */
    private static String cellText(Row row, int col,
                                   DataFormatter formatter, FormulaEvaluator evaluator) {
        Cell cell = row.getCell(col);
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return "";
        }
        CellType type = cell.getCellType();
        if (type == CellType.ERROR) {
            throw cellError(row, col, "单元格为错误值");
        }
        CellValue evaluated = null;
        if (type == CellType.FORMULA) {
            try {
                evaluated = evaluator.evaluate(cell);
            } catch (Exception e) {
                throw new BusinessException(400,
                        "第 " + (row.getRowNum() + 1) + " 行第 " + (col + 1)
                                + " 列公式无法计算：" + e.getMessage());
            }
            if (evaluated == null || evaluated.getCellType() == CellType.BLANK) {
                return "";
            }
            if (evaluated.getCellType() == CellType.ERROR) {
                throw cellError(row, col, "公式计算结果为错误值");
            }
            type = evaluated.getCellType();
        }
        // 兼容用户在 Excel 中直接输入日期/时间或公式计算出的日期：
        // 数值型日期单元格统一转 ISO 文本，避免区域格式（2026/12/5、9:00）解析失败
        if (type == CellType.NUMERIC && org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)) {
            double numeric = evaluated != null ? evaluated.getNumberValue() : cell.getNumericCellValue();
            java.time.LocalDateTime ldt = org.apache.poi.ss.usermodel.DateUtil.getLocalDateTime(numeric);
            if (ldt != null) {
                if (ldt.toLocalDate().getYear() <= 1900) {
                    return ldt.getSecond() == 0
                            ? ldt.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                            : ldt.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
                }
                return ldt.toLocalTime().equals(java.time.LocalTime.MIDNIGHT)
                        ? ldt.toLocalDate().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
                        : ldt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            }
        }
        return formatter.formatCellValue(cell, evaluator).trim();
    }

    private static BusinessException cellError(Row row, int col, String reason) {
        return new BusinessException(400,
                "第 " + (row.getRowNum() + 1) + " 行第 " + (col + 1) + " 列" + reason + "，请修正后重新导入");
    }

    /** 一行数据：rowNum 为 Excel 实际行号（表头=1，数据从 2 起）。 */
    public record RowData(int rowNum, Map<String, String> values) {
        public String get(String header) {
            return values.getOrDefault(header, "").trim();
        }
    }
}
