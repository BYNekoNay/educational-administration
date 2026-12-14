package com.pzhu.eduadmin.modules.schedule.dto;

import lombok.Data;

import java.time.LocalTime;

/**
 * 教师端调课可选项：某个时段能否作为调课目标，不可用时给出简短原因。
 * 与审批阶段使用同一套冲突规则（教师/教室/班级/学员/教室预约），避免前端可选、审批必拒。
 */
@Data
public class AdjustSlotVO {

    private Long periodId;

    private String periodName;

    private LocalTime startTime;

    private LocalTime endTime;

    /** 该时段是否可用（无任何冲突） */
    private boolean available;

    /** 不可用原因，多个用「、」连接；可用时为空 */
    private String reason;
}
