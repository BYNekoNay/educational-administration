package com.pzhu.eduadmin.modules.user.service;

import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.modules.user.dto.TeacherDetailVO;
import com.pzhu.eduadmin.modules.user.dto.TeacherListItemVO;

import java.time.LocalDate;

/**
 * 教师管理（教务视角）。
 * <p>与 {@link UserService} 的区别：这里只处理 role_code = TEACHER 的账号，
 * 且不包含密码、角色变更等敏感操作。
 */
public interface TeacherAdminService {

    /**
     * 教师分页列表。
     *
     * @param statusFilter 可选：1-在职（含已排定离职日）；0-已停用/已离职
     */
    PageResult<TeacherListItemVO> pageTeachers(int pageNum, int pageSize, String keyword, Integer statusFilter);

    /**
     * 教师详情：档案 + 当前任教班级 + 历史任教班级。
     */
    TeacherDetailVO getDetail(Long teacherId);

    /**
     * 办理离职：一次完成「写离职日 + 停用账号 + 递增 version」，
     * 使用户已签发的 token 立即失效。
     */
    void resign(Long teacherId, LocalDate leaveDate);

    /**
     * INC-108：教师「离开岗位」的统一交接守卫 —— 存在未完成课次或仍在带活跃班级即 409。
     * 供离职入口与「用户管理 → 停用账号」共用，避免停用成为离职守卫的旁路。
     */
    void assertHandoverClean(Long teacherId, String actionText);

    /**
     * 撤销教师离职：清离职日、恢复在职与账号可用状态、version+1 使旧 token 失效。
     * 原因必填；重复撤销按幂等返回。
     */
    void restoreResignation(Long teacherId, String reason);

    /**
     * 更新教师公开档案（简介/头像/教龄/学历资质/教学风格/荣誉/是否对外展示）。
     * <p>头像若为受保护文件，会同步回填 file_asset 归属，供家长端读取。
     */
    TeacherDetailVO updateProfile(Long teacherId, com.pzhu.eduadmin.modules.user.dto.TeacherProfileUpdateRequest request);
}
