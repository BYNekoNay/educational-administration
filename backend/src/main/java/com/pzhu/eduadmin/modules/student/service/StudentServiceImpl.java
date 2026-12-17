package com.pzhu.eduadmin.modules.student.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.RefundQuotaCalculator;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.dto.ParentBindingVO;
import com.pzhu.eduadmin.modules.student.dto.ParentSelfBindRequest;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.modules.student.dto.ResumeRequest;
import com.pzhu.eduadmin.modules.student.dto.SuspendRequest;
import com.pzhu.eduadmin.modules.student.dto.TransferRequest;
import com.pzhu.eduadmin.modules.student.entity.StudentStatusLog;
import com.pzhu.eduadmin.modules.student.mapper.StudentStatusLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StudentServiceImpl implements StudentService {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(StudentServiceImpl.class);

    /** INC-72：退班状态快照序列化专用（无状态、线程安全，故用静态常量，不新增构造依赖） */
    private static final com.fasterxml.jackson.databind.ObjectMapper WITHDRAW_SNAPSHOT_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private final StudentMapper studentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final UserMapper userMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper examSignupMapper;
    private final StudentStatusLogMapper studentStatusLogMapper;
    private final com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper scheduleLessonMapper;
    private final com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper lessonAccountMapper;

    /** 可选依赖：合同附件按 enrollment_contract.id 绑定，释放时必须先反查合同 ID */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EnrollmentContractMapper enrollmentContractMapper;

    /**
     * 退班收尾用（INC-57）。刻意用非 final + required=false：
     * StudentLifecycleTest 等处手工 new 本类并按构造器顺序传参，加 final 字段会直接编译失败。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupLessonMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper leaveRequestMapper;

    /** V43：解绑家长时同步失效该家长对该学员的课表分享链接（可选依赖，单测为 null 时跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.evaluation.mapper.ScheduleShareMapper scheduleShareMapper;

    private static final Map<String, SFunction<Student, ?>> STUDENT_SORT_MAP = Map.of(
            "id", Student::getId,
            "name", Student::getName,
            "birthday", Student::getBirthday,
            "status", Student::getStatus
    );

    @Override
    public Page<Student> pageStudents(int pageNum, int pageSize, String keyword,
                                      Integer status, Long classId, Long teacherId,
                                      String sortField, String sortOrder) {
        LambdaQueryWrapper<Student> wrapper = new LambdaQueryWrapper<>();
        Set<Long> studentIdsByParent = findStudentIdsByParentName(keyword);
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> {
                w.like(Student::getName, keyword)
                        .or().like(Student::getContactPhone, keyword)
                        .or().like(Student::getSchool, keyword);
                if (!studentIdsByParent.isEmpty()) {
                    w.or().in(Student::getId, studentIdsByParent);
                }
            });
        }
        if (status != null) {
            wrapper.eq(Student::getStatus, status);
        }
        applyClassAndTeacherFilter(wrapper, classId, teacherId);
        QueryHelper.applySort(wrapper, sortField, sortOrder, STUDENT_SORT_MAP, () -> wrapper.orderByDesc(Student::getId));
        Page<Student> page = studentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        enrichParentNames(page.getRecords());
        enrichStudentStats(page.getRecords());
        return page;
    }

    /**
     * 班级/教师筛选：教师通过 class_group.teacher_id → class_student 关联到学员。
     * 两个条件同时存在时取交集；结果为空时用 -1 哨兵保证 SQL 合法。
     */
    private void applyClassAndTeacherFilter(LambdaQueryWrapper<Student> wrapper, Long classId, Long teacherId) {
        Set<Long> matchedStudentIds = null;
        if (classId != null) {
            matchedStudentIds = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getClassId, classId)
                            .eq(ClassStudent::getStatus, 1))
                    .stream().map(ClassStudent::getStudentId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        }
        if (teacherId != null) {
            Set<Long> classIds = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                            .eq(ClassGroup::getTeacherId, teacherId))
                    .stream().map(ClassGroup::getId)
                    .collect(Collectors.toSet());
            Set<Long> idsByTeacher = classIds.isEmpty() ? Collections.emptySet()
                    : classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                                    .in(ClassStudent::getClassId, classIds)
                                    .eq(ClassStudent::getStatus, 1))
                            .stream().map(ClassStudent::getStudentId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
            if (matchedStudentIds == null) {
                matchedStudentIds = idsByTeacher;
            } else {
                matchedStudentIds.retainAll(idsByTeacher);
            }
        }
        if (matchedStudentIds != null) {
            if (matchedStudentIds.isEmpty()) {
                wrapper.eq(Student::getId, -1L);
            } else {
                wrapper.in(Student::getId, matchedStudentIds);
            }
        }
    }

    /**
     * 列表增强字段批量回填：剩余课时、欠费课时、最近上课日期、最新合同状态。
     * 全部按当前页学员 ID 一次聚合查询，避免逐行 N+1。
     */
    private void enrichStudentStats(List<Student> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> studentIds = records.stream().map(Student::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (studentIds.isEmpty()) {
            return;
        }
        Map<Long, BigDecimal> remainingMap = toDecimalMap(studentMapper.selectRemainingLessonsByStudentIds(studentIds));
        // INC-52：剩余课时按课程拆分（明细求和 = 合计），供列表 hover 查看不同课程各剩多少
        Map<Long, List<Map<String, Object>>> remainingByCourseMap = new HashMap<>();
        List<Map<String, Object>> byCourseRows = studentMapper.selectRemainingByCourse(studentIds);
        for (Map<String, Object> row : byCourseRows == null ? List.<Map<String, Object>>of() : byCourseRows) {
            Long studentId = toLong(row.get("student_id"));
            if (studentId == null) {
                continue;
            }
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("courseId", toLong(row.get("course_id")));
            item.put("courseName", row.get("course_name"));
            item.put("amount", toDecimal(row.get("amount")));
            remainingByCourseMap.computeIfAbsent(studentId, k -> new java.util.ArrayList<>()).add(item);
        }
        Map<Long, BigDecimal> arrearsMap = toDecimalMap(studentMapper.selectArrearsByStudentIds(studentIds));
        Map<Long, String> lastLessonMap = new HashMap<>();
        for (Map<String, Object> row : studentMapper.selectLastLessonDatesByStudentIds(studentIds)) {
            Long studentId = toLong(row.get("student_id"));
            if (studentId != null) {
                lastLessonMap.put(studentId, toDateString(row.get("lesson_date")));
            }
        }
        Map<Long, String> contractStatusMap = new HashMap<>();
        for (Map<String, Object> row : studentMapper.selectContractsByStudentIds(studentIds)) {
            Long studentId = toLong(row.get("student_id"));
            // 已按 id 倒序，首次出现的即该学员最新合同
            if (studentId != null && !contractStatusMap.containsKey(studentId)) {
                contractStatusMap.put(studentId, mapContractStatus(row.get("status")));
            }
        }
        for (Student student : records) {
            student.setRemainingLessons(remainingMap.getOrDefault(student.getId(), BigDecimal.ZERO));
            student.setRemainingByCourse(remainingByCourseMap.getOrDefault(student.getId(), List.of()));
            student.setArrears(arrearsMap.getOrDefault(student.getId(), BigDecimal.ZERO));
            student.setLastLessonDate(lastLessonMap.get(student.getId()));
            student.setContractStatus(contractStatusMap.getOrDefault(student.getId(), "NONE"));
        }
    }

    private Map<Long, BigDecimal> toDecimalMap(List<Map<String, Object>> rows) {
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Long studentId = toLong(row.get("student_id"));
            if (studentId != null) {
                result.put(studentId, toDecimal(row.get("amount")));
            }
        }
        return result;
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number n ? n.longValue() : Long.valueOf(value.toString());
    }

    private BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
    }

    private String toDateString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate().toString();
        }
        if (value instanceof java.time.LocalDate d) {
            return d.toString();
        }
        String text = value.toString();
        return text.length() >= 10 ? text.substring(0, 10) : text;
    }

    /** enrollment_contract.status：1-待签署 2-已签署 3-已归档 4-已终止 */
    private String mapContractStatus(Object status) {
        Integer value = status == null ? null
                : (status instanceof Number n ? n.intValue() : Integer.valueOf(status.toString()));
        if (value == null) {
            return "NONE";
        }
        return switch (value) {
            case 1 -> "PENDING";
            case 2, 3 -> "SIGNED";
            case 4 -> "TERMINATED";
            default -> "NONE";
        };
    }

    private Set<Long> findStudentIdsByParentName(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return Collections.emptySet();
        }
        List<User> parents = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getRoleCode, "PARENT")
                        .like(User::getRealName, keyword));
        if (parents.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> parentUserIds = parents.stream().map(User::getId).collect(Collectors.toSet());
        List<ParentStudent> bindings = parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>().in(ParentStudent::getParentUserId, parentUserIds));
        return bindings.stream().map(ParentStudent::getStudentId).collect(Collectors.toSet());
    }

    private void enrichParentNames(List<Student> records) {
        if (records == null || records.isEmpty()) return;
        Set<Long> studentIds = records.stream().map(Student::getId).collect(Collectors.toSet());
        // 查 parent_student 关联表
        List<ParentStudent> bindings = parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>().in(ParentStudent::getStudentId, studentIds));
        if (bindings.isEmpty()) return;
        // 收集所有 parentUserId
        Set<Long> parentUserIds = bindings.stream().map(ParentStudent::getParentUserId).collect(Collectors.toSet());
        // 查询父账号姓名
        Map<Long, String> userMap = parentUserIds.isEmpty()
                ? Collections.emptyMap()
                : userMapper.selectList(new LambdaQueryWrapper<User>().in(User::getId, parentUserIds))
                        .stream().collect(Collectors.toMap(User::getId,
                                u -> u.getRealName() != null && !u.getRealName().isBlank()
                                        ? u.getRealName()
                                        : (u.getUsername() != null ? u.getUsername() : "用户" + u.getId()),
                                (a, b) -> a));
        // 按 studentId 聚合家长姓名
        Map<Long, String> studentParentMap = new HashMap<>();
        for (ParentStudent b : bindings) {
            String parentName = userMap.getOrDefault(b.getParentUserId(), "用户" + b.getParentUserId());
            if (b.getRelation() != null && !b.getRelation().isEmpty()) {
                parentName = parentName + "(" + b.getRelation() + ")";
            }
            studentParentMap.merge(b.getStudentId(), parentName, (old, n) -> old + "、" + n);
        }
        // 回填到 Student
        records.forEach(s -> s.setParentName(studentParentMap.get(s.getId())));
    }

    @Override
    public Student getStudentById(Long id) {
        return studentMapper.selectById(id);
    }

    @Override
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Student createStudent(Student student) {
        if (student.getName() == null || student.getName().isBlank()) {
            throw new BusinessException(400, "学员姓名不能为空");
        }
        studentMapper.insert(student);
        return student;
    }

    @Override
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Student updateStudent(Student student) {
        Student existing = studentMapper.selectById(student.getId());
        if (existing == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // null 安全白名单，防止部分更新（partial PUT）把未携带的字段覆盖为 null
        if (student.getName() != null) {
            if (student.getName().isBlank()) {
                throw new BusinessException(400, "学员姓名不能为空");
            }
            existing.setName(student.getName());
        }
        if (student.getGender() != null) existing.setGender(student.getGender());
        if (student.getBirthday() != null) existing.setBirthday(student.getBirthday());
        if (student.getSchool() != null) existing.setSchool(student.getSchool());
        if (student.getContactPhone() != null) existing.setContactPhone(student.getContactPhone());
        studentMapper.updateById(existing);
        return studentMapper.selectById(student.getId());
    }

    /** INC-88：学习过程数据存在性检查用（可选注入，纯单测 new 出来时为 null 即跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper attendanceTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper homeworkSubmissionTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.evaluation.mapper.LessonEvaluationMapper evaluationTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper leaveTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper lessonFlowTraceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;

    /**
     * INC-88：返回该学员第一个存在记录的学习过程数据模块名，全部为空返回 {@code null}。
     */
    private String firstLearningTraceModule(Long studentId) {
        if (positive(attendanceTraceMapper == null ? null : attendanceTraceMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.attendance.entity.Attendance>()
                        .eq(com.pzhu.eduadmin.modules.attendance.entity.Attendance::getStudentId, studentId)))) {
            return "考勤记录";
        }
        if (positive(lessonFlowTraceMapper == null ? null : lessonFlowTraceMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<
                        com.pzhu.eduadmin.modules.finance.entity.LessonFlow>()
                        .eq("student_id", studentId)))) {
            return "课时消耗/补课流水";
        }
        if (positive(homeworkSubmissionTraceMapper == null ? null : homeworkSubmissionTraceMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission>()
                        .eq(com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission::getStudentId, studentId)))) {
            return "作业提交记录";
        }
        if (positive(evaluationTraceMapper == null ? null : evaluationTraceMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation>()
                        .eq(com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation::getStudentId, studentId)))) {
            return "课堂评价";
        }
        if (positive(makeupTraceMapper == null ? null : makeupTraceMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                        .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStudentId, studentId)))) {
            return "补课申请";
        }
        if (positive(leaveTraceMapper == null ? null : leaveTraceMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                        .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStudentId, studentId)))) {
            return "请假记录";
        }
        return null;
    }

    private boolean positive(Long count) {
        return count != null && count > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean deleteStudent(Long id) {
        // 前置条件检查：不允许删除仍有在班记录或待处理报名的学员
        Long activeClassCount = classStudentMapper.selectCount(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, id)
                        .eq(ClassStudent::getStatus, 1));
        if (activeClassCount > 0) {
            throw new BusinessException(409, "该学员仍有在班记录，无法删除");
        }

        Long pendingEnrollmentCount = enrollmentMapper.selectCount(
                new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getStudentId, id)
                        .in(Enrollment::getStatus, 1, 2));
        if (pendingEnrollmentCount > 0) {
            throw new BusinessException(409, "该学员仍有待处理的报名记录，无法删除");
        }

        // 检查是否有财务记录
        Long paymentCount = paymentRecordMapper.selectCount(
                new LambdaQueryWrapper<PaymentRecord>().eq(PaymentRecord::getStudentId, id));
        Long refundCount = refundRecordMapper.selectCount(
                new LambdaQueryWrapper<RefundRecord>().eq(RefundRecord::getStudentId, id));
        if (paymentCount > 0 || refundCount > 0) {
            throw new BusinessException(409, "该学员已有财务记录，无法删除");
        }

        // 检查是否有考级报名记录
        Long examCount = examSignupMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.exam.entity.ExamSignup>()
                        .eq(com.pzhu.eduadmin.modules.exam.entity.ExamSignup::getStudentId, id));
        if (examCount > 0) {
            throw new BusinessException(409, "该学员已有考级报名记录，无法删除");
        }

        // INC-88：除财务/考级之外，学员的学习过程数据同样不能被「无痕删除」带走。
        // 原先只挡了班级、报名、缴费、退款、考级五项，考勤、作业、评价、补课、请假、课时流水
        // 都能随软删学员一起变成孤儿数据：班级到课率与教师薪资仍把它们计入分母，
        // 家长端/导出里出现「姓名解析失败」的空行，教师端待批改列表里还挂着已删学员。
        String learningTrace = firstLearningTraceModule(id);
        if (learningTrace != null) {
            throw new BusinessException(409, "该学员存在" + learningTrace
                    + "，无法删除；如需停止服务请到「学员管理 → 退班」归档，保留可追溯的学习记录");
        }

        int releasedContracts = 0;
        if (fileAssetService != null) {
            // INC-111：学员名下报名合同的 PDF 是绑定在 enrollment_id 上的，
            // 学员删除后这些附件既无人可读也永远不会被存储清理任务回收，配额还一直占着。
            List<Long> enrollmentIds = enrollmentMapper.selectList(
                            new LambdaQueryWrapper<Enrollment>()
                                    .select(Enrollment::getId)
                                    .eq(Enrollment::getStudentId, id))
                    .stream().map(Enrollment::getId).filter(java.util.Objects::nonNull).collect(Collectors.toList());
            if (enrollmentContractMapper != null && !enrollmentIds.isEmpty()) {
                List<Long> contractIds = enrollmentContractMapper.selectList(
                                new LambdaQueryWrapper<EnrollmentContract>()
                                        .select(EnrollmentContract::getId)
                                        .in(EnrollmentContract::getEnrollmentId, enrollmentIds))
                        .stream().map(EnrollmentContract::getId).filter(java.util.Objects::nonNull)
                        .collect(Collectors.toList());
                for (Long contractId : contractIds) {
                    releasedContracts += fileAssetService.releaseBiz(
                            com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_ENROLLMENT_CONTRACT, contractId);
                }
            }
            // 证书附件按 exam_signup.id 绑定，不能用 student.id 直接释放
            List<Long> signupIds = examSignupMapper.selectList(
                            new LambdaQueryWrapper<com.pzhu.eduadmin.modules.exam.entity.ExamSignup>()
                                    .select(com.pzhu.eduadmin.modules.exam.entity.ExamSignup::getId)
                                    .eq(com.pzhu.eduadmin.modules.exam.entity.ExamSignup::getStudentId, id))
                    .stream().map(com.pzhu.eduadmin.modules.exam.entity.ExamSignup::getId)
                    .filter(java.util.Objects::nonNull).collect(Collectors.toList());
            for (Long signupId : signupIds) {
                releasedContracts += fileAssetService.releaseBiz(
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_CERTIFICATE, signupId);
            }
        }
        final int releasedFiles = releasedContracts;

        Student student = studentMapper.selectById(id);
        // 防止学员不存在时 NPE
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        operationLogService.log("学员管理", "删除学员（学员=" + student.getName() + "）");
        // 清理由该学员的家长绑定关系，避免遗留孤立 parent_student 行
        parentStudentMapper.delete(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getStudentId, id));
        // 同步失效该学员的全部有效课表分享链接，避免公开链接继续泄露已删学员课表
        if (scheduleShareMapper != null) {
            scheduleShareMapper.update(null,
                    new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare>()
                            .eq(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStudentId, id)
                            .eq(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStatus, 1)
                            .set(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStatus, 0));
        }
        return studentMapper.deleteById(id) > 0;
    }

    @Override
    public List<User> listParentOptions() {
        List<User> parents = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getRoleCode, "PARENT")
                        .eq(User::getStatus, 1)
                        .orderByAsc(User::getRealName));
        parents.forEach(u -> u.setPassword(null));
        return parents;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean bindParent(ParentStudent parentStudent) {
        // 校验家长和学员是否存在
        User parentUser = userMapper.selectById(parentStudent.getParentUserId());
        if (parentUser == null) {
            throw new BusinessException(404, "家长用户不存在");
        }
        // 校验用户确实是家长角色且未被禁用
        if (!"PARENT".equals(parentUser.getRoleCode())) {
            throw new BusinessException(400, "只能绑定家长角色的用户");
        }
        if (parentUser.getStatus() != null && parentUser.getStatus() != 1) {
            throw new BusinessException(400, "该用户已被禁用");
        }
        if (studentMapper.selectById(parentStudent.getStudentId()) == null) {
            throw new BusinessException(404, "学员不存在");
        }

        // 防重复绑定（仅统计有效关系，已逻辑删除的历史行不算重复）
        Long count = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentStudent.getParentUserId())
                        .eq(ParentStudent::getStudentId, parentStudent.getStudentId()));
        if (count > 0) {
            throw new BusinessException(409, "该家长已绑定此学员，请勿重复绑定");
        }
        // 由于唯一键 uk_parent_student(parent_user_id, student_id) 对已软删行仍生效，
        // 若历史上曾绑定又被逻辑删除，直接 insert 会触发唯一键冲突。
        // 因此先物理清除该组合的所有历史行（含软删），再插入新行，保证可重复绑定/解绑。
        if (parentStudentMapper.countIncludingDeleted(parentStudent.getStudentId(), parentStudent.getParentUserId()) > 0) {
            parentStudentMapper.physicalDelete(parentStudent.getStudentId(), parentStudent.getParentUserId());
        }
        operationLogService.log("学员管理", "绑定家长（学员=" + nameResolver.getStudentName(parentStudent.getStudentId())
                + "，家长=" + nameResolver.getUserDisplayName(parentStudent.getParentUserId()) + "）");
        try {
            return parentStudentMapper.insert(parentStudent) > 0;
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该家长已绑定此学员，请勿重复绑定");
        }
    }

    @Override
    public List<ParentBindingVO> listBoundParents(Long studentId) {
        List<ParentStudent> bindings = parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getStudentId, studentId)
                        .orderByAsc(ParentStudent::getId));
        if (bindings.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> parentUserIds = bindings.stream()
                .map(ParentStudent::getParentUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = userMapper.selectList(
                        new LambdaQueryWrapper<User>().in(User::getId, parentUserIds))
                .stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        List<ParentBindingVO> result = new ArrayList<>();
        for (ParentStudent b : bindings) {
            ParentBindingVO vo = new ParentBindingVO();
            vo.setId(b.getId());
            vo.setParentUserId(b.getParentUserId());
            vo.setRelation(b.getRelation());
            User u = userMap.get(b.getParentUserId());
            if (u != null) {
                vo.setRealName(u.getRealName());
                vo.setUsername(u.getUsername());
                vo.setPhone(u.getPhone());
            } else {
                vo.setRealName("用户" + b.getParentUserId());
            }
            result.add(vo);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unbindParent(Long studentId, Long parentUserId) {
        int rows = parentStudentMapper.physicalDelete(studentId, parentUserId);
        if (rows == 0) {
            throw new BusinessException(404, "未找到该家长的绑定关系");
        }
        // V43：解绑后立即失效该家长对本学员的课表分享链接，避免公开链接继续泄露课表
        if (scheduleShareMapper != null) {
            scheduleShareMapper.update(null,
                    new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare>()
                            .eq(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getParentUserId, parentUserId)
                            .eq(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStudentId, studentId)
                            .eq(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStatus, 1)
                            .set(com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare::getStatus, 0));
        }
        // 日志记录失败不应影响解绑业务操作
        try {
            operationLogService.log("学员管理", "解绑家长（学员=" + nameResolver.getStudentName(studentId)
                    + "，家长=" + nameResolver.getUserDisplayName(parentUserId) + "）");
        } catch (Exception ignored) {
            // 日志异常不阻断主流程
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Student bindParentSelf(Long parentUserId, ParentSelfBindRequest req) {
        String name = req.getStudentName().trim();
        String phone = req.getPhone().trim();

        // eq 精确匹配（不用 like，否则双校验会退化成"单条件 + 运气"）；
        // @TableLogic 自动追加 is_deleted = 0，天然排除已软删学员。
        List<Student> matches = studentMapper.selectList(
                new LambdaQueryWrapper<Student>()
                        .eq(Student::getName, name)
                        .eq(Student::getContactPhone, phone)
                        .orderByAsc(Student::getId));

        if (matches.isEmpty()) {
            throw new BusinessException(404, "未找到匹配的学员，请核对学员姓名与报名时登记的联系电话");
        }
        if (matches.size() > 1) {
            // 不暴露任何一条的具体信息，避免 PII 泄露
            throw new BusinessException(409, "匹配到多名学员，请联系教务人工绑定");
        }

        Student student = matches.get(0);
        ParentStudent ps = new ParentStudent();
        ps.setParentUserId(parentUserId);
        ps.setStudentId(student.getId());
        ps.setRelation(StringUtils.hasText(req.getRelation()) ? req.getRelation().trim() : "家长");

        // 复用管理端全部校验：家长角色/禁用状态、学员存在、防重复、
        // 物理清除历史软删行（唯一键对软删行仍生效）、DuplicateKey 兜底、操作日志
        bindParent(ps);
        return student;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Map<String, Object> transferStudent(Long studentId, Long targetClassId, Long fromClassId) {
        // 1. 校验学员存在
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }

        // 2. 查找当前在班记录
        List<ClassStudent> currentRecords = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1));
        if (currentRecords.isEmpty()) {
            throw new BusinessException(400, "该学员当前没有在班记录");
        }

        // 3. 校验目标班级存在（行锁覆盖容量统计与插入）
        ClassGroup targetClass = classGroupMapper.selectByIdForUpdate(targetClassId);
        if (targetClass == null) {
            targetClass = classGroupMapper.selectById(targetClassId);
        }
        if (targetClass == null) {
            throw new BusinessException(404, "目标班级不存在");
        }
        // 目标班级必须为开班状态（status=1），禁止转入已结课/已关闭班级
        if (targetClass.getStatus() != null && targetClass.getStatus() != 1) {
            throw new BusinessException(409, "目标班级非开班状态，无法转入");
        }

        // 4. 校验目标班级容量（在班人数 + 待审核/待缴费留位）
        Long targetStudentCount = classStudentMapper.selectCount(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, targetClassId)
                        .eq(ClassStudent::getStatus, 1));
        long reservedSeats = countReservedSeats(targetClassId, studentId);
        long occupiedSeats = (targetStudentCount == null ? 0L : targetStudentCount) + reservedSeats;
        int maxCount = Integer.valueOf(1).equals(targetClass.getClassType())
                ? 1
                : (targetClass.getMaxStudentCount() != null ? targetClass.getMaxStudentCount() : 0);
        if (maxCount > 0 && occupiedSeats >= maxCount) {
            throw new BusinessException(409, Integer.valueOf(1).equals(targetClass.getClassType())
                    ? "目标班级为1对1班型，仅允许1名在班学员，无法转入"
                    : "目标班级已满，无法转入");
        }

        // 5. 精确指定源班级 or 自动选择
        ClassStudent sourceRecord;
        if (fromClassId != null) {
            sourceRecord = currentRecords.stream()
                    .filter(r -> r.getClassId().equals(fromClassId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(404, "该学员不在指定的源班级中"));
        } else if (currentRecords.size() == 1) {
            sourceRecord = currentRecords.get(0);
        } else {
            throw new BusinessException(400,
                    "该学员在 " + currentRecords.size() + " 个班级中，请指定 fromClassId 参数");
        }

        // 禁止转入当前所在班级（无意义的同班转班）
        if (targetClassId.equals(sourceRecord.getClassId())) {
            throw new BusinessException(400, "目标班级与当前班级相同，无需转班");
        }

        // 6. 校验目标班级与源班级属于同一课程
        ClassGroup sourceClass = classGroupMapper.selectById(sourceRecord.getClassId());
        if (sourceClass == null) {
            throw new BusinessException(404, "源班级不存在");
        }
        if (!targetClass.getCourseId().equals(sourceClass.getCourseId())) {
            throw new BusinessException(400, "目标班级必须属于同一课程");
        }

        // 7. 事务操作：源班级记录标记为已转出
        sourceRecord.setStatus(2); // 已转出
        sourceRecord.setLeaveTime(java.time.LocalDateTime.now()); // 离班时点，供「当时是否在班」回溯
        classStudentMapper.updateById(sourceRecord);

        // class_student 唯一键 uk_class_student(class_id, student_id) 不含 status，
        // 学员转回曾经离开过的班级时旧行仍存在，直接 insert 会触发 DuplicateKeyException(500)。
        // 优先复用已有行（含 status=2/3 的历史记录），将其重新激活；否则再插入新行。
        // 唯一键保证同班最多一行，查列表取首条替代 .last("LIMIT 1")（项目规范禁 last 拼 LIMIT）
        ClassStudent existingTarget = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, targetClassId)
                        .eq(ClassStudent::getStudentId, studentId))
                .stream().findFirst().orElse(null);
        if (existingTarget != null) {
            existingTarget.setStatus(1);
            existingTarget.setJoinTime(LocalDateTime.now());
            // INC-20：转回曾退出的班级必须清空离班时间，否则 leaveTime < joinTime 的脏区间
            // 会让「当时是否在班」回溯、流失统计与退费口径全部错位
            existingTarget.setLeaveTime(null);
            classStudentMapper.updateById(existingTarget);
        } else {
            ClassStudent newRecord = new ClassStudent();
            newRecord.setClassId(targetClassId);
            newRecord.setStudentId(studentId);
            newRecord.setStatus(1);
            newRecord.setJoinTime(LocalDateTime.now());
            try {
                classStudentMapper.insert(newRecord);
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 软删除行仍占据物理唯一键时的兜底
                throw new BusinessException(409, "该学员在目标班级存在历史记录，无法重复添加");
            }
        }

        // 插入后再次校验容量，防止并发转班超出上限（含待缴费留位）
        if (maxCount > 0) {
            Long newCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getClassId, targetClassId)
                            .eq(ClassStudent::getStatus, 1));
            long newReserved = countReservedSeats(targetClassId, studentId);
            if ((newCount == null ? 0L : newCount) + newReserved > maxCount) {
                throw new BusinessException(409, Integer.valueOf(1).equals(targetClass.getClassType())
                        ? "目标班级为1对1班型，仅允许1名在班学员，无法转入"
                        : "目标班级已满，无法转入");
            }
        }

        // 6.5 学员级排课冲突检测（V18）：目标班全部未来待上课次逐一检查，
        // 原实现 Page(1,3) 只覆盖前 3 节，第 4 节起冲突会漏检。
        List<com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson> upcomingLessons = scheduleLessonMapper
                .selectList(new LambdaQueryWrapper<com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson>()
                        .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getClassId, targetClassId)
                        .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getStatus, 1)
                        .ge(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getLessonDate,
                                java.time.LocalDate.now())
                        .orderByAsc(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getLessonDate)
                        .orderByAsc(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getStartTime));
        for (com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson lesson : upcomingLessons) {
            // INC-01：排除项必须是「目标班」而不是「源班」。
            // 此时目标班在班记录已插入（status=1），学员活跃班级集合里已含目标班；
            // 若仍排除源班（它已置 status=2 自然不在集合内），就会拿目标班自己的课次
            // 和学员自己比出冲突，导致任何有未来课次的目标班都转不进去。
            checkStudentScheduleConflict(studentId, targetClassId,
                    lesson.getLessonDate(), lesson.getStartTime(), lesson.getEndTime());
        }

        // 同步该学员在源班级的活跃报名记录 classId 到目标班级。
        // detectTimeConflict 依据 Enrollment.classId 构建在班集合，若不同步，
        // 转班后仍检查旧班级（误报）且漏检新班级（漏报，可在新班级时段重复排课）。
        enrollmentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, studentId)
                .eq(Enrollment::getClassId, sourceRecord.getClassId())
                .in(Enrollment::getStatus, 1, 2, 3)
                .set(Enrollment::getClassId, targetClassId));

        Map<String, Object> result = new HashMap<>();
        result.put("studentId", studentId);
        result.put("fromClassId", sourceRecord.getClassId());
        result.put("targetClassId", targetClassId);
        result.put("message", "转班成功");
        return result;
    }

    /** 目标班待审核/待缴费留位名额，排除已占在班席位的学员与转班学员本人。 */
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
    // INC-112：退班会改变在读人数、出勤统计与风险画像（退班当天到课率/课时预警应消失），
    // 但这里此前没有 @CacheEvict，同文件其余 6 处写操作都有。结果退班后仪表盘与风险列表
    // 仍按「在读」展示该学员，最长要等缓存 TTL 或下次改名才自己修正。
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Map<String, Object> withdrawStudent(Long studentId) {
        // 1. 校验学员存在
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        if (student.getStatus() != null && student.getStatus() == 4) {
            throw new BusinessException(409, "该学员已退班，请勿重复操作");
        }

        // 2. 查找当前在班记录
        List<ClassStudent> currentRecords = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1));
        if (currentRecords.isEmpty()) {
            throw new BusinessException(400, "该学员当前没有在班记录");
        }

        // 3. 所有在班记录置为已退出
        for (ClassStudent cs : currentRecords) {
            cs.setStatus(3); // 已退出
            cs.setLeaveTime(java.time.LocalDateTime.now()); // 离班时点
            classStudentMapper.updateById(cs);
        }

        // 3.5 更新学员状态为已退班（INC-72：先留存原状态，退费被驳回时据此恢复）
        Integer originalStudentStatus = student.getStatus();
        student.setStatus(4);
        studentMapper.updateById(student);

        // INC-57：退班必须收尾在途补课与请假。
        // 原实现只改状态，退班学员的待补课/待审批请假仍然有效，仍可被「补课完成」记到课、
        // 被「请假审批通过」写入请假考勤，直接把到课率与考勤数据带偏。
        // INC-78/79：这段收尾原先只写在 withdrawStudent 里，作废缴费联动退班与全额退费退班
        // 两条路径没有调用，留下同样失控的在途申请。现抽成公共方法，三条退班路径统一复用。
        closePendingRequestsAfterWithdraw(studentId, null, "学员退班，系统自动撤回");

        // 退班后同步将关联的报名记录状态更新为 6（已退班/终止），
        // 避免报名记录仍显示为有效状态（待审核/待缴费/已完成）。
        // 仅更新非终态记录，已处于终态（4=已拒绝, 5=已失效, 6=已退班, 7=已撤回）的不重复处理。
        // INC-72：终止前先留存这些报名的原状态，退费被全部驳回时按快照精确恢复，而不是统一拍成「在读」。
        List<Enrollment> enrollmentsToRestore = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getStudentId, studentId)
                        // INC-71：家长已撤回的报名不是有效流程，退班收尾不应把它一起改掉
                        .notIn(Enrollment::getStatus, List.of(4, 5, 6, 7)));
        if (!enrollmentsToRestore.isEmpty()) {
            enrollmentMapper.update(null,
                    new LambdaUpdateWrapper<Enrollment>()
                            .in(Enrollment::getId, enrollmentsToRestore.stream().map(Enrollment::getId).toList())
                            .set(Enrollment::getStatus, 6));
        }

        // INC-111：退班后已终止的报名，其合同 PDF 不应继续挂在生效的业务对象上，
        // 否则既占着上传者配额、也让存储清理任务把它当在用文件永久保留。
        // 但**有缴费的报名不能释放**：退班会为它生成退费单，财务审核退费时仍要回看合同，
        // 所以只释放没有缴费（不产生退费单）的那部分。
        List<Enrollment> noPaymentEnrollments = enrollmentsToRestore; // 稍后按缴费集合过滤

        // 4. 查找该学员所有缴费记录，按 enrollmentId 分组，为每个已缴费的报名生成退费申请
        // 原实现仅为最近一笔缴费创建退费，导致其他已缴费报名永久无法退费
        List<PaymentRecord> allPayments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .eq(PaymentRecord::getStudentId, studentId)
                        .isNotNull(PaymentRecord::getEnrollmentId)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));

        // 按 enrollmentId 去重（同一报名可能有多笔缴费，只需一张退费单）
        Set<Long> paidEnrollmentIds = allPayments.stream()
                .map(PaymentRecord::getEnrollmentId)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));

        List<Long> refundRecordIds = new ArrayList<>();
        if (!paidEnrollmentIds.isEmpty()) {
            com.pzhu.eduadmin.security.LoginUser operator = CurrentUserHolder.get();
            // INC-72：退班是直接生效的（学员置 4、在班置退出、报名置终止），此前生成的退费单
            // 金额与课时恒为 0，财务既看不出该退多少钱，一旦驳回学员又已退班、课时余额留在账户，
            // 系统没有「撤销退班」入口，余额就此永久冻结。
            // 现在：① 按本报名自身可退额度如实写入金额与课时；② 把退班前的状态快照写进退费单，
            // 退费被全部驳回时由审核链路据此把学员恢复到退班前状态。
            String withdrawSnapshot = buildWithdrawSnapshot(
                    originalStudentStatus, currentRecords, enrollmentsToRestore);
            for (Long enrollmentId : paidEnrollmentIds) {
                // 同一报名已有待审核/已通过退费时不再重复生成，避免退班产生僵尸退费单
                Long activeRefunds = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                        .eq(RefundRecord::getEnrollmentId, enrollmentId)
                        .in(RefundRecord::getStatus, 1, 2));
                if (activeRefunds != null && activeRefunds > 0) {
                    continue;
                }
                // 取该报名下最近一笔有效缴费作为关联
                PaymentRecord payment = allPayments.stream()
                        .filter(p -> enrollmentId.equals(p.getEnrollmentId()))
                        .max(java.util.Comparator.comparing(PaymentRecord::getPayTime,
                                java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                        .orElse(null);
                // 该报名自身的可退额度（缴费批次 + FIFO 归属，与审核端同一套算法）
                RefundQuotaCalculator.Quota quota = refundQuotaOfEnrollment(studentId, enrollmentId, allPayments);
                RefundRecord refund = new RefundRecord();
                refund.setStudentId(studentId);
                refund.setApplicantId(operator != null ? operator.getUserId() : 0L);
                refund.setApplicantRole(operator != null ? operator.getRoleCode() : "SYSTEM");
                refund.setStatus(1); // 待审核
                refund.setAmount(quota != null ? quota.refundableAmount : BigDecimal.ZERO);
                refund.setLessonCount(quota != null ? quota.remainingLessons : BigDecimal.ZERO);
                refund.setPaymentRecordId(payment != null ? payment.getId() : null);
                refund.setEnrollmentId(enrollmentId);
                refund.setWithdrawSnapshot(withdrawSnapshot);
                refund.setAuditRemark("学员退班联动生成，可退金额按本报名剩余购买课时折算（赠送课时不退现）");
                refundRecordMapper.insert(refund);
                refundRecordIds.add(refund.getId());
            }
        }

        // INC-111 收尾：只释放「本次退班没有产生退费单依赖」的报名附件归属。
        // 有缴费的报名其合同要留给财务审核退费时回看，等退费审完再由清理任务按保留期处理。
        if (fileAssetService != null && !noPaymentEnrollments.isEmpty()) {
            List<Long> releaseEnrollmentIds = noPaymentEnrollments.stream()
                    .filter(e -> !paidEnrollmentIds.contains(e.getId()))
                    .map(Enrollment::getId).filter(java.util.Objects::nonNull)
                    .distinct().collect(Collectors.toList());
            int released = 0;
            if (enrollmentContractMapper != null && !releaseEnrollmentIds.isEmpty()) {
                List<Long> contractIds = enrollmentContractMapper.selectList(
                                new LambdaQueryWrapper<EnrollmentContract>()
                                        .select(EnrollmentContract::getId)
                                        .in(EnrollmentContract::getEnrollmentId, releaseEnrollmentIds))
                        .stream().map(EnrollmentContract::getId).filter(java.util.Objects::nonNull)
                        .collect(Collectors.toList());
                for (Long contractId : contractIds) {
                    released += fileAssetService.releaseBiz(
                            com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_ENROLLMENT_CONTRACT,
                            contractId);
                }
            }
            if (released > 0) {
                operationLogService.log("学员管理", "退班释放无缴费报名的附件归属 " + released
                        + " 个（学员id=" + studentId + "）");
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("studentId", studentId);
        result.put("withdrawnClassIds", currentRecords.stream().map(ClassStudent::getClassId).toList());
        result.put("refundRecordIds", refundRecordIds);
        result.put("message", !paidEnrollmentIds.isEmpty()
                ? "退班完成，共生成 " + refundRecordIds.size() + " 笔退费单待财务审核"
                : "退班完成，该学员无缴费记录");
        return result;
    }

    /**
     * INC-78/79：退班收尾的公共实现——撤回该学员在途补课与待审批请假。
     * 三条退班路径（手动退班 / 作废最后一笔缴费 / 全额退费扣空课时）统一复用，
     * 否则退班学员仍可能被「补课完成」记到课、被「请假审批通过」写入请假考勤，把到课率带偏。
     *
     * @param courseId 仅退某一份课程时传该课程 id，只收该课程的在途申请；传 null 表示整人退班，全部收尾
     */
    @Override
    public void closePendingRequestsAfterWithdraw(Long studentId, Long courseId, String reason) {
        if (studentId == null) {
            return;
        }
        if (makeupLessonMapper != null) {
            makeupLessonMapper.update(null, new LambdaUpdateWrapper<
                    com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                    .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStudentId, studentId)
                    .eq(courseId != null, com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getCourseId, courseId)
                    .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 0)
                    .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 2)
                    .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getRemark, reason));
        }
        if (leaveRequestMapper == null) {
            return;
        }
        // 请假单只挂 scheduleId，按课程收尾时需要先圈出该课程的全部课次
        Set<Long> courseScheduleIds = null;
        if (courseId != null) {
            List<Long> classIds = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                            .eq(ClassGroup::getCourseId, courseId)
                            .select(ClassGroup::getId))
                    .stream().map(ClassGroup::getId).toList();
            if (classIds.isEmpty()) {
                return;     // 该课程没有班级，也就没有可收尾的请假单
            }
            courseScheduleIds = scheduleLessonMapper.selectList(new LambdaQueryWrapper<
                            com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson>()
                            .in(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getClassId, classIds)
                            .select(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getId))
                    .stream().map(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getId)
                    .collect(Collectors.toSet());
            if (courseScheduleIds.isEmpty()) {
                return;
            }
        }
        final Set<Long> scheduleIds = courseScheduleIds;
        leaveRequestMapper.update(null, new LambdaUpdateWrapper<
                com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStudentId, studentId)
                .in(scheduleIds != null, com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getScheduleId,
                        scheduleIds == null ? java.util.List.of(-1L) : scheduleIds)
                .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 1)
                .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 4)
                .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getAuditRemark, reason));
    }

    /**
     * INC-72：把退班改动的原状态存成快照，写进联动生成的退费单。
     * 退费被全部驳回时由 {@code FinanceServiceImpl} 据此精确恢复，
     * 避免「学员已退班、钱没退、也没有撤销入口」造成的课时余额永久冻结。
     * 快照序列化失败不阻断退班（退班本身是机构明确操作），只记警告。
     */
    private String buildWithdrawSnapshot(Integer originalStudentStatus,
                                         List<ClassStudent> withdrawnRecords,
                                         List<Enrollment> terminatedEnrollments) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("studentStatus", originalStudentStatus);
        snapshot.put("classStudentIds", withdrawnRecords.stream().map(ClassStudent::getId).toList());
        List<Map<String, Object>> enrollments = new ArrayList<>();
        for (Enrollment e : terminatedEnrollments) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", e.getId());
            item.put("status", e.getStatus());
            enrollments.add(item);
        }
        snapshot.put("enrollments", enrollments);
        try {
            return WITHDRAW_SNAPSHOT_MAPPER.writeValueAsString(snapshot);
        } catch (Exception e) {
            LOGGER.warn("退班快照序列化失败，退费驳回将无法自动恢复学员状态", e);
            return null;
        }
    }

    /**
     * INC-70/86 同源：取某报名自身的退费额度，复用 {@link RefundQuotaCalculator}
     * 与审核端完全相同的算法，避免退班自动生成的单据与人工申请两套口径。
     */
    private RefundQuotaCalculator.Quota refundQuotaOfEnrollment(Long studentId, Long enrollmentId,
                                                                List<PaymentRecord> allPayments) {
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null || enrollment.getCourseId() == null) {
            return null;
        }
        List<PaymentRecord> coursePayments = allPayments.stream()
                .filter(p -> enrollment.getCourseId().equals(p.getCourseId()))
                .collect(Collectors.toList());
        if (coursePayments.isEmpty()) {
            return null;
        }
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, studentId)
                .eq(LessonAccount::getCourseId, enrollment.getCourseId()));
        Set<Long> enrollmentIds = coursePayments.stream().map(PaymentRecord::getEnrollmentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, BigDecimal> refundedAmount = new HashMap<>();
        Map<Long, BigDecimal> refundedLessons = new HashMap<>();
        if (!enrollmentIds.isEmpty()) {
            List<RefundRecord> approved = refundRecordMapper.selectList(new LambdaQueryWrapper<RefundRecord>()
                    .in(RefundRecord::getEnrollmentId, enrollmentIds)
                    .eq(RefundRecord::getStatus, 2));
            for (RefundRecord r : approved) {
                if (r.getEnrollmentId() == null) {
                    continue;
                }
                refundedAmount.merge(r.getEnrollmentId(),
                        r.getAmount() == null ? BigDecimal.ZERO : r.getAmount(), BigDecimal::add);
                refundedLessons.merge(r.getEnrollmentId(),
                        r.getLessonCount() == null ? BigDecimal.ZERO : r.getLessonCount(), BigDecimal::add);
            }
        }
        return RefundQuotaCalculator.compute(coursePayments,
                        account == null ? null : account.getTotalLessons(),
                        account == null ? null : account.getRemainingLessons(),
                        refundedAmount, refundedLessons)
                .get(enrollmentId);
    }

    // ==================== 学员生命周期（V18：停课/复课/转班） ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public StudentStatusLog suspendStudent(Long studentId, SuspendRequest request, Long operatorId) {
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 仅在读学员可停课（停课/退班不可重复停课）
        if (student.getStatus() == null || student.getStatus() != 1) {
            throw new BusinessException(409, "仅在读学员可办理停课");
        }
        // CAS：status 1→2，防并发退班/复课竞态
        int updated = studentMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Student>()
                        .eq(Student::getId, studentId)
                        .eq(Student::getStatus, 1)
                        .set(Student::getStatus, 2)
                        .set(Student::getSuspendedAt, LocalDateTime.now()));
        if (updated == 0) {
            throw new BusinessException(409, "学员状态已变更，请刷新后重试");
        }
        StudentStatusLog log = new StudentStatusLog();
        log.setStudentId(studentId);
        log.setChangeType(1);
        log.setFromStatus(1);
        log.setToStatus(2);
        log.setSuspendStartDate(request.getSuspendDate() != null ? request.getSuspendDate() : java.time.LocalDate.now());
        log.setReason(request.getReason());
        log.setOperatorId(operatorId);
        studentStatusLogMapper.insert(log);
        return log;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public StudentStatusLog resumeStudent(Long studentId, ResumeRequest request, Long operatorId) {
        Student student = studentMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        if (student.getStatus() == null || student.getStatus() != 2) {
            throw new BusinessException(409, "仅停课学员可办理复课");
        }
        // 停课开始日期：取最近一次停课日志；无日志时退化为 suspended_at
        java.time.LocalDate suspendStart = studentStatusLogMapper.selectList(
                        new LambdaQueryWrapper<StudentStatusLog>()
                                .eq(StudentStatusLog::getStudentId, studentId)
                                .eq(StudentStatusLog::getChangeType, 1)
                                .orderByDesc(StudentStatusLog::getId))
                .stream().findFirst().map(StudentStatusLog::getSuspendStartDate)
                .orElse(student.getSuspendedAt() != null ? student.getSuspendedAt().toLocalDate() : null);
        java.time.LocalDate today = java.time.LocalDate.now();
        // 顺延天数：显式 extendDays 优先；否则按停课天数自动计算（停课期间不消耗课时，有效期应整体后移）
        int days;
        if (request.getExtendDays() != null && request.getExtendDays() > 0) {
            days = request.getExtendDays();
        } else if (suspendStart != null) {
            days = (int) Math.min(365, java.time.temporal.ChronoUnit.DAYS.between(suspendStart, today));
        } else {
            days = 0;
        }
        // CAS：status 2→1
        int updated = studentMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Student>()
                        .eq(Student::getId, studentId)
                        .eq(Student::getStatus, 2)
                        .set(Student::getStatus, 1)
                        .set(Student::getSuspendedAt, null));
        if (updated == 0) {
            throw new BusinessException(409, "学员状态已变更，请刷新后重试");
        }
        // 顺延带有效期的课时账户：未过期账户在有效期上后移；
        // 停课期间已过期的账户从今天起重新起算，否则复课后仍处于过期状态无法扣课。
        List<com.pzhu.eduadmin.modules.finance.entity.LessonAccount> accounts = lessonAccountMapper.selectList(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.finance.entity.LessonAccount>()
                        .eq(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getStudentId, studentId)
                        .isNotNull(com.pzhu.eduadmin.modules.finance.entity.LessonAccount::getExpireDate));
        for (com.pzhu.eduadmin.modules.finance.entity.LessonAccount account : accounts) {
            java.time.LocalDate base = account.getExpireDate().isAfter(today)
                    ? account.getExpireDate() : today;
            java.time.LocalDate newExpire = base.plusDays(Math.max(days, 0));
            if (!newExpire.equals(account.getExpireDate())) {
                account.setExpireDate(newExpire);
                lessonAccountMapper.updateById(account);
            }
        }
        StudentStatusLog log = new StudentStatusLog();
        log.setStudentId(studentId);
        log.setChangeType(2);
        log.setFromStatus(2);
        log.setToStatus(1);
        log.setSuspendStartDate(suspendStart);
        log.setSuspendEndDate(today);
        log.setExtendedDays(days);
        log.setReason(request.getReason());
        log.setOperatorId(operatorId);
        studentStatusLogMapper.insert(log);
        return log;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public StudentStatusLog transferClass(Long studentId, TransferRequest request, Long operatorId) {
        // 复用既有转班全量校验与落库（同课程/开班/容量/唯一键恢复/报名 classId 同步）
        // 原班级以 transferStudent 实际定位到的 sourceRecord 为准，避免多班级学员被误推断成其他课程班级
        Map<String, Object> transferResult = transferStudent(studentId, request.getToClassId(), request.getFromClassId());
        Long actualFromClassId = null;
        if (transferResult != null && transferResult.get("fromClassId") instanceof Number n) {
            actualFromClassId = n.longValue();
        }
        Student student = studentMapper.selectById(studentId);
        StudentStatusLog log = new StudentStatusLog();
        log.setStudentId(studentId);
        log.setChangeType(3);
        log.setFromStatus(student != null ? student.getStatus() : null);
        log.setToStatus(student != null ? student.getStatus() : null);
        log.setFromClassId(actualFromClassId);
        log.setToClassId(request.getToClassId());
        log.setReason(request.getReason());
        log.setOperatorId(operatorId);
        studentStatusLogMapper.insert(log);
        return log;
    }

    @Override
    public List<StudentStatusLog> getStatusLogs(Long studentId) {
        return populateStatusLogs(studentStatusLogMapper.selectList(
                new LambdaQueryWrapper<StudentStatusLog>()
                        .eq(StudentStatusLog::getStudentId, studentId)
                        .orderByDesc(StudentStatusLog::getCreatedAt)
                        .orderByDesc(StudentStatusLog::getId)));
    }

    @Override
    public List<StudentStatusLog> getParentStatusLogs(Long parentUserId, Long studentId) {
        Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (binding == null || binding == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
        return getStatusLogs(studentId);
    }

    /** 异动日志展示名称填充（学员/班级/操作人） */
    private List<StudentStatusLog> populateStatusLogs(List<StudentStatusLog> logs) {
        if (logs == null || logs.isEmpty()) {
            return logs;
        }
        for (StudentStatusLog log : logs) {
            log.setStudentName(nameResolver.getStudentName(log.getStudentId()));
            if (log.getFromClassId() != null) {
                log.setFromClassName(nameResolver.getClassName(log.getFromClassId()));
            }
            if (log.getToClassId() != null) {
                log.setToClassName(nameResolver.getClassName(log.getToClassId()));
            }
            if (log.getOperatorId() != null) {
                log.setOperatorName(nameResolver.getUserDisplayName(log.getOperatorId()));
            }
        }
        return logs;
    }

    /**
     * 学员级排课冲突检测（V18）：学员其他在班班级在目标时段（同日期且时间重叠）是否存在待上课次。
     * excludeClassId：转班场景排除即将离开的源班；补课场景不传。
     */
    private void checkStudentScheduleConflict(Long studentId, Long excludeClassId,
                                              java.time.LocalDate date,
                                              java.time.LocalTime start, java.time.LocalTime end) {
        Set<Long> classIds = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId)
                .filter(id -> excludeClassId == null || !id.equals(excludeClassId))
                .collect(Collectors.toSet());
        if (classIds.isEmpty()) {
            return;
        }
        List<com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson> conflicts = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson>()
                        .in(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getClassId, classIds)
                        .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getLessonDate, date)
                        .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getStatus, 1)
                        .lt(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getStartTime, end)
                        .gt(com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson::getEndTime, start));
        if (!conflicts.isEmpty()) {
            throw new BusinessException(409, "该时段与学员其他班级课次冲突，请更换时间");
        }
    }

}
