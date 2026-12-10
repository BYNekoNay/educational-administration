package com.pzhu.eduadmin.modules.salary.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.salary.entity.SalaryAdjustment;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;

import java.math.BigDecimal;
import java.util.Map;

public interface SalaryService {

    // 薪资规则
    Page<SalaryRule> pageSalaryRules(int pageNum, int pageSize, String keyword, String sortField, String sortOrder);

    SalaryRule createSalaryRule(SalaryRule rule);

    SalaryRule updateSalaryRule(SalaryRule rule);

    void deleteSalaryRule(Long id);

    // 薪资核算与管理
    Page<TeacherSalary> pageTeacherSalaries(int pageNum, int pageSize, String keyword, Integer status, String month, String sortField, String sortOrder);

    /**
     * 教师自助查询本人课酬。
     * <p>teacherId 必须由服务端从 CurrentUserHolder 取得，不接受前端传入，
     * 否则等于开放"查他人工资"的接口。
     */
    Page<TeacherSalary> pageMySalaries(Long teacherId, int pageNum, int pageSize, String month);

    TeacherSalary calculateSalary(String salaryMonth, Long teacherId, BigDecimal bonusAmount);

    /**
     * 薪资核算前校验：返回该月已完成但没有任何有效考勤（1-4）的课次。
     * 非空时核算会被阻断，除非显式 force=true 强制继续。
     */
    TeacherSalary calculateSalary(String salaryMonth, Long teacherId, BigDecimal bonusAmount, boolean force);

    /**
     * 列出该月「已完成但无有效考勤」的课次（teacherId 为空时返回全部教师）。
     */
    java.util.List<Map<String, Object>> listAttendanceGaps(String salaryMonth, Long teacherId);

    /**
     * 一键结算指定月份的所有教师薪资。返回汇总：成功/失败条数、合计金额、失败原因列表。
     */
    Map<String, Object> calculateBatchSalary(String salaryMonth, BigDecimal bonusAmount);

    /**
     * 一键结算（force=true 时忽略无考勤课次的阻断提示）。
     */
    Map<String, Object> calculateBatchSalary(String salaryMonth, BigDecimal bonusAmount, boolean force);

    TeacherSalary confirmSalary(Long id);

    TeacherSalary paySalary(Long id);

    TeacherSalary voidSalary(Long id);

    // 薪资调整
    SalaryAdjustment createAdjustment(Long salaryId, BigDecimal adjustAmount, String reason, Long operatorId);

    Page<SalaryAdjustment> pageSalaryAdjustments(int pageNum, int pageSize);
}
