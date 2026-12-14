package com.pzhu.eduadmin.modules.attendance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;

import java.time.LocalDate;
import java.util.List;

public interface LeaveRequestService {

    /** 家长查询请假记录 */
    List<LeaveRequest> getByParent(Long parentUserId, Long studentId);

    /** 家长提交请假申请：必须指定具体课次，审批只影响该课次 */
    LeaveRequest submitLeaveRequest(Long parentUserId, Long studentId, Long scheduleId, LocalDate lessonDate, String reason);

    /** 教务分页查询请假列表 */
    Page<LeaveRequest> pageAll(int pageNum, int pageSize, String keyword);

    /** 教务审核请假（status=2 时自动创建考勤记录 status=3/请假） */
    LeaveRequest audit(Long id, Integer status, Long auditUserId, String remark);

    /** 教师分页查询本人相关课次的请假申请 */
    Page<LeaveRequest> pageByTeacher(Long teacherId, int pageNum, int pageSize);

    /** 教师审批请假（直接确认或拒绝本人课次的请假） */
    LeaveRequest auditByTeacher(Long id, Integer status, Long auditUserId, String remark);

    /**
     * 撤销请假审批（status 2→1）：恢复对应考勤为未录、反向扣回审批时回冲的课时，写审计。
     * 需校验非空原因；重复撤销按幂等返回。
     */
    LeaveRequest revokeApproval(Long id, Long operatorId, String reason);

    /** 教师撤销本人课次的请假审批，先校验课次归属。 */
    LeaveRequest revokeApprovalByTeacher(Long id, Long teacherId, String reason);

    /** 家长撤回本人待审批请假申请（status 1→4），幂等。 */
    LeaveRequest withdrawByParent(Long id, Long parentUserId, String reason);
}
