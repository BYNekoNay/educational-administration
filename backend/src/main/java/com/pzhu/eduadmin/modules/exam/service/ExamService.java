package com.pzhu.eduadmin.modules.exam.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;

import java.util.List;

public interface ExamService {

    Page<ExamLevel> pageExamLevels(int pageNum, int pageSize, String keyword, String sortField, String sortOrder);

    ExamLevel getExamLevelById(Long id);

    ExamLevel createExamLevel(ExamLevel examLevel);

    ExamLevel updateExamLevel(ExamLevel examLevel);

    void deleteExamLevel(Long id);

    Page<ExamSignup> pageExamSignups(int pageNum, int pageSize, String sortField, String sortOrder);

    Page<ExamSignup> pageExamSignups(int pageNum, int pageSize, Long examId, String sortField, String sortOrder);

    ExamSignup getSignupById(Long id);

    ExamSignup createExamSignup(ExamSignup signup);

    ExamSignup updateExamSignup(ExamSignup signup);

    /**
     * 撤销（软删除）考级报名：仅允许「已报名(1) 且未录入成绩/未发证」的记录。
     * 已录成绩或已发证需先走更正/换证流程，避免抹掉结论性数据。
     */
    void cancelExamSignup(Long signupId);

    /** 证书归档：查询已考试(status=2)的报名 */
    Page<ExamSignup> pageArchives(int pageNum, int pageSize, String keyword);

    /**
     * 颁发/更新电子证书：录入证书编号与证书文件（至少一项），
     * 状态置为 3-已发证并记录发证时间。仅允许已考试(status=2)→发证，或已发证(3)→换证。
     * 返回更新后的报名记录（调用方据此发家长通知）。
     */
    ExamSignup issueCertificate(Long signupId, String certificateNo, String certificateFileUrl);

    /**
     * 撤销发证：已发证(3) → 已考试(2)，证书状态置为已撤销；公开校验接口随即返回无效。
     * 原因必填；重复撤销按幂等返回。
     */
    ExamSignup revokeCertificate(Long signupId, String reason);

    /** 学员的全部考级报名（含项目名/成绩/证书信息），供家长端「考级与证书」展示 */
    List<ExamSignup> listByStudent(Long studentId);
}
