package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.schedule.dto.AffectedLessonVO;
import com.pzhu.eduadmin.modules.schedule.dto.LeaveDispatchResult;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveCreateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveDispatchRequest;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;

import java.util.List;

/** 教师请假与批量代课（V22）。 */
public interface TeacherLeaveService {

    /** 教师提交请假单（记录受影响课次快照）。 */
    TeacherLeave create(TeacherLeaveCreateRequest request, Long teacherId);

    /** 教师查看本人请假记录。 */
    Page<TeacherLeave> pageByTeacher(Long teacherId, int pageNum, int pageSize);

    /** 教师撤销本人待审请假（1→5）。 */
    TeacherLeave cancel(Long id, Long teacherId);

    /** 管理端分页（status/teacherId 可选筛选）。 */
    Page<TeacherLeave> page(int pageNum, int pageSize, Integer status, Long teacherId);

    /** 审批弹窗数据：实时重查受影响课次 + 三级候选代课教师池。 */
    List<AffectedLessonVO> affectedLessons(Long id);

    /** 审批并批量安排代课（1 → 2/4）。 */
    LeaveDispatchResult approve(Long id, TeacherLeaveDispatchRequest request, Long auditorId);

    /** 补派（部分已安排 → 全部已安排）。 */
    LeaveDispatchResult dispatch(Long id, TeacherLeaveDispatchRequest request, Long auditorId);

    /** 驳回请假（1→3）。 */
    TeacherLeave reject(Long id, Long auditorId, String remark);
}
