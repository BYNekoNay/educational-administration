package com.pzhu.eduadmin.modules.learning.service;

import com.pzhu.eduadmin.modules.learning.dto.HomeworkReviewRequest;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkSubmitRequest;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;

import java.util.List;
import java.util.Map;

public interface HomeworkSubmissionService {

    /**
     * 家长提交/修改作业（落库成功后事务提交）。
     * 校验：家长-学员绑定、学员在作业对应班级、已批改不可修改。
     * 无记录 → 插入 status=1；已有待批改记录 → 覆盖更新；已批改 → 409。
     */
    HomeworkSubmission submit(Long homeworkId, Long parentUserId, HomeworkSubmitRequest request);

    /**
     * 教师查询某作业全班提交情况：班级全部在班学员 + 各自提交状态/内容/批改记录。
     * 未提交学员以 status=0 占位返回。
     */
    List<Map<String, Object>> listSubmissionsForTeacher(Long homeworkId);

    /**
     * 教师批改：录入评分与评语，status 1→2（CAS 防并发重复批改）。
     * teacherRole=true（TEACHER 角色）时强校验作业布置教师本人；
     * 返回批改后的提交记录（调用方据此发家长通知）。
     */
    HomeworkSubmission review(Long homeworkId, Long studentId, Long reviewerId, boolean teacherRole,
                              HomeworkReviewRequest request);

    /**
     * 为学员的作业列表填充提交/批改信息（家长端展示复用，不改变列表本身顺序）。
     */
    void fillSubmissionInfo(List<Homework> homeworks, Long studentId);
}
