package com.pzhu.eduadmin.modules.student.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 补课安排（V18）：为已批准的请假安排插班补课。
 *
 * <p>防重复预约：唯一键 uk_leave_active(leave_request_id, status) ——
 * 同一请假同时最多 1 条「待补课(status=0)」记录（DB 硬约束）；
 * 完成/取消后允许再次安排新的补课（新 0 行与历史 1/2 行不冲突）。</p>
 *
 * <p>课时口径：现有考勤规则为请假(3)/缺勤(4)不扣课时，因此补课完成
 * <b>不做任何课时增减</b>（请假没扣，补课也不扣，避免二次扣课）。</p>
 */
@Data
@TableName("makeup_lesson")
public class MakeupLesson {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联已批准的请假记录 */
    private Long leaveRequestId;

    private Long studentId;

    private Long courseId;

    /** 原请假课次（可空：请假未关联具体课次） */
    private Long originalScheduleId;

    /** 插班补课的目标课次 */
    private Long targetScheduleId;

    /** 0-已预约待补课，1-已完成补课，2-已取消 */
    private Integer status;

    private String remark;

    /** 安排人 */
    private Long operatorId;

    /** 补课完成时间 */
    private LocalDateTime completedAt;

    /** 完成补课操作人（教师/教务 ID） */
    private Long completedBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
