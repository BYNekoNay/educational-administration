package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.student.dto.ParentBindingVO;
import com.pzhu.eduadmin.modules.student.dto.ParentSelfBindRequest;
import com.pzhu.eduadmin.modules.student.dto.ResumeRequest;
import com.pzhu.eduadmin.modules.student.dto.SuspendRequest;
import com.pzhu.eduadmin.modules.student.dto.TransferRequest;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.entity.StudentStatusLog;
import com.pzhu.eduadmin.modules.user.entity.User;

import java.util.List;
import java.util.Map;

public interface StudentService {

    Page<Student> pageStudents(int pageNum, int pageSize, String keyword,
                               Integer status, Long classId, Long teacherId,
                               String sortField, String sortOrder);

    /**
     * 查询可用于绑定学员的家长用户列表（角色为 PARENT 且状态正常）。
     */
    List<User> listParentOptions();

    Student getStudentById(Long id);

    Student createStudent(Student student);

    Student updateStudent(Student student);

    boolean deleteStudent(Long id);

    boolean bindParent(ParentStudent parentStudent);

    /**
     * 家长自助绑定学员：按「学员姓名 + 报名联系电话」精确匹配，唯一命中才建立绑定。
     *
     * <p>复用 {@link #bindParent(ParentStudent)} 的全部校验（家长角色/禁用状态、
     * 学员存在、防重复、历史软删行清理、唯一键兜底），管理端绑定语义不受影响。</p>
     *
     * @param parentUserId 从登录态取得的家长用户 ID，不接受前端传参
     * @param request      学员姓名、联系电话、关系
     * @return 绑定成功的学员
     */
    Student bindParentSelf(Long parentUserId, ParentSelfBindRequest request);

    /**
     * 查询指定学员已绑定的家长列表（含家长姓名、用户名、关系），用于绑定弹窗展示与解绑。
     */
    List<ParentBindingVO> listBoundParents(Long studentId);

    /**
     * 解除指定学员与指定家长的绑定关系（物理删除，允许后续重新绑定）。
     */
    boolean unbindParent(Long studentId, Long parentUserId);

    /**
     * 学员转班：将学员从当前班级转移到目标班级，
     * 对应 docs/09-接口规范.md §5 POST /api/edu/students/{id}/transfer。
     */
    Map<String, Object> transferStudent(Long studentId, Long targetClassId, Long fromClassId);

    /**
     * 学员退班：将学员从班级中移除并生成退费申请，
     * 对应 docs/09-接口规范.md §5 POST /api/edu/students/{id}/withdraw。
     */
    Map<String, Object> withdrawStudent(Long studentId);

    /**
     * INC-78/79：退班收尾——撤回该学员在途补课与待审批请假。
     * 供手动退班、作废最后一笔缴费、全额退费三条退班路径统一复用。
     *
     * @param courseId 只退某一份课程时传该课程 id（仅收该课程的在途申请）；null 表示整人退班
     */
    void closePendingRequestsAfterWithdraw(Long studentId, Long courseId, String reason);

    // ==================== 学员生命周期（V18） ====================

    /** 停课：仅在读学员可停课；写异动日志并返回（通知由调用方在事务提交后发送） */
    StudentStatusLog suspendStudent(Long studentId, SuspendRequest request, Long operatorId);

    /** 复课：仅停课学员可复课；顺延课时有效期（显式 extendDays 优先，否则按停课天数）；写异动日志 */
    StudentStatusLog resumeStudent(Long studentId, ResumeRequest request, Long operatorId);

    /** 同课程转班（复用 transferStudent 全量校验）+ 学员级排课冲突检测 + 写异动日志 */
    StudentStatusLog transferClass(Long studentId, TransferRequest request, Long operatorId);

    /** 异动日志（管理端） */
    List<StudentStatusLog> getStatusLogs(Long studentId);

    /** 异动日志（家长端，校验绑定归属） */
    List<StudentStatusLog> getParentStatusLogs(Long parentUserId, Long studentId);
}
