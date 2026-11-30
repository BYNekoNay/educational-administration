package com.pzhu.eduadmin.modules.schedule.service;

import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 单节课代课落库单元（V22）：代课执行器 + 已通过的调课申请记录必须在同一事务内，
 * 任何一步失败都整体回滚，避免「课次已替换但调课记录缺失」或反之。
 *
 * <p>独立 Bean 是为了让教师请假批量代课可以逐节提交：
 * 每一节走一次本方法的事务，失败只回滚该节，其余节不受影响。</p>
 */
@Service
@RequiredArgsConstructor
public class SubstituteAssignmentService {

    private final SubstituteExecutor substituteExecutor;
    private final ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;

    @Transactional(rollbackFor = Exception.class)
    public ScheduleLesson assign(TeacherLeave leave, ScheduleLesson oldLesson,
                                 Long targetTeacherId, Long auditorId) {
        ScheduleLesson newLesson = substituteExecutor.executeSubstitute(oldLesson, targetTeacherId,
                auditorId, leave.getId(), leave.getTeacherId());

        ScheduleAdjustRequest record = new ScheduleAdjustRequest();
        record.setLessonId(oldLesson.getId());
        record.setApplicantId(leave.getTeacherId());
        record.setReason(truncate("教师请假批量代课：" + leave.getReason(), 255));
        if (oldLesson.getLessonDate() != null && oldLesson.getStartTime() != null) {
            record.setExpectTime(LocalDateTime.of(oldLesson.getLessonDate(), oldLesson.getStartTime()));
        }
        record.setTargetTeacherId(targetTeacherId);
        record.setLeaveId(leave.getId());
        record.setStatus(2);
        record.setAuditorId(auditorId);
        record.setAuditRemark("教师请假批量代课");
        scheduleAdjustRequestMapper.insert(record);
        return newLesson;
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
