package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.excel.ExcelImportUtil;
import com.pzhu.eduadmin.common.excel.ImportResult;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 学员 Excel 批量导入（V3 批次）。
 * <p>模板列对齐 Student 实体真实字段：姓名、性别、出生日期、学校、联系手机号。
 * 学员导入仅创建档案（status=1 在读），不代建家长账号与班级绑定——家长绑定与报名走既有页面流程，
 * 避免"批量导入即代客开户"的安全边界模糊。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentImportService {

    public static final List<String> HEADERS =
            List.of("姓名", "性别", "出生日期", "学校", "联系手机号");
    private static final String[] SAMPLE = {"张小明", "男", "2015-06-01", "市第一小学", "13800000001"};

    private final StudentMapper studentMapper;

    /** 生成标准导入模板（加粗表头 + 1 条示例行）。 */
    public byte[] generateTemplate() {
        return ExcelImportUtil.buildTemplate(HEADERS.toArray(new String[0]), SAMPLE);
    }

    /** 批量导入：合法行落库（默认在读），非法行记录行号与原因跳过。 */
    @Transactional(rollbackFor = Exception.class)
    public ImportResult importStudents(MultipartFile file) {
        ExcelImportUtil.validateUpload(file);
        List<ExcelImportUtil.RowData> rows;
        try {
            rows = ExcelImportUtil.readRows(file.getInputStream(), HEADERS);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(400, "文件读取失败：" + e.getMessage());
        }

        ImportResult result = ImportResult.of(rows.size());
        for (ExcelImportUtil.RowData row : rows) {
            try {
                Student student = parseRow(row);
                studentMapper.insert(student);
                result.setSuccessCount(result.getSuccessCount() + 1);
            } catch (IllegalArgumentException e) {
                result.addError(row.rowNum(), e.getMessage());
            }
        }
        log.info("学员批量导入完成: total={}, success={}, fail={}",
                result.getTotalRows(), result.getSuccessCount(), result.getFailCount());
        return result;
    }

    /** 单行解析与校验；校验失败抛 IllegalArgumentException（带原因）。 */
    private Student parseRow(ExcelImportUtil.RowData row) {
        String name = row.get("姓名");
        String gender = row.get("性别");
        String birthday = row.get("出生日期");
        String school = row.get("学校");
        String phone = row.get("联系手机号");

        if (name.isEmpty()) {
            throw new IllegalArgumentException("姓名不能为空");
        }
        if (name.length() > 50) {
            throw new IllegalArgumentException("姓名长度不能超过 50 字");
        }
        Integer genderValue = switch (gender) {
            case "男" -> 1;
            case "女" -> 2;
            default -> throw new IllegalArgumentException("性别只能填「男」或「女」");
        };
        LocalDate birthdayValue;
        if (birthday.isEmpty()) {
            birthdayValue = null;
        } else {
            try {
                birthdayValue = LocalDate.parse(birthday);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("出生日期格式应为 YYYY-MM-DD，实际为「" + birthday + "」");
            }
        }
        if (school.length() > 100) {
            throw new IllegalArgumentException("学校名称长度不能超过 100 字");
        }
        if (phone.isEmpty()) {
            throw new IllegalArgumentException("联系手机号不能为空");
        }
        if (!phone.matches("1\\d{10}")) {
            throw new IllegalArgumentException("联系手机号应为 11 位数字（1 开头），实际为「" + phone + "」");
        }
        // INC-34：手机号是「家长联系电话」，兄弟姐妹共用同一个号是普遍情况，不能当唯一键。
        // 真正的重复档案应按「姓名 + 联系手机号」判定，否则同一家长的第二个孩子永远导不进来。
        Long duplicated = studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getContactPhone, phone)
                .eq(Student::getName, name));
        if (duplicated != null && duplicated > 0) {
            throw new IllegalArgumentException("学员「" + name + "」（联系手机号 " + phone
                    + "）已存在档案，请勿重复导入；同手机号的其他孩子请换用不同姓名行");
        }

        Student student = new Student();
        student.setName(name);
        student.setGender(genderValue);
        student.setBirthday(birthdayValue);
        student.setSchool(school.isEmpty() ? null : school);
        student.setContactPhone(phone);
        student.setStatus(1); // 默认在读
        return student;
    }
}
