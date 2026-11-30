package com.pzhu.eduadmin.modules.schedule.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/** 请假时段内受影响课次 + 三级候选代课教师池（V22）。 */
@Data
public class AffectedLessonVO {

    private Long lessonId;
    private Long classId;
    private String className;
    private Long courseId;
    private String courseName;
    private LocalDate lessonDate;
    private LocalTime startTime;
    private LocalTime endTime;
    private String periodName;
    private String classroomName;
    private Long teacherId;
    private String teacherName;

    /** 是否已有待审批调课单（有则审批时会被跳过） */
    private boolean pendingAdjust;

    /** 候选代课教师（tier 升序：1 精确课程 → 2 同学科 → 3 兜底） */
    private List<CandidateTeacherVO> candidates = new ArrayList<>();

    @Data
    public static class CandidateTeacherVO {

        private Long teacherId;
        private String teacherName;

        /** 1=精确课程匹配，2=同学科，3=兜底 */
        private Integer tier;

        /** 匹配等级说明（前端直接展示） */
        private String tierLabel;

        /** tier=1 时为命中的课程名 */
        private String matchedCourseName;

        /** 该教师在同一时段已有课次（前端置灰提示） */
        private boolean conflicted;

        /** 该教师在同一时段冲突的课次描述（无冲突为 null） */
        private String conflictText;
    }
}
