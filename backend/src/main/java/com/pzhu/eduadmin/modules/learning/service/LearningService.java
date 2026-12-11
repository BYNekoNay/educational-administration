package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;

import java.util.List;
import java.util.Map;

public interface LearningService {

    Page<Homework> pageHomeworks(int pageNum, int pageSize);

    Homework createHomework(Homework homework);

    /** 更新作业（内容/附件/截止时间），不存在返回 404 */
    Homework updateHomework(Homework homework);

    /** 按 ID 查询作业（教师归属校验用）；不存在返回 null */
    Homework getHomeworkById(Long id);

    List<Homework> getHomeworksByLessonId(Long lessonId);

    /** 按学员当前所在班级查询全部作业 */
    List<Homework> getHomeworksByStudentId(Long studentId);

    /**
     * 家长端作业分页：lessonId 为空时查学员所有班级作业，否则只查指定课次；
     * 统一按创建时间倒序（新作业在前），同时间按 id 倒序保证分页稳定。
     */
    Page<Homework> pageForParentStudent(Long studentId, Long lessonId, int pageNum, int pageSize);

    Page<LearningRecord> pageLearningRecords(int pageNum, int pageSize);

    LearningRecord createLearningRecord(LearningRecord record);

    List<LearningRecord> getRecordsByLessonIdAndStudentId(Long lessonId, Long studentId);

    List<LearningRecord> getRecordsByLessonId(Long lessonId);

    /** 按学员ID查询所有学习记录 */
    List<LearningRecord> getRecordsByStudentId(Long studentId);

    /** 批量保存学情记录 */
    List<LearningRecord> batchCreateRecords(List<LearningRecord> records);

    /** 学员成长档案（出勤率+作业列表+老师点评总汇） */
    Map<String, Object> getStudentArchive(Long studentId);

    /** 校验教师是否有权访问指定学员（学员在教师所教班级中） */
    void verifyTeacherStudentAccess(Long teacherId, Long studentId);
}
