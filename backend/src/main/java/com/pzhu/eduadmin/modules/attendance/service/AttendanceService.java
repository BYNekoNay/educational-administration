package com.pzhu.eduadmin.modules.attendance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;

import java.util.List;

public interface AttendanceService {

    Page<Attendance> page(int pageNum, int pageSize, String sortField, String sortOrder);

    /** 按课次过滤的分页查询（lessonId 为 null 时不过滤） */
    Page<Attendance> page(int pageNum, int pageSize, String sortField, String sortOrder, Long lessonId);

    Attendance getById(Long id);

    /** 提交考勤（含课时扣减事务） */
    Attendance submit(Attendance attendance);

    /** 按课次查询学员列表 */
    List<ClassStudent> getLessonStudents(Long lessonId);

    /** 按课次查询已考勤记录 */
    List<Attendance> getByLessonId(Long lessonId);

    /** 按课次回冲所有已扣减的考勤课时（调课审批通过后调用） */
    void reverseDeductByLessonId(Long lessonId, Long operatorId);

    /** 批量提交考勤 */
    List<Attendance> batchSubmit(Long lessonId, List<Attendance> list);

    /** 家长查子女考勤 */
    Page<Attendance> pageByStudentId(Long studentId, int pageNum, int pageSize);

    /** 教师查询课次列表，支持日期范围过滤 */
    Page<ScheduleLesson> pageTeacherLessons(Long teacherId, int pageNum, int pageSize, String dateFrom, String dateTo);

    /** 校验教师角色：当前课次是否属于当前登录教师（行级数据隔离） */
    void checkTeacherLessonOwnership(Long lessonId);

    /** 家长查询学员课表（根据 studentId 查询其班级课次） */
    List<ScheduleLesson> getStudentSchedules(Long studentId);

    /**
     * 学员出勤趋势（P2）：按月聚合 attendance + schedule_lesson，
     * 返回 [{month:"2026-07", total:10, present:8, rate:0.8}]，按月份升序且无数据月份补零。
     */
    List<java.util.Map<String, Object>> listStudentAttendanceTrend(Long studentId, int months);

    /** 教师今日课表（含勤状态标记） */
    List<ScheduleLesson> getTodayLessons(Long teacherId);

    /** 补课完成/撤销等直接改写考勤的场景，复用薪资待复核通知口径。 */
    void notifySalaryReviewOnAttendanceChange(ScheduleLesson lesson, Long attendanceId,
                                              Integer oldStatus, Integer newStatus, Long studentId);
}
