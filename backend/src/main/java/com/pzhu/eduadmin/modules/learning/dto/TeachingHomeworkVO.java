package com.pzhu.eduadmin.modules.learning.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 教学成果中心：作业巡检行（含提交进度聚合）。 */
@Data
public class TeachingHomeworkVO {

    private Long id;
    private Long lessonId;
    private Long classId;
    private String className;
    private Long courseId;
    private String courseName;
    private Long teacherId;
    private String teacherName;
    private String content;
    private String attachmentUrl;
    /** 作业截止时间（V37） */
    private LocalDateTime deadline;
    private LocalDateTime createTime;

    /** 应交人数（目标班级在班学员数） */
    private int expectedCount;
    /** 已交人数（有提交记录） */
    private int submittedCount;
    /** 待批改数 */
    private int pendingReviewCount;
    /** 已批改数 */
    private int reviewedCount;
    /** 提交率（0~100，保留 1 位小数） */
    private double submitRate;
}
