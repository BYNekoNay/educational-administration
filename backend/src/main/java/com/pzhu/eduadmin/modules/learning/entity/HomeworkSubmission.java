package com.pzhu.eduadmin.modules.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 作业提交与批改（V16）。
 * <p>一名学员对一份作业只有一条记录（uk_homework_student）：
 * 无记录 = 未提交（0，不落库）；1-已提交待批改；2-已批改（不可再改）。</p>
 */
@Data
@TableName("homework_submission")
public class HomeworkSubmission {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long homeworkId;

    private Long studentId;

    /** 提交家长用户ID */
    private Long parentUserId;

    /** 提交内容 */
    private String content;

    /** 附件路径 JSON 数组（复用 /api/files/upload，如 ["\/api\/files\/xx.jpg"]） */
    private String attachmentUrls;

    /** 1-已提交待批改，2-已批改 */
    private Integer status;

    /** 评分或等级（95 / A / B+） */
    private String score;

    /** 教师批改评语 */
    private String teacherComment;

    /** 批改教师用户ID */
    private Long reviewerTeacherId;

    /** 最近提交时间 */
    private LocalDateTime submittedAt;

    /** 批改时间 */
    private LocalDateTime reviewedAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
