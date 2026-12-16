package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 共享代课执行器（V22）：单节课调课指定代课教师、教师请假批量代课共用同一条落地链路。
 *
 * <p>链路：原课次 CAS 1→4 → 生成 {@code source_lesson_id=原课次} 且
 * {@code teacher_id=代课教师} 的新课次 → 排课冲突检测 → 考勤课时回冲。
 * 新课次沿用该链路即可被 {@code SalaryServiceImpl}（sourceLessonId 非空 → 代课计薪）
 * 与 {@code TeacherStatisticsServiceImpl}（代课统计）自动识别，无需额外改造。</p>
 *
 * <p>本方法补齐了原调课审批不清缓存的历史缺口：
 * {@code @CacheEvict} 覆盖看板/流失预警/预警汇总三个缓存区。</p>
 *
 * <p>家长「课程教师变更通知」在事务提交后（afterCommit）派发，
 * 避免主事务回滚后仍发出幽灵通知；通知失败不影响主业务。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubstituteExecutor {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final UserMapper userMapper;
    private final ScheduleConflictService scheduleConflictService;
    private final ClassroomService classroomService;
    private final AttendanceService attendanceService;
    private final ParentNotifyService parentNotifyService;

    /**
     * INC-128：代课写审计日志。
     *
     * <p>原实现只有一行 {@code log.info}，代课改写了课次状态、生成了新上新课次、回冲了考勤扣减，
     * {@code operation_log} 里却完全没有痕迹——而代课直接影响教师薪资单（代课课次计薪），
     * 出问题时既无法追溯「谁在什么时候把谁的课换给了谁」，也无法与薪资争议对账。</p>
     *
     * <p>可选注入，避免破坏既有手工 {@code new SubstituteExecutor(...)} 的测试。</p>
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    /** V43：代课替换课次后迁移原课次上的请假单/补课/试听（可选依赖，单测为 null 时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LessonCompletionService lessonCompletionService;

    /**
     * 执行代课（时间继承原课次）。
     *
     * @param oldLesson       被替换的原课次（必须仍为待上课 status=1）
     * @param targetTeacherId 代课教师
     * @param operatorId      操作人（审批教务/教师本人）
     * @param leaveId         关联教师请假单ID（普通单节课代课为 null）
     * @param applicantId     代课申请人（教师请假场景为请假教师）
     * @return 生成的代课新课次
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY},
            allEntries = true)
    public ScheduleLesson executeSubstitute(ScheduleLesson oldLesson, Long targetTeacherId,
                                            Long operatorId, Long leaveId, Long applicantId) {
        return doExecute(oldLesson, targetTeacherId, null, operatorId, leaveId, applicantId);
    }

    /**
     * 执行代课（可指定新的上课时间；expectTime 为 null 时继承原课次日期与开始时间）。
     * 单节课调课申请携带 targetTeacherId 且填写了期望时间时走此重载。
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY},
            allEntries = true)
    public ScheduleLesson executeSubstitute(ScheduleLesson oldLesson, Long targetTeacherId,
                                            LocalDateTime expectTime, Long operatorId,
                                            Long leaveId, Long applicantId) {
        return doExecute(oldLesson, targetTeacherId, expectTime, operatorId, leaveId, applicantId);
    }

    private ScheduleLesson doExecute(ScheduleLesson oldLesson, Long targetTeacherId,
                                     LocalDateTime expectTime, Long operatorId,
                                     Long leaveId, Long applicantId) {
        if (oldLesson == null) {
            throw new BusinessException(404, "原课次不存在或已删除，无法安排代课");
        }
        if (!Integer.valueOf(1).equals(oldLesson.getStatus())) {
            throw new BusinessException(409, "原课次已非待上课状态，无法安排代课");
        }
        if (targetTeacherId == null) {
            throw new BusinessException(400, "请选择代课教师");
        }
        if (targetTeacherId.equals(oldLesson.getTeacherId())) {
            throw new BusinessException(400, "代课教师不能与原课次教师相同");
        }
        // 目标教师角色与启用状态校验（防止停用/非教师账号被指定）
        User targetTeacher = userMapper.selectById(targetTeacherId);
        if (targetTeacher == null || !"TEACHER".equals(targetTeacher.getRoleCode())) {
            throw new BusinessException(404, "代课教师不存在");
        }
        if (!Integer.valueOf(1).equals(targetTeacher.getStatus())) {
            throw new BusinessException(409, "代课教师已停用，无法安排");
        }
        if (oldLesson.getStartTime() == null || oldLesson.getEndTime() == null) {
            throw new BusinessException(409, "原课次缺少上课时间，无法安排代课");
        }
        // 原教室可能已被软删除，替换课次不能静默引用孤立教室
        classroomService.validateClassroomExists(oldLesson.getClassroomId());

        Duration lessonDuration = Duration.between(oldLesson.getStartTime(), oldLesson.getEndTime());
        ScheduleLesson newLesson = new ScheduleLesson();
        newLesson.setClassId(oldLesson.getClassId());
        newLesson.setTeacherId(targetTeacherId);
        newLesson.setClassroomId(oldLesson.getClassroomId());
        newLesson.setPeriodId(oldLesson.getPeriodId());
        newLesson.setPeriodCount(oldLesson.getPeriodCount());
        newLesson.setStatus(1);
        if (expectTime == null) {
            newLesson.setLessonDate(oldLesson.getLessonDate());
            newLesson.setStartTime(oldLesson.getStartTime());
            newLesson.setEndTime(oldLesson.getEndTime());
        } else {
            newLesson.setLessonDate(expectTime.toLocalDate());
            newLesson.setStartTime(expectTime.toLocalTime());
            LocalTime newEnd = expectTime.toLocalTime().plus(lessonDuration);
            if (!newEnd.isAfter(expectTime.toLocalTime())) {
                throw new BusinessException(400, "代课后的课次不能跨越午夜（结束时间早于开始时间）");
            }
            newLesson.setEndTime(newEnd);
        }
        // 薪资/代课统计的唯一判据：sourceLessonId 非空
        newLesson.setSourceLessonId(oldLesson.getId());

        // 原课次 CAS 1→4 必须先做：代课新课次沿用原课次的班级/教室/时间，
// 若先检测冲突，检测会把「仍在 status=1 的原课次」当成自家冲突而必然 409
        // （教师请假批量代课、单节课调课指定代课两条入口都必然失败 —— INC-02 / INC-56）。
        // 事务回滚可保证后续任一步失败时原课次状态复原，因此提前 CAS 不引入脏状态。
        int lessonFlipped = scheduleLessonMapper.update(null, new LambdaUpdateWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getId, oldLesson.getId())
                .eq(ScheduleLesson::getStatus, 1)
                .set(ScheduleLesson::getStatus, 4));
        if (lessonFlipped == 0) {
            throw new BusinessException(409, "原课次已被处理，无法安排代课");
        }
        oldLesson.setStatus(4);

        // 冲突检测放在 CAS 之后：原课次已是 status=4，不会被 detect 成冲突；同时防止并发重复代课
        // INC-75：先取 schedule_lock 行锁再检测，保证「检测→插入」串行（详见 AdjustRequestServiceImpl 同处注释）
        scheduleLessonMapper.lockAutoSchedule();
        List<String> conflicts = scheduleConflictService.checkConflict(newLesson);
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "代课冲突：" + String.join("；", conflicts));
        }

        scheduleLessonMapper.insert(newLesson);

        // 回冲原课次已扣减的考勤课时（与调课审批同口径）
        attendanceService.reverseDeductByLessonId(oldLesson.getId(),
                operatorId != null ? operatorId : applicantId);

        if (lessonCompletionService != null) {
            lessonCompletionService.migrateLessonReferences(oldLesson, newLesson);
        }

        // INC-128：三步写库动作（翻转原课次、新增代课课次、回冲考勤）全部落审计日志，
        // 单节课调课指定代课（leaveId 为 null）同样记录，不再只有请假代课才有痕迹。
        // 代课直接决定薪资归属（新课次计薪给代课教师），必须可反查「谁把谁的课换给了谁」。
        if (operationLogService != null) {
            operationLogService.logStrict("SCHEDULE",
                    "代课执行：原课次 " + oldLesson.getId() + "（" + oldLesson.getLessonDate() + " "
                            + oldLesson.getStartTime() + "，原教师 " + oldLesson.getTeacherId()
                            + "）置为已代课，新增代课课次 " + newLesson.getId() + "（代课教师 "
                            + targetTeacherId + "，" + newLesson.getLessonDate() + " "
                            + newLesson.getStartTime() + "），并回冲原课次考勤扣减"
                            + (leaveId != null ? "，关联请假单 " + leaveId : "，来源：单节课调课/手动代课")
                            + "；代课课次计入代课教师薪资",
                    "SCHEDULE_LESSON", oldLesson.getId());
        }

        // 事务提交后通知受影响班级家长「课程教师变更」
        final Long notifyLeaveId = leaveId;
        runAfterCommit(() -> parentNotifyService.notifySubstitute(oldLesson, newLesson, notifyLeaveId));

        try {
            log.info("[substitute] oldLesson={} newLesson={} targetTeacher={} operator={} leave={}",
                    oldLesson.getId(), newLesson.getId(), targetTeacherId, operatorId, leaveId);
        } catch (Exception ignored) {
            // 日志失败不影响主业务
        }
        return newLesson;
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (Exception e) {
                        log.warn("代课家长通知发送失败（不影响主业务）", e);
                    }
                }
            });
        } else {
            try {
                action.run();
            } catch (Exception e) {
                log.warn("代课家长通知发送失败（不影响主业务）", e);
            }
        }
    }
}
