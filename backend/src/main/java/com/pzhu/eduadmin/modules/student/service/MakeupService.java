package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.student.dto.MakeupCreateRequest;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;

import java.util.List;

public interface MakeupService {

    /** 管理端分页筛选（studentId/courseId/status 可空） */
    Page<MakeupVO> pageMakeups(int pageNum, int pageSize, Long studentId, Long courseId, Integer status);

    /**
     * 补课候选课次：根据已批准请假，筛选同课程的未来可插班课次
     * （排除原课次与已结束/已取消课次，标注日期/时段/班级/教师/教室）。
     */
    List<MakeupVO> candidates(Long leaveRequestId);

    /** 安排插班补课（校验：请假已批准/无有效补课/目标课次同课程且未来/学员时段无冲突）；返回 VO 供通知 */
    MakeupVO createMakeup(MakeupCreateRequest request, Long operatorId);

    /** 标记补课完成（0→1 CAS）；不扣课时（请假口径不扣，补课不做课时增减） */
    MakeupVO completeMakeup(Long id, Long operatorId);

    /**
     * 撤销补课完成：已完成(1) → 待补课(0)，清空完成时间/操作人。
     * 按需求不影响考勤与课时；原因必填；重复撤销幂等。
     */
    MakeupVO revokeComplete(Long id, Long operatorId, String reason);

    /** 查询单条补课（教师端完成前做课次归属校验） */
    MakeupVO getMakeup(Long id);

    /** 教师端：某课次下的插班补课名单（待补课/已完成） */
    List<MakeupVO> listByTargetSchedule(Long targetScheduleId);

    /** 取消补课预约（0→2 CAS）；返回 VO 供通知 */
    MakeupVO cancelMakeup(Long id, Long operatorId);

    /** 家长端：孩子的补课安排（绑定归属校验） */
    List<MakeupVO> getParentMakeups(Long parentUserId, Long studentId);
}
