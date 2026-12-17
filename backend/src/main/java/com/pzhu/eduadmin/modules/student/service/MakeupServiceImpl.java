package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.common.TimeRules;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.dto.MakeupCreateRequest;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 补课安排服务（V18）：请假后补课预约闭环。
 *
 * <p>课时口径（核对结论）：现有考勤规则为「到课(1)/迟到(2)扣 1 课时，请假(3)/缺勤(4)不扣」
 * （AttendanceServiceImpl 强制服务端口径，且已有请假保护禁止覆盖），即<b>请假本身不扣课时</b>。
 * 因此补课完成不做任何课时增减，避免同一课时二次扣减。</p>
 *
 * <p>防重复预约：uk_leave_active(leave_request_id, status) —— 同一请假同时最多 1 条
 * 待补课(status=0)记录（DB 硬约束 + 业务层前置检查给出可读错误）；完成/取消后允许再次安排。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MakeupServiceImpl implements MakeupService {

    /** INC-161：补课时改写到课考勤的备注标记（撤销时据此识别，不能改文案）。 */
    static final String MAKEUP_ATTEND_REMARK = "补课到课（不扣课时）";
    /** INC-161：标记后拼接原始请假备注，撤销补课时还原。 */
    static final String MAKEUP_LEAVE_MARK = "｜原请假备注：";

    private final MakeupLessonMapper makeupLessonMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassroomMapper classroomMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final EntityNameResolver nameResolver;
    private final com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    /** 补课完成后写入到课记录（不扣课时），纳入家长考勤/出勤率/画像；测试环境可缺省。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceMapper attendanceMapper;

    /** 补课改写考勤影响薪资时复用考勤服务的薪资复核通知；测试环境可缺省。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceService attendanceService;

    private static final int STATUS_PENDING = 0;
    private static final int STATUS_COMPLETED = 1;
    private static final int STATUS_CANCELLED = 2;

    @Override
    public Page<MakeupVO> pageMakeups(int pageNum, int pageSize, Long studentId, Long courseId, Integer status) {
        LambdaQueryWrapper<MakeupLesson> wrapper = new LambdaQueryWrapper<>();
        if (studentId != null) {
            wrapper.eq(MakeupLesson::getStudentId, studentId);
        }
        if (courseId != null) {
            wrapper.eq(MakeupLesson::getCourseId, courseId);
        }
        if (status != null) {
            wrapper.eq(MakeupLesson::getStatus, status);
        }
        wrapper.orderByDesc(MakeupLesson::getId);
        Page<MakeupLesson> page = makeupLessonMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        Page<MakeupVO> voPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        voPage.setRecords(toVOs(page.getRecords()));
        return voPage;
    }

    @Override
    public List<MakeupVO> candidates(Long leaveRequestId) {
        LeaveRequest leave = requireApprovedLeave(leaveRequestId);
        Long courseId = resolveLeaveCourseId(leave);
        if (courseId == null) {
            throw new BusinessException(409, "无法确定该请假对应的课程（请假未关联课次且学员无在班班级）");
        }
        // 同课程的全部班级（不限目标班，插班补课可在同课程任意未结班班级的课次）
        List<ClassGroup> groups = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                .eq(ClassGroup::getCourseId, courseId)
                .eq(ClassGroup::getStatus, 1));
        if (groups.isEmpty()) {
            return List.of();
        }
        List<Long> classIds = groups.stream().map(ClassGroup::getId).toList();
        Map<Long, ClassGroup> classMap = groups.stream()
                .collect(Collectors.toMap(ClassGroup::getId, g -> g, (a, b) -> a));
        // 未来待上课次，排除原请假课次
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .eq(ScheduleLesson::getStatus, 1)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now())
                        .ne(leave.getScheduleId() != null, ScheduleLesson::getId, leave.getScheduleId())
                        .orderByAsc(ScheduleLesson::getLessonDate)
                        .orderByAsc(ScheduleLesson::getStartTime));
        // 候选课次 VO（status 置空表示候选，不是已存在的补课记录）
        List<MakeupVO> vos = new ArrayList<>(lessons.size());
        for (ScheduleLesson l : lessons) {
            MakeupVO vo = new MakeupVO();
            vo.setLeaveRequestId(leaveRequestId);
            vo.setStudentId(leave.getStudentId());
            vo.setStudentName(nameResolver.getStudentName(leave.getStudentId()));
            vo.setCourseName(nameResolver.getCourseName(courseId));
            vo.setTargetScheduleId(l.getId());
            vo.setClassId(l.getClassId());
            vo.setClassroomId(l.getClassroomId());
            vo.setTargetDate(l.getLessonDate());
            vo.setStartTime(l.getStartTime());
            vo.setEndTime(l.getEndTime());
            ClassGroup group = classMap.get(l.getClassId());
            if (group != null) {
                vo.setClassName(group.getClassName());
                if (group.getTeacherId() != null) {
                    vo.setTeacherName(nameResolver.getUserDisplayName(group.getTeacherId()));
                }
            }
            if (l.getClassroomId() != null) {
                Classroom room = classroomMapper.selectById(l.getClassroomId());
                if (room != null) {
                    vo.setClassroomName(room.getName());
                }
            }
            vos.add(vo);
        }
        return vos;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MakeupVO createMakeup(MakeupCreateRequest request, Long operatorId) {
        LeaveRequest leave = requireApprovedLeave(request.getLeaveRequestId());
        Long courseId = resolveLeaveCourseId(leave);
        if (courseId == null) {
            throw new BusinessException(409, "无法确定该请假对应的课程（请假未关联课次且学员无在班班级）");
        }
        // 1. 已存在有效补课 → 409（业务层前置检查给出可读错误；uk_leave_active 兜底）
        Long active = makeupLessonMapper.selectCount(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getLeaveRequestId, leave.getId())
                .eq(MakeupLesson::getStatus, STATUS_PENDING));
        if (active != null && active > 0) {
            throw new BusinessException(409, "该请假记录已存在待补课安排，请先完成或取消后再重新安排");
        }
        // 1.1 已完成补课拦截：同一请假只允许完成一次，防止“完成后再次安排”形成免费补课口子
        Long completed = makeupLessonMapper.selectCount(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getLeaveRequestId, leave.getId())
                .eq(MakeupLesson::getStatus, STATUS_COMPLETED));
        if (completed != null && completed > 0) {
            throw new BusinessException(409, "该请假已完成补课，不可重复安排");
        }
        // 2. 目标课次：存在、待上课、同课程、未来
        ScheduleLesson target = scheduleLessonMapper.selectById(request.getTargetScheduleId());
        if (target == null) {
            throw new BusinessException(404, "目标课次不存在");
        }
        if (target.getStatus() == null || target.getStatus() != 1) {
            throw new BusinessException(409, "目标课次不是待上课状态，无法插班");
        }
        if (target.getLessonDate() == null || target.getLessonDate().isBefore(LocalDate.now())) {
            throw new BusinessException(409, "目标课次已过期，请选择未来课次");
        }
        // A1：今天且已过开始时刻的目标课次同样拒绝（INC-60：原实现仅按日期校验，
        // 今天已上完的课仍可被选为补课目标，形成"补到已上完课次"的口子）
        TimeRules.assertNotPastStart(target.getLessonDate(), target.getStartTime(), "目标课次");
        ClassGroup targetClass = classGroupMapper.selectById(target.getClassId());
        if (targetClass == null || !courseId.equals(targetClass.getCourseId())) {
            throw new BusinessException(409, "目标课次与请假课程不属于同一课程，无法插班补课");
        }
        if (leave.getScheduleId() != null && leave.getScheduleId().equals(target.getId())) {
            throw new BusinessException(400, "不能补到原请假课次本身，请选择其他课次");
        }
        if (targetClass.getStatus() != null && !Integer.valueOf(1).equals(targetClass.getStatus())) {
            throw new BusinessException(409, "目标班级已关闭，无法补课");
        }
        // 目标班容量 = 在班学员 + 已排但未完成的补课人数
        Long activeCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, target.getClassId())
                .eq(ClassStudent::getStatus, 1));
        Long makeupCount = makeupLessonMapper.selectCount(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getTargetScheduleId, target.getId())
                .eq(MakeupLesson::getStatus, STATUS_PENDING));
        int max = targetClass.getMaxStudentCount() != null ? targetClass.getMaxStudentCount() : 0;
        long occupied = (activeCount != null ? activeCount : 0) + (makeupCount != null ? makeupCount : 0);
        if (max > 0 && occupied >= max) {
            throw new BusinessException(409, "目标课次所在班级已满（容量" + max + "），请换课次");
        }
        // 3. 学员时段冲突检测：学员其他在班班级在目标时段（同日期时间重叠）有课 → 409。
        //    目标课次所属班级也会出现在学员在班集合中（若已插班）——排除目标班级本身
        checkStudentScheduleConflict(leave.getStudentId(), target.getClassId(),
                target.getLessonDate(), target.getStartTime(), target.getEndTime());
        // 4. 落库
        MakeupLesson makeup = new MakeupLesson();
        makeup.setLeaveRequestId(leave.getId());
        makeup.setStudentId(leave.getStudentId());
        makeup.setCourseId(courseId);
        makeup.setOriginalScheduleId(leave.getScheduleId());
        makeup.setTargetScheduleId(target.getId());
        makeup.setStatus(STATUS_PENDING);
        makeup.setRemark(request.getRemark());
        makeup.setOperatorId(operatorId);
        try {
            makeupLessonMapper.insert(makeup);
        } catch (DuplicateKeyException e) {
            // 并发重复预约竞态：唯一键兜底
            throw new BusinessException(409, "该请假记录已存在待补课安排，请勿重复提交");
        }
        return toVO(makeup, target, targetClass);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public MakeupVO completeMakeup(Long id, Long operatorId) {
        MakeupLesson makeup = requireMakeup(id);
        if (makeup.getStatus() == null || makeup.getStatus() != STATUS_PENDING) {
            throw new BusinessException(409, "仅待补课记录可标记完成");
        }
        // INC-57：补课完成前置校验——目标课次必须存在且已开始，学员必须仍在读。
        // 原实现只做状态 CAS，可以给未来课次「预记到课」，也能给已退班学员记到课，
        // 直接虚高到课率并产生幽灵考勤。
        if (makeup.getTargetScheduleId() == null) {
            throw new BusinessException(409, "补课未绑定目标课次，无法标记完成");
        }
        ScheduleLesson targetLesson = scheduleLessonMapper.selectById(makeup.getTargetScheduleId());
        if (targetLesson == null) {
            throw new BusinessException(404, "补课目标课次不存在，无法标记完成");
        }
        // INC-161：目标课次被取消（3）或改判为已调课（4）后，补课安排已经失去落点，
        // 但补课单仍是 0-待补课，点「补课完成」会照常写一条到课考勤并计入到课率——
        // 学员其实没在任何一节课上出现过。
        Integer targetStatus = targetLesson.getStatus();
        if (targetStatus != null && targetStatus != 1 && targetStatus != 2) {
            throw new BusinessException(409, targetStatus == 3
                    ? "补课目标课次已取消，不能标记补课完成；请重新安排补课到有效课次"
                    : "补课目标课次已调课，原课次不再上课；请重新安排补课到调整后的课次");
        }
        if (targetLesson.getLessonDate() != null && targetLesson.getLessonDate().isAfter(java.time.LocalDate.now())) {
            throw new BusinessException(409, "目标课次尚未开始，不能标记补课完成");
        }
        // INC-60：只比日期会让"今天但已经上完/还没开始"的课次混过去。
        // 今天的目标课次必须已经开始（有开始时间时按时间点判断），否则补课到课是预记的假到课。
        if (targetLesson.getLessonDate() != null
                && targetLesson.getLessonDate().isEqual(java.time.LocalDate.now())
                && targetLesson.getStartTime() != null
                && LocalDateTime.of(targetLesson.getLessonDate(), targetLesson.getStartTime())
                        .isAfter(LocalDateTime.now())) {
            throw new BusinessException(409, "目标课次今天 " + targetLesson.getStartTime()
                    + " 才开始，尚未到上课时间，不能标记补课完成");
        }
        Long activeMembership = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getStudentId, makeup.getStudentId())
                .eq(ClassStudent::getStatus, 1));
        if (activeMembership == null || activeMembership == 0) {
            throw new BusinessException(409, "该学员已不在任何在读班级（可能已退班），无法完成补课");
        }
        // INC-161：只要求「在任意班级在读」是不够的——补课单绑的是本课程，学员若已转到别的课程、
        // 只靠另一门课的在籍就能把这门课的补课上完，到课率与课时台账对不上。
        // 因此再校验一层：目标课次所在班级或本课程其它班级必须有在读名单（老数据无 courseId 时沿用宽松口径）。
        if (makeup.getCourseId() != null) {
            boolean inTargetClass = targetLesson.getClassId() != null
                    && classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, makeup.getStudentId())
                            .eq(ClassStudent::getClassId, targetLesson.getClassId())
                            .eq(ClassStudent::getStatus, 1)) > 0;
            if (!inTargetClass) {
                List<Long> courseClassIds = classGroupMapper.selectList(
                                new LambdaQueryWrapper<ClassGroup>()
                                        .eq(ClassGroup::getCourseId, makeup.getCourseId())
                                        .select(ClassGroup::getId))
                        .stream().map(ClassGroup::getId).collect(Collectors.toList());
                boolean inCourse = !courseClassIds.isEmpty()
                        && classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                                .eq(ClassStudent::getStudentId, makeup.getStudentId())
                                .in(ClassStudent::getClassId, courseClassIds)
                                .eq(ClassStudent::getStatus, 1)) > 0;
                if (!inCourse) {
                    throw new BusinessException(409, "该学员已不在本课程的任何在读班级（可能已转课或退班），无法完成补课");
                }
            }
        }
        // CAS 0→1
        int updated = makeupLessonMapper.update(null, new LambdaUpdateWrapper<MakeupLesson>()
                .eq(MakeupLesson::getId, id)
                .eq(MakeupLesson::getStatus, STATUS_PENDING)
                .set(MakeupLesson::getStatus, STATUS_COMPLETED)
                .set(MakeupLesson::getCompletedAt, LocalDateTime.now())
                .set(MakeupLesson::getCompletedBy, operatorId));
        if (updated == 0) {
            throw new BusinessException(409, "补课状态已变更，请刷新后重试");
        }
        // 课时口径：请假(3)在考勤口径中不扣课时，补课完成不做课时增减，避免二次扣课
        recordMakeupAttendance(makeup);
        makeup.setStatus(STATUS_COMPLETED);
        makeup.setCompletedAt(LocalDateTime.now());
        makeup.setCompletedBy(operatorId);
        return toVOs(List.of(makeup)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public MakeupVO revokeComplete(Long id, Long operatorId, String reason) {
        MakeupLesson makeup = requireMakeup(id);
        if (makeup.getStatus() != null && makeup.getStatus() == STATUS_PENDING) {
            return toVOs(List.of(makeup)).get(0); // 幂等
        }
        if (makeup.getStatus() == null || makeup.getStatus() != STATUS_COMPLETED) {
            throw new BusinessException(409, "仅已完成的补课可撤销完成");
        }
        // 唯一键 uk_leave_active(leave_request_id, status) 保证同一请假只有一条待补课；
        // 若已存在待补课安排，回退会与其冲突，这里给出明确业务提示。
        Long pendingSiblings = makeupLessonMapper.selectCount(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getLeaveRequestId, makeup.getLeaveRequestId())
                .eq(MakeupLesson::getStatus, STATUS_PENDING)
                .ne(MakeupLesson::getId, id));
        if (pendingSiblings != null && pendingSiblings > 0) {
            throw new BusinessException(409, "该请假已存在待补课安排，请先处理待补课记录后再撤销");
        }
        int updated = makeupLessonMapper.update(null, new LambdaUpdateWrapper<MakeupLesson>()
                .eq(MakeupLesson::getId, id)
                .eq(MakeupLesson::getStatus, STATUS_COMPLETED)
                .set(MakeupLesson::getStatus, STATUS_PENDING)
                .set(MakeupLesson::getCompletedAt, null)
                .set(MakeupLesson::getCompletedBy, null));
        if (updated == 0) {
            MakeupLesson latest = makeupLessonMapper.selectById(id);
            if (latest != null && latest.getStatus() != null && latest.getStatus() == STATUS_PENDING) {
                return toVOs(List.of(latest)).get(0);
            }
            throw new BusinessException(409, "补课状态已变更，请刷新后重试");
        }
        makeup.setStatus(STATUS_PENDING);
        makeup.setCompletedAt(null);
        makeup.setCompletedBy(null);
        // INC-41：撤销完成必须回滚补课写入的考勤，否则目标课次会永久留下一条「补课到课」，
        // 到课率分子虚高，且重新完成时不会再次写入（被 existing 提前 return 掉）。
        if (makeup.getTargetScheduleId() != null) {
            Attendance makeupAttendance = attendanceMapper == null ? null
                    : attendanceMapper.selectOne(new LambdaQueryWrapper<Attendance>()
                    .eq(Attendance::getLessonId, makeup.getTargetScheduleId())
                    .eq(Attendance::getStudentId, makeup.getStudentId()));
            if (makeupAttendance != null && makeupAttendance.getRemark() != null
                    && makeupAttendance.getRemark().startsWith(MAKEUP_ATTEND_REMARK)) {
                // INC-161：如果这条考勤原本是「请假」记录被补课改写来的，撤销时必须还原成请假，
                // 而不是整行删掉——删除会让家长那条请假在考勤里彻底消失，
                // 到课率里少一个分母分子，且重新审批请假时也不再有任何痕迹。
                int mark = makeupAttendance.getRemark().indexOf(MAKEUP_LEAVE_MARK);
                if (mark >= 0) {
                    String original = makeupAttendance.getRemark()
                            .substring(mark + MAKEUP_LEAVE_MARK.length());
                    attendanceMapper.update(null, new LambdaUpdateWrapper<Attendance>()
                            .eq(Attendance::getId, makeupAttendance.getId())
                            .eq(Attendance::getStatus, 1)
                            .set(Attendance::getStatus, 3)
                            .set(Attendance::getDeductLessons, BigDecimal.ZERO)
                            .set(Attendance::getRequiredLessons, BigDecimal.ZERO)
                            .set(Attendance::getArrearLessons, BigDecimal.ZERO)
                            .set(Attendance::getCheckTime, null)
                            .set(Attendance::getRemark, original));
                    notifyAttendanceSalaryReview(makeup.getTargetScheduleId(), makeupAttendance.getId(),
                            1, 3, makeup.getStudentId());
                } else {
                    attendanceMapper.deleteById(makeupAttendance.getId());
                    notifyAttendanceSalaryReview(makeup.getTargetScheduleId(), makeupAttendance.getId(),
                            1, null, makeup.getStudentId());
                }
            }
        }
        operationLogService.logStrict("学员管理",
                "撤销补课完成（学员=" + nameResolver.getStudentName(makeup.getStudentId())
                        + "，补课id=" + id + "，已完成→待补课，原因=" + reason + "）",
                "MAKEUP", id);
        return toVOs(List.of(makeup)).get(0);
    }

    /**
     * 补课完成时为目标课次写一条「到课但不扣课时」的考勤记录。
     * 插班补课学员通常不在目标班级，不能走考勤提交（有在班校验），因此直接落库；
     * 若目标课次已存在该学员的考勤则不覆盖（以现场点名为准）。
     */
    private void recordMakeupAttendance(MakeupLesson makeup) {
        if (attendanceMapper == null || makeup.getTargetScheduleId() == null) return;
        Attendance existing = attendanceMapper.selectOne(new LambdaQueryWrapper<Attendance>()
                .eq(Attendance::getLessonId, makeup.getTargetScheduleId())
                .eq(Attendance::getStudentId, makeup.getStudentId()));
        if (existing != null) {
            // 目标课次可能已被请假审批预置为 status=3（同一天全班的请假记录）。
            // 补课完成说明学员实际到课：把该记录改为到课且不扣课时。
            if (existing.getStatus() != null && existing.getStatus() == 3) {
                // INC-161：改写前把原请假备注留在标记后面，撤销补课时据此还原，
                // 否则原记录被 deleteById 吞掉，家长那条请假在系统里彻底消失、到课率也回不去。
                String original = existing.getRemark() == null ? "" : existing.getRemark();
                existing.setStatus(1);
                existing.setDeductLessons(BigDecimal.ZERO);
                existing.setRequiredLessons(BigDecimal.ZERO);
                existing.setArrearLessons(BigDecimal.ZERO);
                existing.setCheckTime(LocalDateTime.now());
                existing.setRemark(MAKEUP_ATTEND_REMARK + MAKEUP_LEAVE_MARK + original);
                attendanceMapper.updateById(existing);
                notifyAttendanceSalaryReview(makeup.getTargetScheduleId(), existing.getId(),
                        3, 1, makeup.getStudentId());
            }
            return;
        }
        Attendance record = new Attendance();
        record.setLessonId(makeup.getTargetScheduleId());
        record.setStudentId(makeup.getStudentId());
        record.setStatus(1);
        record.setDeductLessons(BigDecimal.ZERO);
        record.setRequiredLessons(BigDecimal.ZERO);
        record.setArrearLessons(BigDecimal.ZERO);
        record.setCheckTime(LocalDateTime.now());
        record.setRemark(MAKEUP_ATTEND_REMARK);
        try {
            attendanceMapper.insert(record);
            notifyAttendanceSalaryReview(makeup.getTargetScheduleId(), record.getId(),
                    null, 1, makeup.getStudentId());
        } catch (DuplicateKeyException ignored) {
            // 并发下已由其他请求写入同课次考勤，忽略
        }
    }

    /** 补课改写考勤后，如果对应月份薪资已确认/已发放，生成「薪资待复核」待办。 */
    private void notifyAttendanceSalaryReview(Long lessonId, Long attendanceId, Integer oldStatus,
                                               Integer newStatus, Long studentId) {
        if (attendanceService == null || lessonId == null) return;
        try {
            ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
            if (lesson != null) {
                attendanceService.notifySalaryReviewOnAttendanceChange(
                        lesson, attendanceId, oldStatus, newStatus, studentId);
            }
        } catch (Exception e) {
            log.warn("补课改写考勤后通知薪资复核失败: lessonId={}, {}", lessonId, e.getMessage());
        }
    }

    @Override
    public MakeupVO getMakeup(Long id) {
        return toVOs(List.of(requireMakeup(id))).get(0);
    }

    @Override
    public List<MakeupVO> listByTargetSchedule(Long targetScheduleId) {
        if (targetScheduleId == null) {
            throw new BusinessException(400, "课次ID不能为空");
        }
        List<MakeupLesson> list = makeupLessonMapper.selectList(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getTargetScheduleId, targetScheduleId)
                .in(MakeupLesson::getStatus, STATUS_PENDING, STATUS_COMPLETED)
                .orderByAsc(MakeupLesson::getStatus)
                .orderByDesc(MakeupLesson::getId));
        return toVOs(list);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MakeupVO cancelMakeup(Long id, Long operatorId) {
        MakeupLesson makeup = requireMakeup(id);
        if (makeup.getStatus() == null || makeup.getStatus() != STATUS_PENDING) {
            throw new BusinessException(409, "仅待补课记录可取消");
        }
        int updated = makeupLessonMapper.update(null, new LambdaUpdateWrapper<MakeupLesson>()
                .eq(MakeupLesson::getId, id)
                .eq(MakeupLesson::getStatus, STATUS_PENDING)
                .set(MakeupLesson::getStatus, STATUS_CANCELLED));
        if (updated == 0) {
            throw new BusinessException(409, "补课状态已变更，请刷新后重试");
        }
        makeup.setStatus(STATUS_CANCELLED);
        return toVOs(List.of(makeup)).get(0);
    }

    @Override
    public List<MakeupVO> getParentMakeups(Long parentUserId, Long studentId) {
        Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (binding == null || binding == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
        return toVOs(makeupLessonMapper.selectList(new LambdaQueryWrapper<MakeupLesson>()
                .eq(MakeupLesson::getStudentId, studentId)
                .orderByDesc(MakeupLesson::getId)));
    }

    // ==================== 内部工具 ====================

    private MakeupLesson requireMakeup(Long id) {
        MakeupLesson makeup = makeupLessonMapper.selectById(id);
        if (makeup == null) {
            throw new BusinessException(404, "补课记录不存在");
        }
        return makeup;
    }

    private LeaveRequest requireApprovedLeave(Long leaveRequestId) {
        LeaveRequest leave = leaveRequestId == null ? null : leaveRequestMapper.selectById(leaveRequestId);
        if (leave == null) {
            throw new BusinessException(404, "请假记录不存在");
        }
        // 仅已批准（status=2）的请假可安排补课
        if (leave.getStatus() == null || leave.getStatus() != 2) {
            throw new BusinessException(409, "仅已批准的请假记录可安排补课");
        }
        return leave;
    }

    /**
     * 解析请假对应课程：leave_request 无 course_id 列（V18 口径核对结论），
     * 优先从关联课次 → 班级 → 课程推导；未关联课次时退化学员在班班级的课程
     * （多班在学且课程不一致时取第一条，业务上请假按课次发起，正常均有 schedule_id）。
     */
    private Long resolveLeaveCourseId(LeaveRequest leave) {
        if (leave.getScheduleId() != null) {
            ScheduleLesson lesson = scheduleLessonMapper.selectById(leave.getScheduleId());
            if (lesson != null && lesson.getClassId() != null) {
                ClassGroup group = classGroupMapper.selectById(lesson.getClassId());
                if (group != null) {
                    return group.getCourseId();
                }
            }
        }
        List<ClassStudent> active = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getStudentId, leave.getStudentId())
                .eq(ClassStudent::getStatus, 1));
        for (ClassStudent cs : active) {
            ClassGroup group = classGroupMapper.selectById(cs.getClassId());
            if (group != null && group.getCourseId() != null) {
                return group.getCourseId();
            }
        }
        return null;
    }

    /** 学员级时段冲突检测：排除目标课次所属班级（插班目标班不与自己冲突）。 */
    private void checkStudentScheduleConflict(Long studentId, Long excludeClassId,
                                              LocalDate date,
                                              java.time.LocalTime start, java.time.LocalTime end) {
        Set<Long> classIds = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId)
                .filter(cid -> excludeClassId == null || !cid.equals(excludeClassId))
                .collect(Collectors.toSet());
        if (classIds.isEmpty()) {
            return;
        }
        List<ScheduleLesson> conflicts = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .eq(ScheduleLesson::getLessonDate, date)
                        .eq(ScheduleLesson::getStatus, 1)
                        .lt(ScheduleLesson::getStartTime, end)
                        .gt(ScheduleLesson::getEndTime, start));
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "该时段与学员其他班级课次冲突，请更换补课课次");
        }
    }

    /** 补课记录 → VO（聚合目标课次/班级/教师/教室名称） */
    private List<MakeupVO> toVOs(List<MakeupLesson> makeups) {
        if (makeups == null || makeups.isEmpty()) {
            return List.of();
        }
        // 批量取目标课次
        Set<Long> scheduleIds = makeups.stream().map(MakeupLesson::getTargetScheduleId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ScheduleLesson> lessons = scheduleIds.isEmpty() ? Map.of()
                : scheduleLessonMapper.selectBatchIds(scheduleIds).stream()
                        .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
        // 原请假日期：优先 leave_request.lesson_date，缺失时回退 original_schedule_id 的课次日期
        Set<Long> leaveIds = makeups.stream().map(MakeupLesson::getLeaveRequestId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LeaveRequest> leaves = leaveIds.isEmpty() ? Map.of()
                : leaveRequestMapper.selectBatchIds(leaveIds).stream()
                        .collect(Collectors.toMap(LeaveRequest::getId, l -> l, (a, b) -> a));
        Set<Long> originalIds = makeups.stream().map(MakeupLesson::getOriginalScheduleId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ScheduleLesson> originalLessons = originalIds.isEmpty() ? Map.of()
                : scheduleLessonMapper.selectBatchIds(originalIds).stream()
                        .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
        // 批量取班级与教室
        Set<Long> classIds = lessons.values().stream().map(ScheduleLesson::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> classes = classIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(classIds).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));
        Set<Long> roomIds = lessons.values().stream().map(ScheduleLesson::getClassroomId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Classroom> rooms = roomIds.isEmpty() ? Map.of()
                : classroomMapper.selectBatchIds(roomIds).stream()
                        .collect(Collectors.toMap(Classroom::getId, r -> r, (a, b) -> a));

        List<MakeupVO> vos = new ArrayList<>(makeups.size());
        for (MakeupLesson m : makeups) {
            MakeupVO vo = new MakeupVO();
            vo.setId(m.getId());
            vo.setLeaveRequestId(m.getLeaveRequestId());
            vo.setStudentId(m.getStudentId());
            vo.setStudentName(nameResolver.getStudentName(m.getStudentId()));
            vo.setCourseName(nameResolver.getCourseName(m.getCourseId()));
            vo.setTargetScheduleId(m.getTargetScheduleId());
            vo.setStatus(m.getStatus());
            vo.setRemark(m.getRemark());
            vo.setCompletedAt(m.getCompletedAt());
            vo.setCompletedBy(m.getCompletedBy());
            vo.setCreatedAt(m.getCreatedAt());
            LeaveRequest leave = m.getLeaveRequestId() != null
                    ? leaves.get(m.getLeaveRequestId()) : null;
            if (leave != null) {
                vo.setOriginalLessonDate(leave.getLessonDate());
            } else {
                ScheduleLesson original = m.getOriginalScheduleId() != null
                        ? originalLessons.get(m.getOriginalScheduleId()) : null;
                if (original != null) {
                    vo.setOriginalLessonDate(original.getLessonDate());
                }
            }
            ScheduleLesson lesson = lessons.get(m.getTargetScheduleId());
            if (lesson != null) {
                vo.setTargetDate(lesson.getLessonDate());
                vo.setStartTime(lesson.getStartTime());
                vo.setEndTime(lesson.getEndTime());
                vo.setClassId(lesson.getClassId());
                vo.setClassroomId(lesson.getClassroomId());
                ClassGroup group = classes.get(lesson.getClassId());
                if (group != null) {
                    vo.setClassName(group.getClassName());
                }
                Classroom room = lesson.getClassroomId() != null
                        ? rooms.get(lesson.getClassroomId()) : null;
                if (room != null) {
                    vo.setClassroomName(room.getName());
                }
            }
            // 教师名经课次班级取（教师挂在班级上）
            if (vo.getClassId() != null) {
                ClassGroup group = classes.get(vo.getClassId());
                if (group != null && group.getTeacherId() != null) {
                    vo.setTeacherName(nameResolver.getUserDisplayName(group.getTeacherId()));
                }
            }
            vos.add(vo);
        }
        return vos;
    }

    /** 单条 VO（候选课次/新安排），聚合目标课次与班级信息 */
    private MakeupVO toVO(MakeupLesson makeup, ScheduleLesson target, ClassGroup targetClass) {
        MakeupVO vo = new MakeupVO();
        vo.setId(makeup.getId());
        vo.setLeaveRequestId(makeup.getLeaveRequestId());
        vo.setStudentId(makeup.getStudentId());
        vo.setStudentName(nameResolver.getStudentName(makeup.getStudentId()));
        vo.setCourseName(nameResolver.getCourseName(makeup.getCourseId()));
        vo.setTargetScheduleId(makeup.getTargetScheduleId());
        vo.setStatus(makeup.getStatus());
        vo.setRemark(makeup.getRemark());
        vo.setCompletedAt(makeup.getCompletedAt());
        vo.setCreatedAt(makeup.getCreatedAt());
        vo.setClassId(target.getClassId());
        vo.setClassroomId(target.getClassroomId());
        vo.setTargetDate(target.getLessonDate());
        vo.setStartTime(target.getStartTime());
        vo.setEndTime(target.getEndTime());
        if (targetClass != null) {
            vo.setClassName(targetClass.getClassName());
            if (targetClass.getTeacherId() != null) {
                vo.setTeacherName(nameResolver.getUserDisplayName(targetClass.getTeacherId()));
            }
        }
        if (target.getClassroomId() != null) {
            Classroom room = classroomMapper.selectById(target.getClassroomId());
            if (room != null) {
                vo.setClassroomName(room.getName());
            }
        }
        return vo;
    }
}
