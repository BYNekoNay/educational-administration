package com.pzhu.eduadmin.modules.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.CoursePackageMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryRuleMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleTemplate;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleTemplateMapper;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleConflictService;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class CourseServiceImpl implements CourseService {

    private static final com.fasterxml.jackson.databind.ObjectMapper SNAPSHOT_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final UserMapper userMapper;
    private final StudentMapper studentMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final ScheduleConflictService scheduleConflictService;
    private final EnrollmentMapper enrollmentMapper;
    private final RefundRecordMapper refundRecordMapper;
    /** INC-87：删课前需要检查该课程是否还有课时余额/欠费账户。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper lessonAccountMapper;
    /** INC-150：停用班级取消课次时复用结课侧的在途申请收尾，可选依赖便于单测。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService lessonCompletionService;
    /** INC-111：删除课程时释放课程附件归属。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;
    /** V43：移出班级时收尾在途请假/补课（可选依赖，单测为 null 时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.service.StudentService studentService;
    /** V43：移出班级时终止关联合同（可选依赖，单测为 null 时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper enrollmentContractMapper;
    /** V56：删课/删班前检查排课模板、薪资规则与课程套餐引用（可选依赖，单测为 null 时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ScheduleTemplateMapper scheduleTemplateMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SalaryRuleMapper salaryRuleMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CoursePackageMapper coursePackageMapper;

    /**
     * INC-96：教师改派需要通知原教师/新教师/家长。
     * 走字段注入而非构造参数，避免打断既有 {@code new CourseServiceImpl(...)} 单测。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.ParentNotifyService parentNotifyService;

    private static final Map<String, SFunction<Course, ?>> COURSE_SORT_MAP = Map.of(
            "id", Course::getId,
            "name", Course::getName,
            "price", Course::getPrice,
            "totalLessons", Course::getTotalLessons
    );

    @Override
    public Page<Course> pageCourses(int pageNum, int pageSize, String keyword, String sortField, String sortOrder) {
        LambdaQueryWrapper<Course> wrapper = new LambdaQueryWrapper<>();
        QueryHelper.applyKeyword(wrapper, keyword, Course::getName);
        QueryHelper.applySort(wrapper, sortField, sortOrder, COURSE_SORT_MAP, () -> wrapper.orderByDesc(Course::getId));
        return courseMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public Course getCourseById(Long id) {
        return courseMapper.selectById(id);
    }

    @Override
    public Course createCourse(Course course) {
        // V56：新建入口强制清空主键，避免前端残留编辑行 id 导致主键冲突 500
        course.setId(null);
        if (course.getName() == null || course.getName().isBlank()) {
            throw new BusinessException(400, "课程名称不能为空");
        }
        if (course.getPrice() == null || course.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课程价格必须大于0");
        }
        if (course.getTotalLessons() == null || course.getTotalLessons() <= 0) {
            throw new BusinessException(400, "课时总数必须大于0");
        }
        if (course.getStatus() != null && course.getStatus() != 0 && course.getStatus() != 1) {
            throw new BusinessException(400, "课程状态仅支持 0-停用、1-启用");
        }
        courseMapper.insert(course);
        return course;
    }

    @Override
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Course updateCourse(Course course) {
        Course existing = courseMapper.selectById(course.getId());
        if (existing == null) {
            throw new BusinessException(404, "课程不存在");
        }
        // 有缴费记录时禁止修改价格和课时数
        Long paymentCount = paymentRecordMapper.selectCount(
                new LambdaQueryWrapper<PaymentRecord>().eq(PaymentRecord::getCourseId, course.getId()));
        if (paymentCount > 0) {
            if (course.getPrice() != null && course.getPrice().compareTo(existing.getPrice()) != 0) {
                throw new BusinessException(409, "该课程已有缴费记录，不可修改价格");
            }
            if (course.getTotalLessons() != null && !course.getTotalLessons().equals(existing.getTotalLessons())) {
                throw new BusinessException(409, "该课程已有缴费记录，不可修改课时数");
            }
        }
        // 白名单更新：仅允许修改 name、price、totalLessons、status
        // INC-13：无缴费记录时也必须拦住 0/负数，否则可把价格改 0 后低价报名、把课时改负数
        if (course.getPrice() != null && course.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "课程价格必须大于0");
        }
        if (course.getTotalLessons() != null && course.getTotalLessons() <= 0) {
            throw new BusinessException(400, "课时总数必须大于0");
        }
        if (course.getName() != null && course.getName().isBlank()) {
            throw new BusinessException(400, "课程名称不能为空");
        }
        if (course.getStatus() != null && course.getStatus() != 0 && course.getStatus() != 1) {
            throw new BusinessException(400, "课程状态仅支持 0-停用、1-启用");
        }
        if (course.getName() != null) existing.setName(course.getName());
        if (course.getCategory() != null) existing.setCategory(course.getCategory());
        if (course.getPrice() != null) existing.setPrice(course.getPrice());
        if (course.getTotalLessons() != null) existing.setTotalLessons(course.getTotalLessons());
        if (course.getStatus() != null) existing.setStatus(course.getStatus());
        courseMapper.updateById(existing);
        return courseMapper.selectById(course.getId());
    }

    /**
     * INC-111：删除课程时释放其名下业务附件的归属（合同 PDF 等挂在报名上的文件）。
     * 可选依赖，纯单测 new 出来时为 null 即跳过。
     */
    private void releaseCourseFiles(Long courseId, Set<Long> classIds) {
        if (fileAssetService == null) {
            return;
        }
        java.util.List<Long> enrollmentIds = enrollmentMapper.selectList(
                        new LambdaQueryWrapper<Enrollment>()
                                .select(Enrollment::getId)
                                .and(w -> {
                                    w.eq(Enrollment::getCourseId, courseId);
                                    if (!classIds.isEmpty()) {
                                        w.or().in(Enrollment::getClassId, classIds);
                                    }
                                }))
                .stream().map(Enrollment::getId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        int released = 0;
        if (!enrollmentIds.isEmpty() && enrollmentContractMapper != null) {
            // 合同附件绑定在 enrollment_contract.id 上，不能拿 enrollment.id 直接释放
            java.util.List<Long> contractIds = enrollmentContractMapper.selectList(
                            new LambdaQueryWrapper<com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract>()
                                    .select(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getId)
                                    .in(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getEnrollmentId,
                                            enrollmentIds))
                    .stream()
                    .map(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getId)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());
            for (Long contractId : contractIds) {
                released += fileAssetService.releaseBiz(
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_ENROLLMENT_CONTRACT, contractId);
            }
        }
        if (released > 0) {
            operationLogService.log("课程管理", "删除课程时释放课程附件归属 " + released + " 个");
        }
    }

    /**
     * INC-87：删除课程前的资金与课时痕迹守卫。
     *
     * <p>只要该课程还挂着未了结的报名、任意缴费/退款记录，或还有学员存在课时余额（含欠费），
     * 就拒绝删除并提示先退费或转课——否则删课会让这些单据的 {@code course_id} 悬空，
     * 家长端「我的课程」少一门但钱还在，退班退费也算不出原单价。</p>
     */
    private void assertNoFinanceTrace(Long courseId, String courseName) {
        // 报名状态：1待审核 / 2待缴费 / 3已完成(已缴费) 为在途或有效，4已拒绝/5已失效/6已退费/7撤回 为终态。
        // 此前写成 IN (0,1)，既漏掉了 2-待缴费 与 3-已缴费，又查了一个不存在的状态 0。
        Long openEnrollments = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getCourseId, courseId)
                .in(Enrollment::getStatus, 1, 2, 3));
        if (openEnrollments != null && openEnrollments > 0) {
            throw new BusinessException(409, "「" + courseName + "」还有 " + openEnrollments
                    + " 条待审核/待缴费/已缴费的报名记录，请先处理报名（退班退费或转课）后再删除课程");
        }
        Long payments = paymentRecordMapper.selectCount(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getCourseId, courseId));
        long paymentCount = payments == null ? 0 : payments;
        // refund_record 上没有 course_id，退款是通过 payment_record_id 挂到课程的，需要一并计入痕迹
        long refundCount = 0;
        if (paymentCount > 0) {
            java.util.Set<Long> paymentIds = paymentRecordMapper.selectList(
                            new LambdaQueryWrapper<PaymentRecord>()
                                    .select(PaymentRecord::getId)
                                    .eq(PaymentRecord::getCourseId, courseId))
                    .stream().map(PaymentRecord::getId).collect(Collectors.toSet());
            if (!paymentIds.isEmpty()) {
                Long r = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                        .in(RefundRecord::getPaymentRecordId, paymentIds));
                refundCount = r == null ? 0 : r;
            }
        }
        long trace = paymentCount + refundCount;
        if (trace > 0) {
            throw new BusinessException(409, "「" + courseName + "」已产生 " + trace
                    + " 条缴费/退款流水，删除后这些单据将失去课程归属，请先为学员办理退费或转课");
        }
        // lessonAccountMapper 为可选注入（避免给构造器再加参数打断既有单测），为空时跳过该项检查
        // lesson_account 实际列只有 total_lessons / remaining_lessons 等，不存在 gift_lessons / owed_amount；
        // 直接引用不存在的列会让线上删除课程抛 SQLSyntaxErrorException。余额只看 remaining_lessons > 0。
        Long accounts = lessonAccountMapper == null ? null : lessonAccountMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<LessonAccount>()
                        .eq("course_id", courseId)
                        .gt("remaining_lessons", 0));
        if (accounts != null && accounts > 0) {
            throw new BusinessException(409, "「" + courseName + "」还有 " + accounts
                    + " 个学员课时账户存在剩余课时，请先结清（退班退费/转课）后再删除课程");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteCourse(Long id) {
        Long classCount = classGroupMapper.selectCount(new LambdaQueryWrapper<ClassGroup>()
                .eq(ClassGroup::getCourseId, id)
                // status<>0 在 SQL 中不匹配 NULL，NULL 状态班级会漏检 → 视为活跃一并拦截
                .and(w -> w.ne(ClassGroup::getStatus, 0).or().isNull(ClassGroup::getStatus)));
        if (classCount > 0) {
            throw new BusinessException(409, "该课程下存在活跃班级，无法删除");
        }
        // V56：课程被薪资规则或课程套餐引用时禁止删除，避免规则/套餐变成悬空引用
        if (salaryRuleMapper != null
                && salaryRuleMapper.selectCount(new LambdaQueryWrapper<SalaryRule>()
                        .eq(SalaryRule::getCourseId, id)) > 0) {
            throw new BusinessException(409, "该课程仍被薪资规则引用，请先删除或调整相关薪资规则");
        }
        if (coursePackageMapper != null
                && coursePackageMapper.selectCount(new LambdaQueryWrapper<CoursePackage>()
                        .eq(CoursePackage::getCourseId, id)) > 0) {
            throw new BusinessException(409, "该课程仍被课程套餐引用，请先删除或调整相关套餐");
        }
        // 检查是否有未来的排课（ScheduleLesson 只有 classId，需先取课程下的班级ID）
        Set<Long> courseClassIds = classGroupMapper.selectList(
                        new LambdaQueryWrapper<ClassGroup>().eq(ClassGroup::getCourseId, id))
                .stream().map(ClassGroup::getId).collect(Collectors.toSet());
        if (!courseClassIds.isEmpty()) {
            Long futureLessonCount = scheduleLessonMapper.selectCount(
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getClassId, courseClassIds)
                            .ge(ScheduleLesson::getLessonDate, LocalDate.now())
                            .in(ScheduleLesson::getStatus, 1, 2));
            if (futureLessonCount > 0) {
                throw new BusinessException(409, "该课程存在未来的排课记录，无法删除");
            }
        }
        Course course = courseMapper.selectById(id);
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        // INC-87：删课只挡了「活跃班级 + 未来排课」，没有挡财务与课时痕迹。
        // 结果是：仍有学员欠着这门课的课时余额、或留着历史缴费/退费单据时课程可以被删掉，
        // 之后退班退费算不出单价、财务报表的 course_id 变成悬空引用、家长端「我的课程」少一门课但钱还在。
        // 这里要求先退班退费或转课，把资金痕迹清干净再删。
        assertNoFinanceTrace(id, course.getName());
        // INC-111：课程删除后，挂在班级与报名上的附件（合同 PDF 等）既无人可读也永远不会被清理，
        // 还持续占用上传者配额。这里按课程下的班级/报名逐条释放归属。
        releaseCourseFiles(id, courseClassIds);
        operationLogService.log("课程管理", "删除课程（课程=" + course.getName() + "）");
        return courseMapper.deleteById(id) > 0;
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword, Long teacherId) {
        return pageClassGroups(pageNum, pageSize, keyword, null, teacherId, null);
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword,
                                            Long courseId, Long teacherId, Integer status) {
        return pageClassGroups(pageNum, pageSize, keyword, courseId, teacherId, status, null, null);
    }

    @Override
    public Page<ClassGroup> pageClassGroups(int pageNum, int pageSize, String keyword,
                                            Long courseId, Long teacherId, Integer status,
                                            String sortField, String sortOrder) {
        LambdaQueryWrapper<ClassGroup> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(ClassGroup::getClassName, keyword.trim());
        }
        if (courseId != null) {
            wrapper.eq(ClassGroup::getCourseId, courseId);
        }
        if (teacherId != null) {
            wrapper.eq(ClassGroup::getTeacherId, teacherId);
        }
        if (status != null) {
            wrapper.eq(ClassGroup::getStatus, status);
        }
        // INC-59：班级列表支持白名单排序（此前 sortField 被丢弃，表头排序箭头是假的）
        boolean asc = "asc".equalsIgnoreCase(sortOrder);
        String field = sortField == null ? "" : sortField;
        switch (field) {
            case "className" -> wrapper.orderBy(true, asc, ClassGroup::getClassName);
            case "maxStudentCount" -> wrapper.orderBy(true, asc, ClassGroup::getMaxStudentCount);
            case "startDate" -> wrapper.orderBy(true, asc, ClassGroup::getStartDate);
            case "status" -> wrapper.orderBy(true, asc, ClassGroup::getStatus);
            case "createTime" -> wrapper.orderBy(true, asc, ClassGroup::getCreateTime);
            // id 及未知字段：老行为，按 id 倒序（新建的班在前）
            default -> wrapper.orderByDesc(ClassGroup::getId);
        }

        Page<ClassGroup> page = classGroupMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        enrichClassGroupNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    // INC-96：教师改派会影响看板与教师维度统计，此前不清缓存，最长滞后一个 TTL
    @org.springframework.cache.annotation.CacheEvict(cacheNames = {CacheNames.DASHBOARD,
            CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public int transferTeacher(Long classId, Long teacherId) {
        ClassGroup group = classGroupMapper.selectById(classId);
        if (group == null) {
            throw new BusinessException(404, "班级不存在");
        }
        if (!Integer.valueOf(1).equals(group.getStatus())) {
            throw new BusinessException(409, "该班级未开放，无法变更任课教师");
        }

        com.pzhu.eduadmin.modules.user.entity.User teacher = userMapper.selectById(teacherId);
        if (teacher == null) {
            throw new BusinessException(404, "教师不存在");
        }
        if (!"TEACHER".equals(teacher.getRoleCode())) {
            throw new BusinessException(400, "目标用户不是教师");
        }
        if (!Integer.valueOf(1).equals(teacher.getStatus())) {
            throw new BusinessException(400, "该教师已离职或已停用，无法接任");
        }

        if (teacherId.equals(group.getTeacherId())) {
            return 0;
        }

        // 只更新 teacher_id，避免 updateById 全量覆盖其他字段
        ClassGroup patch = new ClassGroup();
        patch.setId(classId);
        patch.setTeacherId(teacherId);
        classGroupMapper.updateById(patch);

        // 只改「未完成且未来」的课次。status=2（已完成）绝不能动：
        // 薪资按 teacher_id + status=2 聚合，改了会静默重写历史账目。
        List<ScheduleLesson> futureLessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, classId)
                        .eq(ScheduleLesson::getStatus, 1)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now()));

        // 批量改派前逐节预检：新教师可能在这些时段已有课，不能等批量更新后再发现
        List<String> conflicts = new ArrayList<>();
        for (ScheduleLesson lesson : futureLessons) {
            lesson.setTeacherId(teacherId);
            conflicts.addAll(scheduleConflictService.checkConflict(lesson));
        }
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "变更任课教师存在排课冲突：" + String.join("；", conflicts));
        }

        int updated = 0;
        if (!futureLessons.isEmpty()) {
            List<Long> lessonIds = futureLessons.stream()
                    .map(ScheduleLesson::getId)
                    .collect(Collectors.toList());
            ScheduleLesson lessonPatch = new ScheduleLesson();
            lessonPatch.setTeacherId(teacherId);
            updated = scheduleLessonMapper.update(lessonPatch,
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getId, lessonIds)
                            .eq(ScheduleLesson::getStatus, 1));
            // INC-96：预检条数与实际改派条数必须一致。中间若有课次被并发结课/取消（status 已非 1），
            // 那节课仍归原教师，班级教师却已改成新教师，此后该节完成的课会计进原教师薪资、
            // 而出勤又出现在新教师课表上，账目与实际授课人对不上。
            if (updated != futureLessons.size()) {
                throw new BusinessException(409, "部分课次状态已变更（刚被结课或取消），改派未完成，请刷新后重试");
            }
        }

        // INC-96：改派必须让原教师、新教师、家长三方都收到通知，不能只改数据不留痕于当事人
        if (parentNotifyService != null && updated > 0) {
            try {
                parentNotifyService.notifyClassTeacherChanged(
                        classId, group.getTeacherId(), teacherId, updated);
            } catch (Exception e) {
                log.warn("教师改派通知失败: classId={}", classId, e);
            }
        }

        operationLogService.log("班级管理",
                "变更任课教师（班级=" + group.getClassName() + "，原教师="
                        + nameResolver.getUserDisplayName(group.getTeacherId())
                        + "，新教师=" + teacher.getRealName()
                        + "，改派课次=" + updated + "）");
        return updated;
    }

    private void enrichClassGroupNames(List<ClassGroup> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        // 查询课程名称（绕过 @TableLogic，包含已软删课程）
        Set<Long> courseIds = records.stream().map(ClassGroup::getCourseId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> courseNameMap;
        if (!courseIds.isEmpty()) {
            List<Map<String, Object>> rawCourses = courseMapper.selectNamesByIdsIncludeDeleted(courseIds);
            courseNameMap = rawCourses.stream().collect(Collectors.toMap(
                    m -> ((Number) m.get("id")).longValue(),
                    m -> (String) m.get("name") != null ? (String) m.get("name") : "未知课程",
                    (a, b) -> a));
        } else {
            courseNameMap = Collections.emptyMap();
        }
        // 查询教师姓名（绕过 @TableLogic，包含已软删教师）
        Set<Long> teacherIds = records.stream().map(ClassGroup::getTeacherId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> teacherNameMap;
        if (!teacherIds.isEmpty()) {
            List<Map<String, Object>> rawUsers = userMapper.selectNamesByIdsIncludeDeleted(teacherIds);
            teacherNameMap = rawUsers.stream().collect(Collectors.toMap(
                    m -> ((Number) m.get("id")).longValue(),
                    m -> {
                        String realName = (String) m.get("real_name");
                        String username = (String) m.get("username");
                        return realName != null && !realName.isBlank() ? realName : username;
                    },
                    (a, b) -> a));
        } else {
            teacherNameMap = Collections.emptyMap();
        }
        // 查询在班人数（status=1）
        Set<Long> classIds = records.stream().map(ClassGroup::getId).filter(id -> id != null).collect(Collectors.toSet());
        Map<Long, Integer> studentCountMap = new HashMap<>();
        if (!classIds.isEmpty()) {
            List<Map<String, Object>> rawCounts = classStudentMapper.countActiveStudentsByClassIds(classIds);
            for (Map<String, Object> row : rawCounts) {
                Object classIdObj = row.get("classId");
                Object cntObj = row.get("cnt");
                if (classIdObj != null && cntObj != null) {
                    studentCountMap.put(((Number) classIdObj).longValue(),
                                        ((Number) cntObj).intValue());
                }
            }
        }
        // 回填
        records.forEach(c -> {
            c.setCourseName(courseNameMap.getOrDefault(c.getCourseId(), "未知课程"));
            c.setTeacherName(teacherNameMap.getOrDefault(c.getTeacherId(), "未知教师"));
            c.setCurrentStudentCount(studentCountMap.getOrDefault(c.getId(), 0));
        });
    }

    @Override
    public ClassGroup getClassGroupById(Long id) {
        return classGroupMapper.selectById(id);
    }

    @Override
    public ClassGroup createClassGroup(ClassGroup classGroup) {
        if (classGroup.getClassName() == null || classGroup.getClassName().isBlank()) {
            throw new BusinessException(400, "班级名称不能为空");
        }
        if (classGroup.getStatus() != null && classGroup.getStatus() != 0 && classGroup.getStatus() != 1) {
            throw new BusinessException(400, "班级状态仅支持 0-停用、1-启用");
        }
        // 校验 courseId 指向存在的课程，防止创建孤立班级（破坏课程→班级导航与统计）
        if (classGroup.getCourseId() == null || courseMapper.selectById(classGroup.getCourseId()) == null) {
            throw new BusinessException(404, "所选课程不存在");
        }
        int classType = classGroup.getClassType() != null ? classGroup.getClassType() : 2;
        if (classType < 1 || classType > 3) {
            throw new BusinessException(400, "班型仅支持 1-1对1、2-小班、3-大班");
        }
        classGroup.setClassType(classType);
        if (classType == 1) {
            // 1对1 班型有效容量恒为 1
            classGroup.setMaxStudentCount(1);
        } else if (classGroup.getMaxStudentCount() != null && classGroup.getMaxStudentCount() <= 0) {
            throw new BusinessException(400, "班级容量必须大于0");
        }
        classGroupMapper.insert(classGroup);
        return classGroup;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY},
            allEntries = true)
    public ClassGroup updateClassGroup(ClassGroup classGroup) {
        if (classGroup.getMaxStudentCount() != null && classGroup.getMaxStudentCount() <= 0) {
            throw new BusinessException(400, "班级容量必须大于0");
        }
        if (classGroup.getClassName() != null && classGroup.getClassName().isBlank()) {
            throw new BusinessException(400, "班级名称不能为空");
        }
        if (classGroup.getStatus() != null && classGroup.getStatus() != 0 && classGroup.getStatus() != 1) {
            throw new BusinessException(400, "班级状态仅支持 0-停用、1-启用");
        }
        // 校验班级存在
        ClassGroup existing = classGroupMapper.selectById(classGroup.getId());
        if (existing == null) {
            throw new BusinessException(404, "班级不存在");
        }
        int classType = classGroup.getClassType() != null ? classGroup.getClassType() : existing.getClassType();
        if (classType < 1 || classType > 3) {
            throw new BusinessException(400, "班型仅支持 1-1对1、2-小班、3-大班");
        }
        Long activeCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classGroup.getId())
                .eq(ClassStudent::getStatus, 1));
        long occupiedCount = (activeCount == null ? 0L : activeCount)
                + countReservedSeats(classGroup.getId(), null);
        if (classType == 1) {
            if (occupiedCount > 1) {
                throw new BusinessException(409, "1对1班型仅允许1名在班学员（含待缴费留位），当前已占用 " + occupiedCount + " 名");
            }
            existing.setMaxStudentCount(1);
        } else if (classGroup.getMaxStudentCount() != null) {
            existing.setMaxStudentCount(classGroup.getMaxStudentCount());
        }
        existing.setClassType(classType);
        // 容量不得低于当前已占用名额（在班 + 待审核/待缴费留位），避免容量 5 人、实际占位 8 人的矛盾数据
        int effectiveMax = effectiveCapacity(existing);
        if (effectiveMax > 0 && occupiedCount > effectiveMax) {
            throw new BusinessException(409, "班级容量不能小于当前占用名额（在班+待缴费留位 " + occupiedCount + " 名）");
        }
        if (classGroup.getStatus() != null && Integer.valueOf(0).equals(classGroup.getStatus())
                && activeCount != null && activeCount > 0) {
            throw new BusinessException(409, "班级仍有 " + activeCount + " 名在读学员，不能关闭；请先转班或退班");
        }
        // INC-81：停用班级必须同时处置该班的未上课程。此前只改 class_group.status=0，
        // 课表上未来课次照常存在、照常能点名、照常计入教师薪资与看板，
        // 等于「班级已停用但课还在上」，教务看不到任何提醒。
        // 现在要求调用方显式选择：不传 cancelFutureLessons 直接 409 并给出未来课次数量。
        boolean disabling = classGroup.getStatus() != null && Integer.valueOf(0).equals(classGroup.getStatus())
                && !Integer.valueOf(0).equals(existing.getStatus());
        List<ScheduleLesson> futureLessons = Collections.emptyList();
        if (disabling) {
            futureLessons = scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                    .eq(ScheduleLesson::getClassId, classGroup.getId())
                    .eq(ScheduleLesson::getStatus, 1)
                    .ge(ScheduleLesson::getLessonDate, LocalDate.now()));
            if (!futureLessons.isEmpty() && !Boolean.TRUE.equals(classGroup.getCancelFutureLessons())) {
                throw new BusinessException(409, "该班级还有 " + futureLessons.size()
                        + " 节未上课程，停用前请选择是否同时取消这些课次");
            }
        }
        // 白名单字段拷贝，禁止 mass assignment。courseId 创建后不可变更（否则破坏与既有报名的引用完整性），
        // createTime/updateTime 等服务端字段一律不接收客户端值。
        if (classGroup.getClassName() != null) existing.setClassName(classGroup.getClassName());
        // 教师变更只能走 transferTeacher：这里直接写会只改班级、不改未来课次，导致班级与课表分叉
        if (classGroup.getStartDate() != null) existing.setStartDate(classGroup.getStartDate());
        if (classGroup.getStatus() != null) existing.setStatus(classGroup.getStatus());
        classGroupMapper.updateById(existing);
        // INC-81：停用时批量取消未上课程（status 1→3 已取消），统计/薪资/点名随即自动排除这些课次
        if (disabling && !futureLessons.isEmpty()) {
            List<Long> lessonIds = futureLessons.stream().map(ScheduleLesson::getId).toList();
            int cancelled = scheduleLessonMapper.update(null, new LambdaUpdateWrapper<ScheduleLesson>()
                    .in(ScheduleLesson::getId, lessonIds)
                    .eq(ScheduleLesson::getStatus, 1)
                    .set(ScheduleLesson::getStatus, 3));
            log.info("停用班级同时取消未上课程：classId={}, 计划 {} 节，实际取消 {} 节",
                    classGroup.getId(), lessonIds.size(), cancelled);
            // INC-150：课次被取消后，挂在这些课次上的待审调课单/待审请假单/待补课记录
            // 全部失去意义。此前只有定时结课会收尾，班级停用不收尾 → 调课单停在「待审批」，
            // 教务点通过因课次状态非 1 被 409（死单），请假单被批准后还会往已取消的课次写考勤。
            if (lessonCompletionService != null) {
                for (ScheduleLesson lesson : futureLessons) {
                    try {
                        lessonCompletionService.invalidatePendingRequests(lesson, "课次已随班级停用取消");
                    } catch (Exception e) {
                        log.warn("停用班级收尾在途申请失败: lessonId={}", lesson.getId(), e);
                    }
                }
            }
            if (parentNotifyService != null) {
                try {
                    parentNotifyService.notifyClassDisabled(classGroup.getId(), lessonIds.size());
                } catch (Exception e) {
                    log.warn("停用班级通知失败: classId={}", classGroup.getId(), e);
                }
            }
            try {
                operationLogService.log("班级管理", "停用班级并取消 " + lessonIds.size()
                        + " 节未上课程（班级=" + nameResolver.getClassName(classGroup.getId()) + "）");
            } catch (Exception e) {
                log.warn("停用班级操作日志写入失败", e);
            }
        }
        return classGroupMapper.selectById(classGroup.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean deleteClassGroup(Long id) {
        Long studentCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, id)
                .eq(ClassStudent::getStatus, 1));
        if (studentCount > 0) {
            throw new BusinessException(409, "该班级中存在学员，无法删除");
        }
        // 检查是否有未来的排课
        Long futureLessonCount = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, id)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now())
                        .in(ScheduleLesson::getStatus, 1, 2));
        if (futureLessonCount > 0) {
            throw new BusinessException(409, "该班级存在未来的排课记录，无法删除");
        }
        // INC-38：只查在班学员和未来课次不够——
        // ① 历史课次一旦失去班级引用，考勤/课消/统计页的班级维度会全部变空；
        // ② enrollment.class_id 仍指向该班的有效报名会变成悬空引用，缴费/改班/退费都会 404。
        Long anyLessonCount = scheduleLessonMapper.selectCount(
                new LambdaQueryWrapper<ScheduleLesson>().eq(ScheduleLesson::getClassId, id));
        if (anyLessonCount > 0) {
            throw new BusinessException(409, "该班级存在历史课次记录（" + anyLessonCount
                    + " 节），为保留考勤与课消台账，请改为「结班」而不是删除");
        }
        Long activeEnrollmentCount = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getClassId, id)
                .in(Enrollment::getStatus, 1, 2, 3));
        if (activeEnrollmentCount > 0) {
            throw new BusinessException(409, "该班级仍有 " + activeEnrollmentCount
                    + " 条报名记录指向它，请先处理报名（退班/改班）再删除");
        }
        // V56：排课模板引用班级时禁止删除，否则模板生成课次会落到不存在的班级
        if (scheduleTemplateMapper != null
                && scheduleTemplateMapper.selectCount(new LambdaQueryWrapper<ScheduleTemplate>()
                        .eq(ScheduleTemplate::getClassId, id)) > 0) {
            throw new BusinessException(409, "该班级仍被排课模板引用，请先删除相关排课模板");
        }
        ClassGroup classGroup = classGroupMapper.selectById(id);
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        operationLogService.log("班级管理", "删除班级（班级=" + classGroup.getClassName() + "）");
        return classGroupMapper.deleteById(id) > 0;
    }

    @Override
    public Page<ClassStudent> pageClassStudents(Long classId, int pageNum, int pageSize) {
        Page<ClassStudent> page = classStudentMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classId)
                        .eq(ClassStudent::getStatus, 1));
        enrichClassStudentNames(page.getRecords());
        return page;
    }

    private void enrichClassStudentNames(List<ClassStudent> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> studentIds = records.stream().map(ClassStudent::getStudentId).filter(id -> id != null).collect(Collectors.toSet());
        final Map<Long, String> nameMap;
        if (!studentIds.isEmpty()) {
            // 绕过 @TableLogic 查询学员姓名（含已软删学员，避免历史在班记录的学员名显示为空）
            List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
            nameMap = raw.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> (String) m.get("name"),
                            (a, b) -> a));
        } else {
            nameMap = Collections.emptyMap();
        }
        records.forEach(s -> s.setStudentName(nameMap.getOrDefault(s.getStudentId(), "学员" + s.getStudentId())));
    }

    /** 班型有效容量：1对1 恒为 1，小班/大班按 max_student_count。 */
    private int effectiveCapacity(ClassGroup classGroup) {
        if (Integer.valueOf(1).equals(classGroup.getClassType())) {
            return 1;
        }
        return classGroup.getMaxStudentCount() != null ? classGroup.getMaxStudentCount() : 0;
    }

    /** 班级待审核/待缴费留位名额，排除已占在班席位的学员与指定学员本人。 */
    private long countReservedSeats(Long classId, Long excludeStudentId) {
        if (classId == null) return 0L;
        Long count = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getClassId, classId)
                .in(Enrollment::getStatus, List.of(1, 2))
                .ne(excludeStudentId != null, Enrollment::getStudentId, excludeStudentId)
                .notInSql(Enrollment::getStudentId,
                        "SELECT student_id FROM class_student WHERE class_id = " + classId + " AND status = 1"));
        return count == null ? 0L : count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean addStudentToClass(ClassStudent classStudent) {
        // 校验班级是否存在
        // 行锁覆盖后续容量统计与插入，避免并发抢最后一个名额
        ClassGroup classGroup = classGroupMapper.selectByIdForUpdate(classStudent.getClassId());
        // 单测/内存库下无行锁语义时回退普通查询；生产 MySQL 仍走 FOR UPDATE
        if (classGroup == null) {
            classGroup = classGroupMapper.selectById(classStudent.getClassId());
        }
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        // INC-04：只能往「开班中」的班级加人。已结课/已关闭班级在班记录会污染统计与考勤。
        if (classGroup.getStatus() != null && classGroup.getStatus() != 1) {
            throw new BusinessException(409, "该班级非开班状态（可能已结课或已关闭），无法加入学员");
        }
        // 校验学员存在，防止插入引用不存在学员的孤立 ClassStudent 记录
        if (classStudent.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        if (studentMapper.selectById(classStudent.getStudentId()) == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 必须存在该课程已缴费报名，否则会造出“在班但无报名/无课时账户”的空壳学员
        Long paidEnrollments = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, classStudent.getStudentId())
                .eq(Enrollment::getCourseId, classGroup.getCourseId())
                .eq(Enrollment::getStatus, 3));
        if (paidEnrollments == null || paidEnrollments == 0) {
            throw new BusinessException(409, "该学员在此课程没有已缴费报名，请先走报名缴费后再入班");
        }
        // 重复检查：该学员是否已在班级中（活跃状态）
        Long existCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classStudent.getClassId())
                .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                .eq(ClassStudent::getStatus, 1));
        if (existCount > 0) {
            throw new BusinessException(409, "该学员已在此班级中");
        }
        // INC-04：禁止同一课程同时在读两个班（会重复点名、课时双扣、到课率分母翻倍）。
        // 转班请走 StudentService.transferStudent，移除请走 removeStudentFromClass。
        List<Long> sameCourseClassIds = classGroupMapper.selectList(
                        new LambdaQueryWrapper<ClassGroup>()
                                .eq(ClassGroup::getCourseId, classGroup.getCourseId()))
                .stream().map(ClassGroup::getId).toList();
        if (!sameCourseClassIds.isEmpty()) {
            Long otherActive = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                    .in(ClassStudent::getClassId, sameCourseClassIds)
                    .eq(ClassStudent::getStatus, 1));
            if (otherActive != null && otherActive > 0) {
                throw new BusinessException(409, "该学员已在本课程的其他班级在读，请先转班或退出后再加入");
            }
        }
        // INC-04：加入前做学员课表冲突预检（目标班未来课次 vs 学员其他在读班级课次）。
        // 原实现只校验容量与报名，学员可在同一时段被塞进两个班。
        List<ScheduleLesson> targetUpcoming = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getClassId, classStudent.getClassId())
                        .eq(ScheduleLesson::getStatus, 1)
                        .ge(ScheduleLesson::getLessonDate, LocalDate.now()));
        if (!targetUpcoming.isEmpty()) {
            List<Long> otherClassIds = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                            .eq(ClassStudent::getStatus, 1))
                    .stream().map(ClassStudent::getClassId)
                    .filter(id -> !id.equals(classStudent.getClassId()))
                    .toList();
            if (!otherClassIds.isEmpty()) {
                for (ScheduleLesson candidate : targetUpcoming) {
                    if (candidate.getStartTime() == null || candidate.getEndTime() == null) {
                        continue;
                    }
                    Long clash = scheduleLessonMapper.selectCount(new LambdaQueryWrapper<ScheduleLesson>()
                            .in(ScheduleLesson::getClassId, otherClassIds)
                            .eq(ScheduleLesson::getLessonDate, candidate.getLessonDate())
                            .eq(ScheduleLesson::getStatus, 1)
                            .lt(ScheduleLesson::getStartTime, candidate.getEndTime())
                            .gt(ScheduleLesson::getEndTime, candidate.getStartTime()));
                    if (clash != null && clash > 0) {
                        throw new BusinessException(409, String.format(
                                "该学员 %s %s-%s 在其他班级已有课次，无法加入本班",
                                candidate.getLessonDate(), candidate.getStartTime(), candidate.getEndTime()));
                    }
                }
            }
        }
        // 校验班级容量上限（在班人数 + 待审核/待缴费留位）
        Long currentCount = classStudentMapper.selectCount(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classStudent.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        long reservedCount = countReservedSeats(classStudent.getClassId(), classStudent.getStudentId());
        long occupiedCount = (currentCount == null ? 0L : currentCount) + reservedCount;
        int maxCount = effectiveCapacity(classGroup);
        if (maxCount > 0 && occupiedCount >= maxCount) {
            throw new BusinessException(409, Integer.valueOf(1).equals(classGroup.getClassType())
                    ? "1对1班型仅允许1名在班学员，班级已满"
                    : "班级已满（容量" + maxCount + "），无法加入更多学员");
        }
        // class_student 唯一键 uk_class_student(class_id, student_id) 不含 status，
        // 学员被移除（status=3）或转出（status=2）后旧行仍物理存在，直接 insert 会触发 DuplicateKeyException
        // （全局异常处理转成误导性 409），导致学员永远无法重新加入。与 transferStudent 一致：
        // 优先复用已有行重新激活，无历史行才 insert 并 catch DKE 兜底软删除占用唯一键的边界。
        ClassStudent existingRow = classStudentMapper.selectOne(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classStudent.getClassId())
                .eq(ClassStudent::getStudentId, classStudent.getStudentId())
                .last("LIMIT 1"));
        boolean inserted;
        if (existingRow != null) {
            existingRow.setStatus(1);
            existingRow.setJoinTime(LocalDateTime.now());
            // 重新入班必须清空离班时间，否则会留下 leaveTime < joinTime 的脏区间
            existingRow.setLeaveTime(null);
            inserted = classStudentMapper.updateById(existingRow) > 0;
        } else {
            classStudent.setStatus(1);
            classStudent.setJoinTime(LocalDateTime.now());
            try {
                inserted = classStudentMapper.insert(classStudent) > 0;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                throw new BusinessException(409, "该学员在此班级存在历史记录，无法重复添加");
            }
        }
        // 插入后二次校验容量（防止并发 TOCTOU 超员），超出则回滚
        if (inserted && maxCount > 0) {
            Long postCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getClassId, classStudent.getClassId())
                            .eq(ClassStudent::getStatus, 1));
            long postReserved = countReservedSeats(classStudent.getClassId(), classStudent.getStudentId());
            if ((postCount == null ? 0L : postCount) + postReserved > maxCount) {
                throw new BusinessException(409, Integer.valueOf(1).equals(classGroup.getClassType())
                        ? "1对1班型仅允许1名在班学员，班级已满"
                        : "班级已满（容量" + maxCount + "），无法加入更多学员");
            }
        }
        // INC-17：加人口径与移出口径对齐。移除时按 enrollment.class_id 精确匹配报名，
        // 而历史上手工加人不会回写 enrollment.class_id（仍为 null），退出后报名会一直挂在"已缴费"。
        // 入班成功后把该学员本课程尚未绑定班级的已缴费报名归位到本班。
        if (inserted) {
            // 用字符串列名的 UpdateWrapper（不用 lambda）：本方法在大量单测里以纯 Mock 运行，
            // 那些用例未初始化 Enrollment/Student 的 TableInfo，lambda 列解析会直接抛异常。
            enrollmentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<Enrollment>()
                    .eq("student_id", classStudent.getStudentId())
                    .eq("course_id", classGroup.getCourseId())
                    .eq("status", 3)
                    .isNull("class_id")
                    .set("class_id", classStudent.getClassId()));
            // INC-42：退班后再入班，学员状态必须回到在读，否则列表与统计里仍是"已退班"
            studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<
                    com.pzhu.eduadmin.modules.student.entity.Student>()
                    .eq("id", classStudent.getStudentId())
                    .eq("status", 4)
                    .set("status", 1));
        }
        return inserted;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean removeStudentFromClass(Long classId, Long studentId) {
        List<ClassStudent> records = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, classId)
                .eq(ClassStudent::getStudentId, studentId)
                .eq(ClassStudent::getStatus, 1));
        if (records.isEmpty()) {
            throw new BusinessException(404, "该学员不在此班级中");
        }
        ClassStudent record = records.get(0);
        // V43：留存移出前学员状态，用于退费被驳回时按快照恢复
        com.pzhu.eduadmin.modules.student.entity.Student studentBefore = studentMapper.selectById(studentId);
        Integer originalStudentStatus = studentBefore != null ? studentBefore.getStatus() : 1;
        // 原实现用 deleteById（逻辑删除）会隐藏记录，导致流失统计（统计 status=3）永远为 0。
        // 改为置 status=3（已退出），保留记录用于统计。
        record.setStatus(3);
        // 记录离班时点：用于还原「该课次发生时此人是否在班」，也便于追溯转出/退出的时间线
        record.setLeaveTime(LocalDateTime.now());
        boolean updated = classStudentMapper.updateById(record) > 0;
        if (updated) {
            // 单班移除也要走退班语义：报名置 6、有效缴费生成退费、必要时更新学员状态
            List<Enrollment> enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                    .eq(Enrollment::getStudentId, studentId)
                    .eq(Enrollment::getClassId, classId)
                    .eq(Enrollment::getStatus, 3));
            ClassGroup removingClass = classGroupMapper.selectById(classId);
            // INC-17 兜底：报名未回写 class_id（历史手工加人）时按「学员 + 本班所属课程」兜底匹配，
            // 否则退出后报名永远停留在已缴费，退费/统计都会失真。
            if (enrollments.isEmpty()) {
                if (removingClass != null && removingClass.getCourseId() != null) {
                    enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                            .eq(Enrollment::getStudentId, studentId)
                            .eq(Enrollment::getCourseId, removingClass.getCourseId())
                            .eq(Enrollment::getStatus, 3)
                            .and(w -> w.isNull(Enrollment::getClassId)
                                    .or().eq(Enrollment::getClassId, classId)));
                }
            }
            List<Long> enrollmentIds = enrollments.stream().map(Enrollment::getId).toList();
            // V43：记录退班前快照（学员状态/在班记录/报名原状态），退费被驳回时由财务审核链路据此回滚
            String withdrawSnapshot = buildWithdrawSnapshot(
                    originalStudentStatus, List.of(record.getId()), enrollments);
            if (!enrollmentIds.isEmpty()) {
                enrollmentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Enrollment>()
                        .in(Enrollment::getId, enrollmentIds)
                        .eq(Enrollment::getStatus, 3)
                        .set(Enrollment::getStatus, 6));
                LoginUser operator = CurrentUserHolder.get();
                for (Enrollment enrollment : enrollments) {
                    Long activeRefund = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                            .eq(RefundRecord::getEnrollmentId, enrollment.getId())
                            .in(RefundRecord::getStatus, 1, 2));
                    if (activeRefund != null && activeRefund > 0) continue;
                    List<PaymentRecord> validPayments = paymentRecordMapper.selectList(
                            new LambdaQueryWrapper<PaymentRecord>()
                                    .eq(PaymentRecord::getEnrollmentId, enrollment.getId())
                                    .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
                    if (validPayments.isEmpty()) continue;
                    RefundRecord refund = new RefundRecord();
                    refund.setStudentId(studentId);
                    refund.setEnrollmentId(enrollment.getId());
                    refund.setPaymentRecordId(validPayments.get(validPayments.size() - 1).getId());
                    refund.setApplicantId(operator != null ? operator.getUserId() : 0L);
                    refund.setApplicantRole(operator != null ? operator.getRoleCode() : "SYSTEM");
                    refund.setStatus(1);
                    refund.setAmount(BigDecimal.ZERO);
                    refund.setLessonCount(BigDecimal.ZERO);
                    refund.setWithdrawSnapshot(withdrawSnapshot);
                    try {
                        refundRecordMapper.insert(refund);
                    } catch (org.springframework.dao.DuplicateKeyException ignored) {
                        // 并发下已有待审退费，唯一索引兜底
                    }
                }
                // V43：移出班级后关闭该学员本课程在途请假/补课申请
                if (studentService != null) {
                    Long courseId = removingClass != null ? removingClass.getCourseId() : null;
                    studentService.closePendingRequestsAfterWithdraw(
                            studentId, courseId, "学员移出班级，系统自动撤回");
                }
                // V43：终止关联报名合同，避免报名已终止而合同仍处于待签署/已签署/已归档
                if (enrollmentContractMapper != null) {
                    enrollmentContractMapper.update(null,
                            new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<
                                    com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract>()
                                    .in(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getEnrollmentId,
                                            enrollmentIds)
                                    .in(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getStatus, 1, 2, 3)
                                    .set(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getStatus, 4)
                                    .set(com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract::getRemark,
                                            "学员移出班级，合同自动终止"));
                }
            }
            Long otherActive = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getStudentId, studentId)
                    .eq(ClassStudent::getStatus, 1));
            if (otherActive == null || otherActive == 0) {
                com.pzhu.eduadmin.modules.student.entity.Student student = studentBefore != null
                        ? studentBefore : studentMapper.selectById(studentId);
                if (student != null) {
                    student.setStatus(4);
                    studentMapper.updateById(student);
                }
            }
            operationLogService.log("班级学员管理", "移除班级学员（班级=" + nameResolver.getClassName(classId)
                    + "，学员=" + nameResolver.getStudentName(studentId) + "）");
        }
        return updated;
    }

    /** V43：与学员退班保持同一快照结构，财务驳回退费时据此恢复学员/在班/报名原状态。 */
    private String buildWithdrawSnapshot(Integer originalStudentStatus, List<Long> classStudentIds,
                                         List<Enrollment> terminatedEnrollments) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("studentStatus", originalStudentStatus);
        snapshot.put("classStudentIds", classStudentIds);
        List<Map<String, Object>> enrollmentItems = new ArrayList<>();
        for (Enrollment e : terminatedEnrollments) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", e.getId());
            item.put("status", e.getStatus());
            enrollmentItems.add(item);
        }
        snapshot.put("enrollments", enrollmentItems);
        try {
            return SNAPSHOT_MAPPER.writeValueAsString(snapshot);
        } catch (Exception e) {
            log.warn("移出班级快照序列化失败，退费驳回将无法自动恢复学员状态", e);
            return null;
        }
    }

}
