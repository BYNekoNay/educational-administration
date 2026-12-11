package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

import java.time.LocalDate;

/** 家长端可评价课次。 */
@Data
public class EvaluableLessonVO {

    private Long lessonId;
    private LocalDate lessonDate;
    private Long classId;
    private String className;
    private Long courseId;
    private String courseName;
    private Long teacherId;
    private String teacherName;
    private String startTime;
    private String endTime;
}
