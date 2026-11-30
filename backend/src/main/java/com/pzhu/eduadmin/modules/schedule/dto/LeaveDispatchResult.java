package com.pzhu.eduadmin.modules.schedule.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师请假批量安排结果：明确区分「已安排 / 已跳过 / 失败」三类，
 * 部分成功也返回 HTTP 200（严禁用 409 吞掉已落库的统计）。
 */
@Data
public class LeaveDispatchResult {

    private int resolvedCount;
    private int skippedCount;
    private int failedCount;

    /** 审批后请假单的最终状态：2-全部已安排 / 4-部分已安排 */
    private Integer status;
    private Integer totalLessonCount;
    private Integer resolvedLessonCount;

    private List<Detail> details = new ArrayList<>();

    @Data
    public static class Detail {

        private Long lessonId;

        /** RESOLVED / SKIPPED / FAILED */
        private String result;

        private String message;

        /** 代课成功后生成的新课次ID */
        private Long substituteLessonId;

        private Long targetTeacherId;
    }
}
