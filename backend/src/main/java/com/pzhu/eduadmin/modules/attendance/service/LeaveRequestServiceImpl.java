package com.pzhu.eduadmin.modules.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
// INC-113：请假审批会写 attendance 与 lesson_flow（把课次改判为请假并回冲课时），
// 但本类此前一个 @CacheEvict 都没有，仪表盘与风险预警在 TTL 内仍按「到课」口径展示。
import org.springframework.cache.annotation.CacheEvict;
import com.pzhu.eduadmin.common.CacheNames;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class LeaveRequestServiceImpl implements LeaveRequestService {

    private final LeaveRequestMapper leaveRequestMapper;
    private final StudentMapper studentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final AttendanceMapper attendanceMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper classGroupMapper;
    private final com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper lessonAccountMapper;
    private final com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper lessonFlowMapper;
    private final com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    /** INC-162：撤销请假审批前的补课联动校验（可选依赖，纯单测环境未注入时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupLessonMapper;

    @Override
    public List<LeaveRequest> getByParent(Long parentUserId, Long studentId) {
        List<Long> boundStudentIds = null;
        if (studentId != null) {
            assertParentBound(parentUserId, studentId);
        } else {
            // 默认拉“全部请假”时只统计当前仍绑定学员，解绑后不再泄露其请假记录
            List<ParentStudent> bindings = parentStudentMapper == null ? null
                    : parentStudentMapper.selectList(new LambdaQueryWrapper<ParentStudent>()
                            .eq(ParentStudent::getParentUserId, parentUserId)
                            .select(ParentStudent::getStudentId));
            boundStudentIds = bindings == null ? List.of() : bindings.stream()
                    .map(ParentStudent::getStudentId)
                    .filter(java.util.Objects::nonNull).distinct().toList();
            if (boundStudentIds.isEmpty()) {
                return List.of();
            }
        }
        LambdaQueryWrapper<LeaveRequest> wrapper = new LambdaQueryWrapper<LeaveRequest>()
                .eq(LeaveRequest::getParentUserId, parentUserId)
                .eq(studentId != null, LeaveRequest::getStudentId, studentId)
                .in(studentId == null, LeaveRequest::getStudentId, boundStudentIds)
                .orderByDesc(LeaveRequest::getCreateTime);
        List<LeaveRequest> list = leaveRequestMapper.selectList(wrapper);
        populateNames(list);
        return list;
    }

    /**
     * 兼容旧调用（历史单测/内部脚本）：只按日期提交，不绑定课次。
     * 新入口 {@link #submitLeaveRequest(Long, Long, Long, LocalDate, String)} 已强制要求课次。
     */
    @Deprecated
    public LeaveRequest submitLeaveRequest(Long parentUserId, Long studentId, LocalDate lessonDate, String reason) {
        if (lessonDate == null) {
            throw new BusinessException(400, "请假日期不能为空");
        }
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        Long bindingCount = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (bindingCount == null || bindingCount == 0) {
            throw new BusinessException(403, "您与该学员没有绑定关系，无法提交请假申请");
        }
        Long existing = leaveRequestMapper.selectCount(new LambdaQueryWrapper<LeaveRequest>()
                .eq(LeaveRequest::getStudentId, studentId)
                .eq(LeaveRequest::getLessonDate, lessonDate)
                .in(LeaveRequest::getStatus, 1, 2));
        if (existing != null && existing > 0) {
            throw new BusinessException(409, "该日期已有请假申请，请勿重复提交");
        }
        LeaveRequest lr = new LeaveRequest();
        lr.setStudentId(studentId);
        lr.setParentUserId(parentUserId);
        lr.setLessonDate(lessonDate);
        lr.setReason(reason);
        lr.setStatus(1);
        leaveRequestMapper.insert(lr);
        return lr;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest submitLeaveRequest(Long parentUserId, Long studentId, Long scheduleId,
                                           LocalDate lessonDate, String reason) {
        if (scheduleId == null) {
            throw new BusinessException(400, "请选择要请假的具体课次");
        }
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 以课次日期为准，避免前端日期与课次不一致
        ScheduleLesson lesson = scheduleLessonMapper.selectById(scheduleId);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在或已删除");
        }
        if (!Integer.valueOf(1).equals(lesson.getStatus())) {
            throw new BusinessException(409, "该课次不是待上课状态，不能请假");
        }
        LocalDate targetDate = lesson.getLessonDate();
        if (targetDate == null || targetDate.isBefore(LocalDate.now())) {
            throw new BusinessException(400, "不可为过去的课次提交请假申请");
        }
        if (lesson.getStartTime() != null
                && LocalDateTime.of(targetDate, lesson.getStartTime()).isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "该课次已开始，不能在线请假；请联系教务处理");
        }
        // 课次必须属于该学员当前在班班级
        Long inClass = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getStudentId, studentId)
                .eq(ClassStudent::getClassId, lesson.getClassId())
                .eq(ClassStudent::getStatus, 1));
        if (inClass == null || inClass == 0) {
            throw new BusinessException(403, "该课次不属于学员当前在读班级");
        }
        Long bindingCount = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (bindingCount == null || bindingCount == 0) {
            throw new BusinessException(403, "您与该学员没有绑定关系，无法提交请假申请");
        }
        // 去重：同一学员同一课次已有待审核/已通过的请假
        Long existingCount = leaveRequestMapper.selectCount(
                new LambdaQueryWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getStudentId, studentId)
                        .eq(LeaveRequest::getScheduleId, scheduleId)
                        .in(LeaveRequest::getStatus, 1, 2));
        if (existingCount != null && existingCount > 0) {
            throw new BusinessException(409, "该课次已有请假申请，请勿重复提交");
        }

        LeaveRequest lr = new LeaveRequest();
        lr.setStudentId(studentId);
        lr.setParentUserId(parentUserId);
        lr.setScheduleId(scheduleId);
        lr.setLessonDate(targetDate);
        lr.setReason(reason);
        lr.setStatus(1);
        try {
            leaveRequestMapper.insert(lr);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BusinessException(409, "该课次已有请假申请，请勿重复提交");
        }
        return lr;
    }

    @Override
    public Page<LeaveRequest> pageAll(int pageNum, int pageSize, String keyword) {
        LambdaQueryWrapper<LeaveRequest> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            // keyword search: match against student name or reason
            // First find student ids matching keyword
            List<Student> matchedStudents = studentMapper.selectList(
                    new LambdaQueryWrapper<Student>().like(Student::getName, keyword));
            List<Long> studentIds = matchedStudents.stream().map(Student::getId).toList();

            wrapper.and(w -> {
                w.like(LeaveRequest::getReason, keyword);
                if (!studentIds.isEmpty()) {
                    w.or().in(LeaveRequest::getStudentId, studentIds);
                }
            });
        }
        wrapper.orderByDesc(LeaveRequest::getCreateTime);
        Page<LeaveRequest> page = leaveRequestMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest audit(Long id, Integer status, Long auditUserId, String remark) {
        if (status != 2 && status != 3) {
            throw new BusinessException(400, "审核状态只能为2(通过)或3(驳回)");
        }
        LeaveRequest lr = leaveRequestMapper.selectById(id);
        if (lr == null) {
            throw new BusinessException(404, "请假记录不存在");
        }
        if (lr.getStatus() != 1) {
            throw new BusinessException(409, "该请假申请已审核，不可重复操作");
        }
        // audit_remark 列为 VARCHAR(200)，超长在 MySQL 严格模式抛 "Data too long" → 500
        if (remark != null && remark.length() > 200) {
            throw new BusinessException(400, "审核备注不能超过200字");
        }

        // CAS 原子更新防止并发审核
        int updated = leaveRequestMapper.update(null,
                new LambdaUpdateWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getId, id)
                        .eq(LeaveRequest::getStatus, 1)
                        .set(LeaveRequest::getStatus, status)
                        .set(LeaveRequest::getAuditUserId, auditUserId)
                        .set(LeaveRequest::getAuditRemark, remark));
        if (updated == 0) {
            throw new BusinessException(409, "该请假申请已被处理，请刷新后重试");
        }
        // 同步更新内存对象状态
        lr.setStatus(status);
        lr.setAuditUserId(auditUserId);
        lr.setAuditRemark(remark);

        // 审核通过时自动创建考勤记录（status=3 请假, deductLessons=0）
        if (status == 2) {
            createLeaveAttendance(lr);
        }

        return lr;
    }

    /**
     * 审核通过时：只处理请假申请绑定的那一节课。
     * 历史数据可能没有 scheduleId：若当天仅一节匹配课次则回填，多节则要求先补选，避免按日误伤全部课次。
     */
    private void createLeaveAttendance(LeaveRequest lr) {
        ScheduleLesson lesson = resolveLeaveLesson(lr);
        if (lesson == null) {
            throw new BusinessException(409, "请假申请未绑定具体课次，且当天存在多节课，请先在教务端补选课次");
        }
        if (lesson.getLessonDate() != null && lesson.getStartTime() != null
                && LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime()).isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "该课次已开始，不能在线审批请假；请联系教务线下处理");
        }
        // INC-150：课次已随班级停用取消（3）或被调课替换（4）时，不能给它写请假考勤。
        // 原先只校验「未开始」，已取消的课次照样能审批通过并留下一条 status=3 的考勤行，
        // 而取消的课次本不该出现在任何统计里，后续撤销请假还会去回冲一条不存在的扣减。
        Integer lessonStatus = lesson.getStatus();
        if (lessonStatus != null && lessonStatus != 1) {
            throw new BusinessException(409, lessonStatus == 2
                    ? "该课次已完成，不能在线审批请假；请联系教务补录考勤"
                    : (lessonStatus == 3 ? "该课次已取消，无需请假，请驳回这条申请"
                            : "该课次已调课，请在调整后的课次上重新提交请假"));
        }
        // 学员必须仍在该课次班级在班，否则不能凭空补一条请假考勤
        Long inClass = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getStudentId, lr.getStudentId())
                .eq(ClassStudent::getClassId, lesson.getClassId())
                .eq(ClassStudent::getStatus, 1));
        if (inClass == null || inClass == 0) {
            // INC-114：原先这里只 log.warn + return。因为 audit() 已把请假单 CAS 成 2-已通过，
            // 静默返回等于「家长收到已通过、系统里却既无请假考勤也无课时回冲」，
            // 单据已成 2 无法重审，这节缺勤永久按已扣课时挂着。
            // 改为抛异常：本方法在 audit() 的 @Transactional 内，抛出后状态回滚，
            // 请假单停在 1-待审核，结论如实回传给操作人并可人工处理。
            throw new BusinessException(409, "该学员已不在此班级（已退班或已转班），无法自动登记请假考勤。"
                    + "请先在学员管理中确认去留：若为误操作可重新入班后再审批；若确已退班，请驳回该请假单");
        }
        // 回填 scheduleId，保证后续撤销/补课能定位到同一课次
        if (lr.getScheduleId() == null || !lr.getScheduleId().equals(lesson.getId())) {
            lr.setScheduleId(lesson.getId());
            lr.setLessonDate(lesson.getLessonDate());
            leaveRequestMapper.updateById(lr);
        }

        Attendance existing = attendanceMapper.selectOne(
                new LambdaQueryWrapper<Attendance>()
                        .eq(Attendance::getLessonId, lesson.getId())
                        .eq(Attendance::getStudentId, lr.getStudentId()));
        if (existing != null) {
            // 覆盖到课/迟到/缺勤：事后补请假通过后考勤必须转为请假，避免"请假已批但仍记缺勤"
            if (existing.getStatus() != null
                    && (existing.getStatus() == 1 || existing.getStatus() == 2 || existing.getStatus() == 4)) {
                if (existing.getDeductLessons() != null
                        && existing.getDeductLessons().compareTo(BigDecimal.ZERO) > 0) {
                    reverseAttendanceDeduction(existing, lesson);
                }
                existing.setStatus(3);
                existing.setDeductLessons(BigDecimal.ZERO);
                // INC-55：请假覆盖出勤时必须清掉欠费口径，否则该课次仍挂着 required/arrear，
                // 学员明明请假却显示欠课时，后续缴费核销会多扣一笔。
                existing.setRequiredLessons(BigDecimal.ZERO);
                existing.setArrearLessons(BigDecimal.ZERO);
                existing.setRemark("请假审批覆盖原出勤记录");
                attendanceMapper.updateById(existing);
            }
            return;
        }

        Attendance attendance = new Attendance();
        attendance.setStudentId(lr.getStudentId());
        attendance.setLessonId(lesson.getId());
        attendance.setStatus(3);
        attendance.setDeductLessons(BigDecimal.ZERO);
        attendance.setCheckTime(LocalDateTime.now());
        attendance.setRemark("请假审批自动创建");
        try {
            attendanceMapper.insert(attendance);
        } catch (DuplicateKeyException e) {
            Attendance conflicted = attendanceMapper.selectOne(
                    new LambdaQueryWrapper<Attendance>()
                            .eq(Attendance::getLessonId, lesson.getId())
                            .eq(Attendance::getStudentId, lr.getStudentId()));
            if (conflicted == null) {
                // REPEATABLE READ 下可能读不到对方事务刚提交的考勤；不可静默当成已处理，
                // 否则假条会被标记通过而考勤仍停在已扣课，造成口径不一致。
                throw new BusinessException(409, "考勤状态已变更，请重试");
            }
            if (conflicted.getStatus() != null
                    && (conflicted.getStatus() == 1 || conflicted.getStatus() == 2 || conflicted.getStatus() == 4)) {
                if (conflicted.getDeductLessons() != null
                        && conflicted.getDeductLessons().compareTo(BigDecimal.ZERO) > 0) {
                    reverseAttendanceDeduction(conflicted, lesson);
                }
                conflicted.setStatus(3);
                conflicted.setDeductLessons(BigDecimal.ZERO);
                conflicted.setRequiredLessons(BigDecimal.ZERO);
                conflicted.setArrearLessons(BigDecimal.ZERO);
                conflicted.setRemark("请假审批覆盖原出勤记录");
                attendanceMapper.updateById(conflicted);
            }
        }
    }

    /** 解析请假课次；历史记录 scheduleId 为空时仅当日唯一课次可自动回填。 */
    private ScheduleLesson resolveLeaveLesson(LeaveRequest lr) {
        if (lr.getScheduleId() != null) {
            return scheduleLessonMapper.selectById(lr.getScheduleId());
        }
        if (lr.getLessonDate() == null) return null;
        List<ClassStudent> enrollments = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, lr.getStudentId())
                        .eq(ClassStudent::getStatus, 1));
        if (enrollments.isEmpty()) return null;
        List<Long> classIds = enrollments.stream().map(ClassStudent::getClassId).toList();
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .eq(ScheduleLesson::getLessonDate, lr.getLessonDate())
                        .in(ScheduleLesson::getStatus, 1, 2));
        return lessons.size() == 1 ? lessons.get(0) : null;
    }

    @Override
    public Page<LeaveRequest> pageByTeacher(Long teacherId, int pageNum, int pageSize) {
        // V51：教师端只展示挂在自己课次上的请假单；历史 schedule_id 为空的数据
        // 才按「本人班级学员 + 本人当天有课」兜底，避免把同班学员向其他教师请的假泄露过来。
        List<ScheduleLesson> teacherLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .select(ScheduleLesson::getId, ScheduleLesson::getClassId, ScheduleLesson::getLessonDate));
        Set<Long> lessonIds = teacherLessons.stream().map(ScheduleLesson::getId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (lessonIds.isEmpty()) {
            return emptyPage(pageNum, pageSize);
        }
        Set<Long> classIds = teacherLessons.stream().map(ScheduleLesson::getClassId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<LocalDate> lessonDates = teacherLessons.stream().map(ScheduleLesson::getLessonDate)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        List<Long> studentIds = classIds.isEmpty() ? Collections.emptyList()
                : classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                                .in(ClassStudent::getClassId, classIds)
                                .eq(ClassStudent::getStatus, 1)
                                .select(ClassStudent::getStudentId))
                        .stream().map(ClassStudent::getStudentId).filter(java.util.Objects::nonNull).distinct().toList();

        LambdaQueryWrapper<LeaveRequest> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> {
            w.in(LeaveRequest::getScheduleId, lessonIds);
            if (!studentIds.isEmpty() && !lessonDates.isEmpty()) {
                w.or(x -> x.isNull(LeaveRequest::getScheduleId)
                        .in(LeaveRequest::getStudentId, studentIds)
                        .in(LeaveRequest::getLessonDate, lessonDates));
            }
        });
        wrapper.orderByDesc(LeaveRequest::getCreateTime);
        Page<LeaveRequest> page = leaveRequestMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateNames(page.getRecords());
        return page;
    }

    private Page<LeaveRequest> emptyPage(int pageNum, int pageSize) {
        Page<LeaveRequest> emptyPage = new Page<>(pageNum, pageSize);
        emptyPage.setRecords(Collections.emptyList());
        emptyPage.setTotal(0);
        return emptyPage;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest auditByTeacher(Long id, Integer status, Long auditUserId, String remark) {
        LeaveRequest lr = leaveRequestMapper.selectById(id);
        if (lr == null) throw new BusinessException(404, "请假记录不存在");
        assertTeacherAuthorized(lr, auditUserId);
        return audit(id, status, auditUserId, remark);
    }

    /** 校验教师是否有权审批/撤销该学员的请假申请 */
    private void assertTeacherAuthorized(LeaveRequest lr, Long teacherId) {
        // V51：已关联课次的请假单严格按课次归属判定，绝不回落到「同一天还教过该学员」的日期兜底，
        // 否则教师 A 可借同一天自己班的课越权审批教师 B 课次的请假单并改写考勤/扣课。
        if (lr.getScheduleId() != null) {
            ScheduleLesson lesson = scheduleLessonMapper.selectById(lr.getScheduleId());
            if (lesson == null || teacherId == null || !teacherId.equals(lesson.getTeacherId())) {
                throw new BusinessException(403, "该请假课次不属于您的授课范围，无法审批");
            }
            return;
        }

        // 历史记录（schedule_id 为空）才走 学员 -> 班级 -> 当天本人授课 链路兜底
        boolean authorized = false;
        if (lr.getLessonDate() != null && lr.getStudentId() != null) {
            List<ClassStudent> enrollments = classStudentMapper.selectList(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, lr.getStudentId())
                            .eq(ClassStudent::getStatus, 1));
            if (!enrollments.isEmpty()) {
                List<Long> classIds = enrollments.stream()
                        .map(ClassStudent::getClassId).collect(Collectors.toList());
                Long matchCount = scheduleLessonMapper.selectCount(
                        new LambdaQueryWrapper<ScheduleLesson>()
                                .in(ScheduleLesson::getClassId, classIds)
                                .eq(ScheduleLesson::getTeacherId, teacherId)
                                .eq(ScheduleLesson::getLessonDate, lr.getLessonDate())
                                .in(ScheduleLesson::getStatus, 1, 2));
                if (matchCount != null && matchCount > 0) {
                    authorized = true;
                }
            }
        }

        if (!authorized) {
            throw new BusinessException(403, "该学员不属于您的班级，无法审批");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest revokeApproval(Long id, Long operatorId, String reason) {
        LeaveRequest lr = leaveRequestMapper.selectById(id);
        if (lr == null) throw new BusinessException(404, "请假记录不存在");
        if (lr.getStatus() != null && lr.getStatus() == 1) {
            return lr; // 幂等：已回退到待审批
        }
        if (lr.getStatus() == null || lr.getStatus() != 2) {
            throw new BusinessException(409, "仅已通过的请假可撤销审批");
        }
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException(400, "撤销原因不能为空");
        }
        // INC-162：批准时系统会自动生成一条补课安排（见 audit → 补课链路）。
        // 撤销审批若不加联动，会出现「请假回到待审批、补课单却仍挂在课表上」：
        // 老师按补课排了教室，事后撤销才发现这条请假根本不该通过；
        // 已完成(1)的补课更麻烦——它的到课考勤是挂在这条请假上的，撤销后到课率无从回退。
        if (makeupLessonMapper != null) {
            Long activeMakeups = makeupLessonMapper.selectCount(
                    new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                            .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getLeaveRequestId, id)
                            .in(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 0, 1));
            if (activeMakeups != null && activeMakeups > 0) {
                throw new BusinessException(409,
                        "该请假已安排补课（待补课或已完成共 " + activeMakeups + " 条），请先取消补课安排再撤销审批");
            }
        }
        int updated = leaveRequestMapper.update(null,
                new LambdaUpdateWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getId, id)
                        .eq(LeaveRequest::getStatus, 2)
                        .set(LeaveRequest::getStatus, 1)
                        .set(LeaveRequest::getAuditUserId, null)
                        .set(LeaveRequest::getAuditRemark, null));
        if (updated == 0) {
            LeaveRequest latest = leaveRequestMapper.selectById(id);
            if (latest != null && latest.getStatus() != null && latest.getStatus() == 1) {
                return latest;
            }
            throw new BusinessException(409, "请假状态已变更，请刷新后重试");
        }
        // 恢复考勤为未录 + 反向扣回审批时回冲的课时
        restoreLeaveAttendance(lr);

        lr.setStatus(1);
        lr.setAuditUserId(null);
        lr.setAuditRemark(null);
        operationLogService.logStrict("考勤管理",
                "撤销请假审批（学员id=" + lr.getStudentId() + "，请假id=" + id + "，已通过→待审核，原因=" + reason + "）",
                "LEAVE_REQUEST", id);
        return lr;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest revokeApprovalByTeacher(Long id, Long teacherId, String reason) {
        LeaveRequest lr = leaveRequestMapper.selectById(id);
        if (lr == null) throw new BusinessException(404, "请假记录不存在");
        assertTeacherAuthorized(lr, teacherId);
        return revokeApproval(id, teacherId, reason);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LeaveRequest withdrawByParent(Long id, Long parentUserId, String reason) {
        LeaveRequest lr = leaveRequestMapper.selectById(id);
        if (lr == null) throw new BusinessException(404, "请假记录不存在");
        if (!java.util.Objects.equals(lr.getParentUserId(), parentUserId)) {
            throw new BusinessException(403, "无权撤回该请假申请");
        }
        assertParentBound(parentUserId, lr.getStudentId());
        if (lr.getStatus() != null && lr.getStatus() == 4) {
            return lr; // 幂等
        }
        if (lr.getStatus() == null || lr.getStatus() != 1) {
            throw new BusinessException(409, "仅待审批的请假申请可撤回");
        }
        String remark = StringUtils.hasText(reason) ? "家长撤回请假申请：" + reason : "家长撤回请假申请";
        int updated = leaveRequestMapper.update(null,
                new LambdaUpdateWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getId, id)
                        .eq(LeaveRequest::getStatus, 1)
                        .set(LeaveRequest::getStatus, 4)
                        .set(LeaveRequest::getAuditRemark, remark));
        if (updated == 0) {
            LeaveRequest latest = leaveRequestMapper.selectById(id);
            if (latest != null && latest.getStatus() != null && latest.getStatus() == 4) {
                return latest;
            }
            throw new BusinessException(409, "请假状态已变更，请刷新后重试");
        }
        lr.setStatus(4);
        lr.setAuditRemark(remark);
        operationLogService.logStrict("考勤管理",
                "家长撤回请假申请（学员id=" + lr.getStudentId() + "，请假id=" + id
                        + "，待审批→已撤回，原因=" + (StringUtils.hasText(reason) ? reason : "未填写") + "）",
                "LEAVE_REQUEST", id);
        return lr;
    }

    /** V43：解绑后的家长不能再查看/撤回该学员的请假单。 */
    private void assertParentBound(Long parentUserId, Long studentId) {
        if (parentUserId == null || studentId == null || parentStudentMapper == null) {
            return;
        }
        Long bound = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (bound == null || bound == 0) {
            throw new BusinessException(403, "您已与该学员解绑，无权访问或操作该学员的请假");
        }
    }

    /**
     * 撤销请假审批时：删除审批生成的请假考勤（恢复为未录），并扣回审批时回冲的课时。
     */
    private void restoreLeaveAttendance(LeaveRequest lr) {
        List<ScheduleLesson> lessons;
        if (lr.getScheduleId() != null) {
            // INC-07：只回滚本条请假绑定的那一节课。
            // 原实现按「学员当日全部在读班级课次」遍历，同一天另有已批请假（或手工记的请假）时，
            // 撤销这一条会把别节课的请假考勤一起删掉。
            ScheduleLesson target = scheduleLessonMapper.selectById(lr.getScheduleId());
            lessons = target == null ? List.of() : List.of(target);
        } else {
            // 历史数据无 scheduleId：退化为按日匹配，但只处理「审批自动生成/覆盖」的请假考勤
            List<ClassStudent> enrollments = classStudentMapper.selectList(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, lr.getStudentId())
                            .eq(ClassStudent::getStatus, 1));
            if (enrollments.isEmpty()) return;
            List<Long> classIds = enrollments.stream().map(ClassStudent::getClassId).toList();
            lessons = scheduleLessonMapper.selectList(
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getClassId, classIds)
                            .eq(ScheduleLesson::getLessonDate, lr.getLessonDate())
                            .in(ScheduleLesson::getStatus, 1, 2));
        }
        for (ScheduleLesson lesson : lessons) {
            Attendance attendance = attendanceMapper.selectOne(
                    new LambdaQueryWrapper<Attendance>()
                            .eq(Attendance::getLessonId, lesson.getId())
                            .eq(Attendance::getStudentId, lr.getStudentId()));
            if (attendance == null || attendance.getStatus() == null || attendance.getStatus() != 3) {
                continue;
            }
            // 无 scheduleId 的退化路径只清理由请假审批产生的考勤，避免误删教师手工记的请假
            if (lr.getScheduleId() == null && (attendance.getRemark() == null
                    || !attendance.getRemark().startsWith("请假审批"))) {
                continue;
            }
            // 审批时是否覆盖了原「到课/迟到」出勤记录（原记录已扣过课时并已回冲）
            boolean overwritten = attendance.getRemark() != null
                    && attendance.getRemark().startsWith("请假审批覆盖原出勤记录");
            // 统计审批时回冲的课时流水（sourceType=3 考勤，sourceId=考勤id）
            List<com.pzhu.eduadmin.modules.finance.entity.LessonFlow> flows = lessonFlowMapper.selectList(
                    new LambdaQueryWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonFlow>()
                            .eq(com.pzhu.eduadmin.modules.finance.entity.LessonFlow::getSourceType, 3)
                            .eq(com.pzhu.eduadmin.modules.finance.entity.LessonFlow::getSourceId, attendance.getId())
                            .eq(com.pzhu.eduadmin.modules.finance.entity.LessonFlow::getChangeType, 1)
                            .likeRight(com.pzhu.eduadmin.modules.finance.entity.LessonFlow::getRemark, "请假审批回冲"));
            BigDecimal refunded = flows.stream()
                    .map(com.pzhu.eduadmin.modules.finance.entity.LessonFlow::getChangeAmount)
                    .filter(java.util.Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (!overwritten) {
                // 审批时新建的请假考勤：没有原出勤、没有课时回冲，删除即恢复「未录」，不碰课时账户。
                attendanceMapper.deleteById(attendance.getId());
                continue;
            }
            // 覆盖了原出勤：原扣课时必须扣回，并且把考勤行恢复为出勤（而不是删除）。
            // 原实现扣回后直接 deleteById，账户扣了课时却没有考勤记录，
            // 老师重新点名会再扣一次（一节课扣 4 节）。原「到课/迟到」同一扣减口径，统一恢复为到课。
            if (refunded.compareTo(BigDecimal.ZERO) > 0) {
                Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(lesson.getClassId());
                if (courseId == null) {
                    throw new BusinessException(409, "课次班级不存在，无法撤销请假审批");
                }
                com.pzhu.eduadmin.modules.finance.entity.LessonAccount account = lessonAccountMapper.selectOne(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonAccount>()
                                .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getStudentId, lr.getStudentId())
                                .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getCourseId, courseId));
                if (account == null) {
                    throw new BusinessException(409, "课时账户不存在，无法撤销请假审批");
                }
                BigDecimal before = account.getRemainingLessons();
                if (before == null || before.compareTo(refunded) < 0) {
                    throw new BusinessException(409, "剩余课时不足，无法撤销请假审批");
                }
                BigDecimal after = before.subtract(refunded);
                int rows = lessonAccountMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonAccount>()
                                .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getId, account.getId())
                                .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getVersion, account.getVersion())
                                .set(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getRemainingLessons, after)
                                .set(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getVersion, account.getVersion() + 1));
                if (rows == 0) throw new BusinessException(409, "课时账户更新冲突，请重试");

                com.pzhu.eduadmin.modules.finance.entity.LessonFlow out = new com.pzhu.eduadmin.modules.finance.entity.LessonFlow();
                out.setAccountId(account.getId());
                out.setStudentId(lr.getStudentId());
                out.setLessonId(lesson.getId());
                out.setSourceType(3);
                out.setSourceId(attendance.getId());
                out.setChangeAmount(refunded.negate());
                out.setChangeType(2);
                out.setBeforeBalance(before);
                out.setAfterBalance(after);
                out.setRemark("撤销请假审批扣回课时");
                lessonFlowMapper.insert(out);
            }
            // 恢复原出勤记录：保持考勤行存在并带回扣减课时，避免重新点名造成二次扣课
            attendance.setStatus(1);
            attendance.setDeductLessons(refunded);
            attendance.setRequiredLessons(refunded);
            attendance.setArrearLessons(BigDecimal.ZERO);
            attendance.setRemark("撤销请假审批恢复原出勤记录");
            attendanceMapper.updateById(attendance);
        }
    }

    /** 填充请假记录的关联名称 */
    private void populateNames(List<LeaveRequest> list) {
        if (list == null || list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(LeaveRequest::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        // 历史请假可能引用已软删学员，绕过 @TableLogic 取名
        Map<Long, String> studentNames;
        if (studentIds.isEmpty()) {
            studentNames = Collections.emptyMap();
        } else {
            List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
            studentNames = raw.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> m.get("name") != null ? (String) m.get("name") : "",
                            (a, b) -> a));
        }
        for (LeaveRequest lr : list) {
            lr.setStudentName(studentNames.getOrDefault(lr.getStudentId(), ""));
        }
    }

    /**
     * 回冲已有出勤记录的课时扣减（请假审批覆盖出勤时调用）。
     */
    private void reverseAttendanceDeduction(Attendance attendance, ScheduleLesson lesson) {
        // 班级可能已软删，绕过 @TableLogic 查 courseId（与 AttendanceServiceImpl.reverseDeduct 一致），
        // 否则软删班级时此处静默 return 但调用方仍置 deduct=0，导致已扣课时永久丢失
        Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(lesson.getClassId());
        if (courseId == null) return;
        com.pzhu.eduadmin.modules.finance.entity.LessonAccount account = lessonAccountMapper.selectOne(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonAccount>()
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getStudentId, attendance.getStudentId())
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getCourseId, courseId));
        if (account == null) return;

        BigDecimal before = account.getRemainingLessons();
        BigDecimal after = before.add(attendance.getDeductLessons());
        int rows = lessonAccountMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonAccount>()
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getId, account.getId())
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getRemainingLessons, before)
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getVersion, account.getVersion())
                        .set(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getRemainingLessons, after)
                        .set(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getVersion, account.getVersion() + 1));
        if (rows == 0) throw new BusinessException(409, "课时账户更新冲突，请重试");

        com.pzhu.eduadmin.modules.finance.entity.LessonFlow flow = new com.pzhu.eduadmin.modules.finance.entity.LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(attendance.getStudentId());
        flow.setLessonId(attendance.getLessonId());
        flow.setSourceType(3);
        flow.setSourceId(attendance.getId());
        flow.setChangeAmount(attendance.getDeductLessons());
        flow.setChangeType(1);
        flow.setBeforeBalance(before);
        flow.setAfterBalance(after);
        flow.setRemark("请假审批回冲出勤扣减");
        lessonFlowMapper.insert(flow);
    }
}
