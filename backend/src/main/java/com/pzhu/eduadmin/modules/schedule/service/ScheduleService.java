package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.RoomBooking;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.dto.AdjustRequestVO;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleRequest;
import com.pzhu.eduadmin.modules.schedule.dto.AutoScheduleResultVO;
import com.pzhu.eduadmin.modules.schedule.dto.QuickAdjustRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface ScheduleService {

    // 课次
    Page<ScheduleLesson> pageScheduleLessons(int pageNum, int pageSize,
            String keyword, String sortField, String sortOrder,
            Long courseId, Long classId, Long teacherId, Long classroomId,
            Integer status, LocalDate dateFrom, LocalDate dateTo);

    ScheduleLesson getLessonById(Long id);

    ScheduleLesson createLesson(ScheduleLesson lesson);

    ScheduleLesson updateLesson(ScheduleLesson lesson);

    boolean deleteLesson(Long id);

    /** P1 教务快速调课：直接更新原课次时间（免审批、不置 4、不生成 sourceLessonId） */
    ScheduleLesson quickAdjustLesson(Long id, QuickAdjustRequest request);

    /** P1 拖拽确认前查询影响范围（该班教师 + 在班学员家长去重数） */
    Map<String, Object> getNotifyScope(Long id);

    // 冲突检测与批量排课
    List<String> checkConflict(ScheduleLesson lesson);

    void batchCreate(List<ScheduleLesson> lessons);

    AutoScheduleResultVO autoSchedule(AutoScheduleRequest request);

    // 教室
    Page<Classroom> pageClassrooms(int pageNum, int pageSize, String keyword, String sortField, String sortOrder);

    Classroom getClassroomById(Long id);

    Classroom createClassroom(Classroom classroom);

    Classroom updateClassroom(Classroom classroom);

    boolean deleteClassroom(Long id);

    // 教室预约
    Page<RoomBooking> pageRoomBookings(int pageNum, int pageSize, Long classroomId, String keyword);

    RoomBooking createRoomBooking(RoomBooking booking);

    boolean deleteRoomBooking(Long id);

    // 调课申请
    Page<AdjustRequestVO> pageAdjustRequests(int pageNum, int pageSize, Integer status);

    Page<AdjustRequestVO> pageTeacherAdjustRequests(Long teacherId, int pageNum, int pageSize);

    ScheduleAdjustRequest createAdjustRequest(ScheduleAdjustRequest request);

    /** 教师端调课可选时段：按审批同一套冲突规则给出每个时段是否可用及原因 */
    java.util.List<com.pzhu.eduadmin.modules.schedule.dto.AdjustSlotVO> listAdjustSlots(Long lessonId,
            LocalDate date);

    ScheduleAdjustRequest auditAdjustRequest(Long id, Integer status, Long auditorId, String remark);
}
