package com.pzhu.eduadmin.modules.learning.service;

import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentDraftVO;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportGenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;

import java.util.List;
import java.util.Map;

/** 阶段成长报告（V21） */
public interface GrowthReportService {

    /** 生成（已存在则重算，保留总评/归属教师；已发布回退草稿；软删行优先恢复） */
    StudentGrowthReport generate(GrowthReportGenerateRequest request, Long teacherId);

    /** 重新生成统计快照（CAS：version 不匹配返回 409；不覆盖 teacher_comment / teacher_id） */
    StudentGrowthReport regenerate(Long id, Integer expectedVersion);

    /** 保存教师总评（草稿态不改 version；已发布态发生实质修订时 version+1 并通知家长，INC-136） */
    StudentGrowthReport saveComment(Long id, String comment, Long teacherId);

    /** 按六维统计生成总评初稿（只读，不落库；返回初稿与命中规则） */
    GrowthReportCommentDraftVO generateCommentDraft(Long id);

    /** 发布（status=2 + published_at；同版本重复发布幂等） */
    StudentGrowthReport publish(Long id);

    /** INC-135：显式撤回发布（已发布 → 草稿，version+1，必填原因，写审计日志并通知家长） */
    StudentGrowthReport revokePublish(Long id, String reason);

    /** INC-135：查询某学员某周期的既有报告（含软删恢复前的行），用于批量生成前统计已发布条数 */
    StudentGrowthReport findReport(Long studentId, Integer periodType, java.time.LocalDate periodStart);

    StudentGrowthReport getById(Long id);

    /** 按学员查询（家长端 publishedOnly=true 仅返回已发布） */
    List<StudentGrowthReport> listByStudent(Long studentId, boolean publishedOnly);

    /** 按学员分页（家长端 publishedOnly=true 仅返回已发布；按报告周期倒序） */
    com.baomidou.mybatisplus.extension.plugins.pagination.Page<StudentGrowthReport>
            pageByStudent(Long studentId, boolean publishedOnly, int pageNum, int pageSize);

    /** 教师可见报告（其授课班级学员）；teacherId 为空时返回全部（管理端） */
    List<StudentGrowthReport> listByTeacher(Long teacherId);

    /** 管理端学员 360° 画像用：报告行 + 解析后的 stats */
    List<Map<String, Object>> listForPortrait(Long studentId);

    /** 教师端选学员：其授课班级的在读学员 */
    List<Map<String, Object>> listTeacherStudents(Long teacherId);
}
