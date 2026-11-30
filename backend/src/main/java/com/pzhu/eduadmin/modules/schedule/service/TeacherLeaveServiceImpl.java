package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.schedule.dto.AffectedLessonVO;
import com.pzhu.eduadmin.modules.schedule.dto.LeaveDispatchResult;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveCreateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveDispatchRequest;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.Period;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.PeriodMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.TeacherLeaveMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.TeacherCourse;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.TeacherCourseMapper;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 教师请假与批量代课实现（V22）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherLeaveServiceImpl implements TeacherLeaveService {

    private final TeacherLeaveMapper teacherLeaveMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final PeriodMapper periodMapper;
    private final ClassroomMapper classroomMapper;
    private final UserMapper userMapper;
    private final TeacherCourseMapper teacherCourseMapper;
    private final SubstituteAssignmentService substituteAssignmentService;
    private final OperationLogService operationLogService;

    // ==================== 教师端 ====================

    @Override
    public TeacherLeave create(TeacherLeaveCreateRequest request, Long teacherId) {
        if (request.getEndDate().isBefore(request.getStartDate())) {
            throw new BusinessException(400, "请假结束日期不能早于开始日期");
        }
        List<ScheduleLesson> affected = queryPendingLessons(teacherId,
                request.getStartDate(), request.getEndDate());

        TeacherLeave leave = new TeacherLeave();
        leave.setTeacherId(teacherId);
        leave.setStartDate(request.getStartDate());
        leave.setEndDate(request.getEndDate());
        leave.setReason(request.getReason().trim());
        leave.setStatus(1);
        leave.setSnapshotLessonIds(joinLessonIds(affected));
        leave.setTotalLessonCount(affected.size());
        leave.setResolvedLessonCount(0);
        teacherLeaveMapper.insert(leave);
        return leave;
    }

    @Override
    public Page<TeacherLeave> pageByTeacher(Long teacherId, int pageNum, int pageSize) {
        Page<TeacherLeave> page = teacherLeaveMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<TeacherLeave>()
                        .eq(TeacherLeave::getTeacherId, teacherId)
                        .orderByDesc(TeacherLeave::getId));
        fillTeacherNames(page.getRecords());
        return page;
    }

    @Override
    public TeacherLeave cancel(Long id, Long teacherId) {
        TeacherLeave leave = teacherLeaveMapper.selectById(id);
        if (leave == null) {
            throw new BusinessException(404, "请假单不存在");
        }
        if (!Objects.equals(leave.getTeacherId(), teacherId)) {
            throw new BusinessException(403, "只能撤销本人的请假申请");
        }
        if (!Integer.valueOf(1).equals(leave.getStatus())) {
            throw new BusinessException(409, "仅待审核的请假申请可撤销");
        }
        // CAS 1→5：防止与审批并发时把已安排的请假单关闭
        int updated = teacherLeaveMapper.update(null, new LambdaUpdateWrapper<TeacherLeave>()
                .eq(TeacherLeave::getId, id)
                .eq(TeacherLeave::getStatus, 1)
                .set(TeacherLeave::getStatus, 5));
        if (updated == 0) {
            throw new BusinessException(409, "该请假申请已被处理，请刷新后重试");
        }
        leave.setStatus(5);
        return leave;
    }

    // ==================== 管理端 ====================

    @Override
    public Page<TeacherLeave> page(int pageNum, int pageSize, Integer status, Long teacherId) {
        LambdaQueryWrapper<TeacherLeave> wrapper = new LambdaQueryWrapper<TeacherLeave>()
                .eq(status != null, TeacherLeave::getStatus, status)
                .eq(teacherId != null, TeacherLeave::getTeacherId, teacherId)
                .orderByDesc(TeacherLeave::getId);
        Page<TeacherLeave> page = teacherLeaveMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        fillTeacherNames(page.getRecords());
        return page;
    }

    @Override
    public List<AffectedLessonVO> affectedLessons(Long id) {
        TeacherLeave leave = requireLeave(id);
        // 硬约束：审批时实时重查，不信任提交时的 snapshot_lesson_ids
        List<ScheduleLesson> lessons = queryPendingLessons(leave.getTeacherId(),
                leave.getStartDate(), leave.getEndDate());
        if (lessons.isEmpty()) {
            return List.of();
        }

        // 候选池基础数据（一次批量查询，避免逐节 N+1）
        List<User> activeTeachers = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getRoleCode, "TEACHER")
                .eq(User::getStatus, 1)
                .orderByAsc(User::getId));
        Set<Long> teacherIds = activeTeachers.stream().map(User::getId).collect(Collectors.toSet());
        Map<Long, Set<Long>> teacherCourseIds = new HashMap<>();
        if (!teacherIds.isEmpty()) {
            for (TeacherCourse tc : teacherCourseMapper.selectList(
                    new LambdaQueryWrapper<TeacherCourse>().in(TeacherCourse::getUserId, teacherIds))) {
                teacherCourseIds.computeIfAbsent(tc.getUserId(), k -> new HashSet<>()).add(tc.getCourseId());
            }
        }

        // 课次关联名称批量回填
        Set<Long> classIds = lessons.stream().map(ScheduleLesson::getClassId).collect(Collectors.toSet());
        Map<Long, ClassGroup> classMap = classIds.isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(classIds).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));
        Set<Long> courseIds = classMap.values().stream().map(ClassGroup::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Course> courseMap = courseIds.isEmpty() ? Map.of()
                : courseMapper.selectBatchIds(courseIds).stream()
                        .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
        Set<Long> periodIds = lessons.stream().map(ScheduleLesson::getPeriodId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> periodNameMap = periodIds.isEmpty() ? Map.of()
                : periodMapper.selectBatchIds(periodIds).stream()
                        .collect(Collectors.toMap(Period::getId, Period::getName, (a, b) -> a));
        Set<Long> roomIds = lessons.stream().map(ScheduleLesson::getClassroomId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> roomNameMap = roomIds.isEmpty() ? Map.of()
                : classroomMapper.selectBatchIds(roomIds).stream()
                        .filter(r -> r.getName() != null)
                        .collect(Collectors.toMap(Classroom::getId, Classroom::getName, (a, b) -> a));
        Map<Long, String> teacherNameMap = activeTeachers.stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank()
                                ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));

        // 同类别课程集合按 category 缓存
        Map<String, Set<Long>> categoryCourseCache = new HashMap<>();
        // 同一 date 的在排课次（用于候选教师冲突提示）按日期缓存
        Map<LocalDate, List<ScheduleLesson>> sameDayCache = new HashMap<>();
        // 已被待审调课单占用的课次（审批时会被跳过）
        Set<Long> pendingAdjustLessonIds = scheduleAdjustRequestMapper.selectList(
                        new LambdaQueryWrapper<ScheduleAdjustRequest>()
                                .in(ScheduleAdjustRequest::getLessonId,
                                        lessons.stream().map(ScheduleLesson::getId).toList())
                                .eq(ScheduleAdjustRequest::getStatus, 1))
                .stream().map(ScheduleAdjustRequest::getLessonId).collect(Collectors.toSet());

        List<AffectedLessonVO> result = new ArrayList<>();
        for (ScheduleLesson lesson : lessons) {
            AffectedLessonVO vo = new AffectedLessonVO();
            vo.setLessonId(lesson.getId());
            vo.setClassId(lesson.getClassId());
            vo.setLessonDate(lesson.getLessonDate());
            vo.setStartTime(lesson.getStartTime());
            vo.setEndTime(lesson.getEndTime());
            vo.setPeriodName(lesson.getPeriodId() != null
                    ? periodNameMap.getOrDefault(lesson.getPeriodId(), "") : "");
            vo.setClassroomName(lesson.getClassroomId() != null
                    ? roomNameMap.getOrDefault(lesson.getClassroomId(), "") : "");
            vo.setTeacherId(lesson.getTeacherId());
            vo.setTeacherName(teacherNameMap.getOrDefault(lesson.getTeacherId(), ""));
            vo.setPendingAdjust(pendingAdjustLessonIds.contains(lesson.getId()));

            ClassGroup cg = classMap.get(lesson.getClassId());
            Course course = null;
            if (cg != null) {
                vo.setClassName(cg.getClassName());
                vo.setCourseId(cg.getCourseId());
                course = cg.getCourseId() != null ? courseMap.get(cg.getCourseId()) : null;
                if (course != null) {
                    vo.setCourseName(course.getName());
                }
            }

            Set<Long> sameCategoryCourseIds = Set.of();
            if (course != null && course.getCategory() != null && !course.getCategory().isBlank()) {
                sameCategoryCourseIds = categoryCourseCache.computeIfAbsent(course.getCategory(), category ->
                        courseMapper.selectList(new LambdaQueryWrapper<Course>()
                                        .eq(Course::getCategory, category))
                                .stream().map(Course::getId).collect(Collectors.toSet()));
            }
            List<ScheduleLesson> sameDayLessons = sameDayCache.computeIfAbsent(lesson.getLessonDate(),
                    d -> scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                            .eq(ScheduleLesson::getLessonDate, d)
                            .in(ScheduleLesson::getStatus, 1, 2)));

            vo.setCandidates(buildCandidates(lesson, activeTeachers, teacherCourseIds,
                    course, sameCategoryCourseIds, teacherNameMap, sameDayLessons));
            result.add(vo);
        }
        return result;
    }

    @Override
    public LeaveDispatchResult approve(Long id, TeacherLeaveDispatchRequest request, Long auditorId) {
        TeacherLeave leave = requireLeave(id);
        if (!Integer.valueOf(1).equals(leave.getStatus())) {
            throw new BusinessException(409, "该请假单已处理，请刷新后重试");
        }
        return handleDispatch(leave, request, auditorId, true);
    }

    @Override
    public LeaveDispatchResult dispatch(Long id, TeacherLeaveDispatchRequest request, Long auditorId) {
        TeacherLeave leave = requireLeave(id);
        if (!Integer.valueOf(1).equals(leave.getStatus())
                && !Integer.valueOf(4).equals(leave.getStatus())) {
            throw new BusinessException(409, "仅待审核或部分已安排的请假单可补派");
        }
        return handleDispatch(leave, request, auditorId, false);
    }

    @Override
    public TeacherLeave reject(Long id, Long auditorId, String remark) {
        TeacherLeave leave = teacherLeaveMapper.selectById(id);
        if (leave == null) {
            throw new BusinessException(404, "请假单不存在");
        }
        if (!Integer.valueOf(1).equals(leave.getStatus())) {
            throw new BusinessException(409, "该请假单已处理，请刷新后重试");
        }
        int updated = teacherLeaveMapper.update(null, new LambdaUpdateWrapper<TeacherLeave>()
                .eq(TeacherLeave::getId, id)
                .eq(TeacherLeave::getStatus, 1)
                .set(TeacherLeave::getStatus, 3)
                .set(TeacherLeave::getAuditorId, auditorId)
                .set(TeacherLeave::getAuditRemark, remark));
        if (updated == 0) {
            throw new BusinessException(409, "该请假单已被处理，请刷新后重试");
        }
        leave.setStatus(3);
        leave.setAuditorId(auditorId);
        leave.setAuditRemark(remark);
        try {
            operationLogService.log("教师请假", "驳回教师请假（请假单id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }
        return leave;
    }

    // ==================== 批量代课 ====================

    private LeaveDispatchResult handleDispatch(TeacherLeave leave, TeacherLeaveDispatchRequest request,
                                               Long auditorId, boolean approving) {
        LeaveDispatchResult result = new LeaveDispatchResult();
        // 同一请求内重复提交同一课次时只处理一次，避免重复生成代课课次
        Map<Long, TeacherLeaveDispatchRequest.Assignment> assignments = new java.util.LinkedHashMap<>();
        for (TeacherLeaveDispatchRequest.Assignment a : request.getAssignments()) {
            assignments.putIfAbsent(a.getLessonId(), a);
        }

        for (TeacherLeaveDispatchRequest.Assignment assignment : assignments.values()) {
            LeaveDispatchResult.Detail detail = new LeaveDispatchResult.Detail();
            detail.setLessonId(assignment.getLessonId());
            detail.setTargetTeacherId(assignment.getTargetTeacherId());
            try {
                ScheduleLesson oldLesson = scheduleLessonMapper.selectById(assignment.getLessonId());
                String invalid = validateAssignment(leave, oldLesson, assignment.getTargetTeacherId());
                if (invalid != null) {
                    detail.setResult("FAILED");
                    detail.setMessage(invalid);
                    result.getDetails().add(detail);
                    result.setFailedCount(result.getFailedCount() + 1);
                    continue;
                }
                // 已有待审调课单：跳过并记录原因（不能直接安排，避免与原申请并发产生幽灵课次）
                Long pending = scheduleAdjustRequestMapper.selectCount(
                        new LambdaQueryWrapper<ScheduleAdjustRequest>()
                                .eq(ScheduleAdjustRequest::getLessonId, oldLesson.getId())
                                .eq(ScheduleAdjustRequest::getStatus, 1));
                if (pending != null && pending > 0) {
                    detail.setResult("SKIPPED");
                    detail.setMessage("该课次已有待审核调课申请，已跳过");
                    result.getDetails().add(detail);
                    result.setSkippedCount(result.getSkippedCount() + 1);
                    continue;
                }
                ScheduleLesson newLesson = substituteAssignmentService.assign(
                        leave, oldLesson, assignment.getTargetTeacherId(), auditorId);
                detail.setResult("RESOLVED");
                detail.setMessage("已安排代课");
                detail.setSubstituteLessonId(newLesson.getId());
                result.getDetails().add(detail);
                result.setResolvedCount(result.getResolvedCount() + 1);
            } catch (BusinessException e) {
                detail.setResult("FAILED");
                detail.setMessage(e.getMessage());
                result.getDetails().add(detail);
                result.setFailedCount(result.getFailedCount() + 1);
            } catch (Exception e) {
                log.warn("教师请假代课安排失败, leaveId={}, lessonId={}",
                        leave.getId(), assignment.getLessonId(), e);
                detail.setResult("FAILED");
                detail.setMessage("安排失败，请稍后重试");
                result.getDetails().add(detail);
                result.setFailedCount(result.getFailedCount() + 1);
            }
        }

        // 按「已生成代课记录 + 时段内仍待上课次」实时刷新进度与状态
        TeacherLeave refreshed = refreshProgress(leave, auditorId, request.getRemark());
        result.setStatus(refreshed.getStatus());
        result.setTotalLessonCount(refreshed.getTotalLessonCount());
        result.setResolvedLessonCount(refreshed.getResolvedLessonCount());

        // 部分成功/全部跳过都返回 200 + 三段结果，由前端展示明细
        try {
            operationLogService.log("教师请假", (approving ? "审批通过并安排代课" : "教师请假补派代课")
                    + "（请假单id=" + leave.getId() + "，已安排=" + result.getResolvedCount()
                    + "，跳过=" + result.getSkippedCount() + "，失败=" + result.getFailedCount() + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }
        return result;
    }

    /** 逐节校验归属/时段/状态；返回 null 表示通过，否则返回失败原因。 */
    private String validateAssignment(TeacherLeave leave, ScheduleLesson oldLesson, Long targetTeacherId) {
        if (oldLesson == null) {
            return "课次不存在或已删除";
        }
        if (!Objects.equals(oldLesson.getTeacherId(), leave.getTeacherId())) {
            return "课次不属于请假教师";
        }
        if (oldLesson.getLessonDate() == null
                || oldLesson.getLessonDate().isBefore(leave.getStartDate())
                || oldLesson.getLessonDate().isAfter(leave.getEndDate())) {
            return "课次不在请假时段内";
        }
        if (!Integer.valueOf(1).equals(oldLesson.getStatus())) {
            return "课次已非待上课状态，请刷新后重试";
        }
        if (Objects.equals(targetTeacherId, leave.getTeacherId())) {
            return "代课教师不能为请假教师本人";
        }
        return null;
    }

    /**
     * 刷新请假进度：已安排 = 本请假单生成的已通过调课记录（去重课次）；
     * 未解决 = 请假时段内该教师仍为待上课的课次。
     */
    private TeacherLeave refreshProgress(TeacherLeave leave, Long auditorId, String remark) {
        long resolved = scheduleAdjustRequestMapper.selectList(
                        new LambdaQueryWrapper<ScheduleAdjustRequest>()
                                .eq(ScheduleAdjustRequest::getLeaveId, leave.getId())
                                .eq(ScheduleAdjustRequest::getStatus, 2))
                .stream().map(ScheduleAdjustRequest::getLessonId).distinct().count();
        Long unresolvedObj = scheduleLessonMapper.selectCount(new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getTeacherId, leave.getTeacherId())
                .between(ScheduleLesson::getLessonDate, leave.getStartDate(), leave.getEndDate())
                .eq(ScheduleLesson::getStatus, 1));
        long unresolved = unresolvedObj != null ? unresolvedObj : 0L;
        int total = (int) (resolved + unresolved);

        Integer newStatus = leave.getStatus();
        if (resolved > 0 && unresolved == 0) {
            newStatus = 2;
        } else if (resolved > 0) {
            newStatus = 4;
        }

        LambdaUpdateWrapper<TeacherLeave> wrapper = new LambdaUpdateWrapper<TeacherLeave>()
                .eq(TeacherLeave::getId, leave.getId())
                .set(TeacherLeave::getTotalLessonCount, total)
                .set(TeacherLeave::getResolvedLessonCount, (int) resolved)
                .set(TeacherLeave::getStatus, newStatus)
                .set(auditorId != null, TeacherLeave::getAuditorId, auditorId);
        if (resolved > 0) {
            wrapper.set(TeacherLeave::getLastResolvedAt, LocalDateTime.now());
        }
        if (remark != null && !remark.isBlank()) {
            wrapper.set(TeacherLeave::getAuditRemark, remark.trim());
        }
        teacherLeaveMapper.update(null, wrapper);

        leave.setTotalLessonCount(total);
        leave.setResolvedLessonCount((int) resolved);
        leave.setStatus(newStatus);
        if (auditorId != null) {
            leave.setAuditorId(auditorId);
        }
        if (resolved > 0) {
            leave.setLastResolvedAt(LocalDateTime.now());
        }
        return leave;
    }

    // ==================== 候选教师池 ====================

    private List<AffectedLessonVO.CandidateTeacherVO> buildCandidates(
            ScheduleLesson lesson, List<User> activeTeachers,
            Map<Long, Set<Long>> teacherCourseIds, Course course,
            Set<Long> sameCategoryCourseIds, Map<Long, String> teacherNameMap,
            List<ScheduleLesson> sameDayLessons) {
        List<AffectedLessonVO.CandidateTeacherVO> candidates = new ArrayList<>();
        for (User teacher : activeTeachers) {
            if (Objects.equals(teacher.getId(), lesson.getTeacherId())) {
                continue;
            }
            Set<Long> courseIds = teacherCourseIds.getOrDefault(teacher.getId(), Set.of());
            int tier;
            String tierLabel;
            String matchedCourseName = null;
            if (course != null && courseIds.contains(course.getId())) {
                tier = 1;
                tierLabel = "精确匹配（可授该课程）";
                matchedCourseName = course.getName();
            } else if (!sameCategoryCourseIds.isEmpty()
                    && courseIds.stream().anyMatch(sameCategoryCourseIds::contains)) {
                tier = 2;
                tierLabel = "同学科（" + (course != null ? course.getCategory() : "") + "）";
            } else {
                tier = 3;
                tierLabel = "非该课程专长，请谨慎指定";
            }

            AffectedLessonVO.CandidateTeacherVO candidate = new AffectedLessonVO.CandidateTeacherVO();
            candidate.setTeacherId(teacher.getId());
            candidate.setTeacherName(teacherNameMap.getOrDefault(teacher.getId(),
                    teacher.getRealName() != null ? teacher.getRealName() : teacher.getUsername()));
            candidate.setTier(tier);
            candidate.setTierLabel(tierLabel);
            candidate.setMatchedCourseName(matchedCourseName);

            // 冲突提示：同一日期同一时间段已有待上课/已完成课次
            for (ScheduleLesson other : sameDayLessons) {
                if (!Objects.equals(other.getTeacherId(), teacher.getId())) {
                    continue;
                }
                if (!Objects.equals(other.getId(), lesson.getId())
                        && timeOverlaps(lesson, other)) {
                    candidate.setConflicted(true);
                    candidate.setConflictText("该教师同一时段已有排课（课次ID " + other.getId() + "）");
                    break;
                }
            }
            candidates.add(candidate);
        }
        candidates.sort(Comparator.comparing(AffectedLessonVO.CandidateTeacherVO::getTier)
                .thenComparing(AffectedLessonVO.CandidateTeacherVO::getTeacherName,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return candidates;
    }

    private boolean timeOverlaps(ScheduleLesson a, ScheduleLesson b) {
        LocalTime aStart = a.getStartTime();
        LocalTime aEnd = a.getEndTime();
        LocalTime bStart = b.getStartTime();
        LocalTime bEnd = b.getEndTime();
        if (aStart == null || aEnd == null || bStart == null || bEnd == null) {
            return false;
        }
        return aStart.isBefore(bEnd) && aEnd.isAfter(bStart);
    }

    // ==================== 工具 ====================

    private TeacherLeave requireLeave(Long id) {
        TeacherLeave leave = teacherLeaveMapper.selectById(id);
        if (leave == null) {
            throw new BusinessException(404, "请假单不存在");
        }
        return leave;
    }

    private List<ScheduleLesson> queryPendingLessons(Long teacherId, LocalDate start, LocalDate end) {
        return scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getTeacherId, teacherId)
                .between(ScheduleLesson::getLessonDate, start, end)
                .eq(ScheduleLesson::getStatus, 1)
                .orderByAsc(ScheduleLesson::getLessonDate)
                .orderByAsc(ScheduleLesson::getStartTime));
    }

    private String joinLessonIds(List<ScheduleLesson> lessons) {
        String joined = lessons.stream().map(l -> String.valueOf(l.getId()))
                .collect(Collectors.joining(","));
        if (joined.length() <= 1000) {
            return joined;
        }
        int cut = joined.lastIndexOf(',', 1000);
        return cut > 0 ? joined.substring(0, cut) : joined.substring(0, 1000);
    }

    private void fillTeacherNames(List<TeacherLeave> records) {
        if (records.isEmpty()) {
            return;
        }
        Set<Long> teacherIds = records.stream().map(TeacherLeave::getTeacherId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (teacherIds.isEmpty()) {
            return;
        }
        Map<Long, String> names = userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank()
                                ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        records.forEach(r -> r.setTeacherName(names.getOrDefault(r.getTeacherId(), "")));
    }
}
