package com.pzhu.eduadmin.modules.finance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryConditions;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.*;
import com.pzhu.eduadmin.modules.finance.dto.LessonAccountAdjustRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalResult;
import com.pzhu.eduadmin.modules.finance.dto.PaymentReceiptVO;
import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO;
import com.pzhu.eduadmin.modules.finance.mapper.*;
import com.pzhu.eduadmin.modules.statistics.entity.Organization;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FinanceServiceImpl implements FinanceService {

    /** INC-72：退班状态快照解析专用（无状态、线程安全，用静态常量以免新增构造依赖打断既有单测） */
    private static final com.fasterxml.jackson.databind.ObjectMapper WITHDRAW_SNAPSHOT_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final LessonFlowMapper lessonFlowMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final CourseMapper courseMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final StudentMapper studentMapper;
    private final UserMapper userMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StatisticsService statisticsService;
    private final PricingService pricingService;
    private final CoursePackageMapper coursePackageMapper;
    private final PromotionMapper promotionMapper;
    private final PromotionRedemptionMapper promotionRedemptionMapper;
    private final SysConfigService sysConfigService;

    /** 欠费核销所需（可选依赖，便于既有单测）；生产由 Spring 注入。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AttendanceMapper attendanceMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ScheduleLessonMapper scheduleLessonMapper;

    /** 退费通过后终止关联合同（可选依赖）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EnrollmentContractMapper enrollmentContractMapper;

    /**
     * INC-78/79：退班收尾（撤回在途补课与待审批请假）复用学员侧的公共实现，
     * 避免作废缴费、全额退费两条路径与手动退班各写一套、漏掉收尾。
     * 走字段注入而非构造参数，保持既有单测的 {@code new FinanceServiceImpl(...)} 不受影响。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.service.StudentService studentService;

    private static final Map<String, SFunction<PaymentRecord, ?>> PAYMENT_SORT_MAP = Map.of(
            "id", PaymentRecord::getId, "payTime", PaymentRecord::getPayTime, "amount", PaymentRecord::getAmount, "lessonCount", PaymentRecord::getLessonCount
    );
    private static final Map<String, SFunction<RefundRecord, ?>> REFUND_SORT_MAP = Map.of(
            "id", RefundRecord::getId, "createTime", RefundRecord::getCreateTime, "amount", RefundRecord::getAmount, "status", RefundRecord::getStatus
    );
    private static final Map<String, SFunction<LessonAccount, ?>> ACCOUNT_SORT_MAP = Map.of(
            "id", LessonAccount::getId, "remainingLessons", LessonAccount::getRemainingLessons, "totalLessons", LessonAccount::getTotalLessons, "expireDate", LessonAccount::getExpireDate
    );
    private static final Map<String, SFunction<LessonFlow, ?>> FLOW_SORT_MAP = Map.of(
            "id", LessonFlow::getId, "createTime", LessonFlow::getCreateTime, "changeAmount", LessonFlow::getChangeAmount
    );

    @Override
    public Page<PaymentRecord> pagePaymentRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword) {
        return pagePaymentRecords(pageNum, pageSize, sortField, sortOrder, keyword, null, null, null);
    }

    @Override
    public Page<PaymentRecord> pagePaymentRecords(int pageNum, int pageSize, String sortField, String sortOrder,
                                                  String keyword, String startDate, String endDate, Integer payType) {
        LocalDate start = parseDateParam(startDate, "startDate");
        LocalDate end = parseDateParam(endDate, "endDate");
        LambdaQueryWrapper<PaymentRecord> wrapper = new LambdaQueryWrapper<>();
        applyNameKeyword(wrapper, keyword, PaymentRecord::getStudentId, PaymentRecord::getCourseId);
        if (start != null) {
            wrapper.ge(PaymentRecord::getPayTime, start.atStartOfDay());
        }
        if (end != null) {
            // 结束日期含当天：用 < end+1 天，避免 23:59:59 边界漏单
            wrapper.lt(PaymentRecord::getPayTime, end.plusDays(1).atStartOfDay());
        }
        wrapper.eq(payType != null, PaymentRecord::getPayType, payType);
        QueryHelper.applySort(wrapper, sortField, sortOrder, PAYMENT_SORT_MAP, () -> wrapper.orderByDesc(PaymentRecord::getPayTime));
        Page<PaymentRecord> page = paymentRecordMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populatePaymentNames(page.getRecords());
        return page;
    }

    @Override
    public Page<PaymentRecord> pagePaymentsByStudentIds(List<Long> studentIds, int pageNum, int pageSize) {
        if (studentIds == null || studentIds.isEmpty()) {
            return new Page<>(pageNum, pageSize);
        }
        Page<PaymentRecord> page = paymentRecordMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<PaymentRecord>()
                        .in(PaymentRecord::getStudentId, studentIds)
                        .orderByDesc(PaymentRecord::getPayTime)
                        .orderByDesc(PaymentRecord::getId));
        populatePaymentNames(page.getRecords());
        return page;
    }

    /**
     * 财务列表关键词过滤：按学员姓名（以及有课程外键时按课程名）匹配。
     *
     * <p>两个容易踩的点，这里都显式处理：</p>
     * <ol>
     *   <li><b>软删口径必须一致</b>：列表显示姓名走 {@code *IncludeDeleted} 通道（含已软删学员），
     *       所以搜索也必须走含软删的查询，否则会出现"列表显示得出来、搜索却搜不到"。
     *       直接用 {@code like(Student::getName)} 会被 @TableLogic 过滤掉已软删行。</li>
     *   <li><b>无匹配时必须返回空集</b>：若 keyword 有值但姓名/课程名都无命中，必须显式
     *       追加恒假条件；不加条件会退化成"返回全量"，比完全不搜索更隐蔽——用户以为
     *       在搜索，看到的却是全部数据。</li>
     * </ol>
     *
     * @param courseIdColumn 目标实体没有课程外键时传 null（如退费记录、课时流水）
     */
    private <T> void applyNameKeyword(LambdaQueryWrapper<T> wrapper, String keyword,
                                      SFunction<T, Long> studentIdColumn,
                                      SFunction<T, Long> courseIdColumn) {
        if (keyword == null || keyword.isBlank()) {
            return;
        }
        String kw = keyword.trim();
        List<Long> studentIds = studentMapper.selectIdsByNameLikeIncludeDeleted(kw).stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .collect(Collectors.toList());
        List<Long> courseIds = courseIdColumn == null ? Collections.emptyList()
                : courseMapper.selectIdsByNameLikeIncludeDeleted(kw).stream()
                        .map(row -> ((Number) row.get("id")).longValue())
                        .collect(Collectors.toList());

        if (studentIds.isEmpty() && courseIds.isEmpty()) {
            wrapper.apply("1 = 0");
            return;
        }
        wrapper.and(w -> {
            boolean hasPrevious = false;
            if (!studentIds.isEmpty()) {
                w.in(studentIdColumn, studentIds);
                hasPrevious = true;
            }
            if (!courseIds.isEmpty()) {
                if (hasPrevious) {
                    w.or();
                }
                w.in(courseIdColumn, courseIds);
            }
        });
    }

    private void populatePaymentNames(List<PaymentRecord> list) {
        if (list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(PaymentRecord::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> courseIds = list.stream().map(PaymentRecord::getCourseId).collect(Collectors.toSet());
        Map<Long, String> studentNames = loadStudentNamesIncludeDeleted(studentIds);
        Map<Long, String> courseNames = loadCourseNamesIncludeDeleted(courseIds);
        for (PaymentRecord p : list) {
            p.setStudentName(studentNames.getOrDefault(p.getStudentId(), ""));
            p.setCourseName(courseNames.getOrDefault(p.getCourseId(), ""));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public PaymentRecord createPayment(PaymentRecord record) {
        // 服务端控制字段：版本号由 DB 默认 0 起算，禁止客户端伪造
        record.setVersion(null);
        record.setStatus(1);
        // 未选套餐/优惠券时保持原口径校验；选择后由计价引擎推导课时与金额
        boolean priced = record.getPackageId() != null
                || (record.getPromotionCode() != null && !record.getPromotionCode().isBlank());
        if (!priced) {
            if (record.getLessonCount() == null) throw new BusinessException(400, "课时数不能为空");
            if (record.getLessonCount().compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException(400, "课时数必须为正数");
            if (record.getAmount() == null) throw new BusinessException(400, "缴费金额不能为空");
            // 拒绝零金额缴费，防止免费赠送课时
            if (record.getAmount().compareTo(BigDecimal.ZERO) <= 0) throw new BusinessException(400, "缴费金额必须大于零");
        }

        // 先校验报名状态，再写入缴费记录（先校验后写入）
        // V23：事务内 FOR UPDATE 锁报名行，串行化同一报名的并发续费（替代秒级 update_time）
        Enrollment enrollment = enrollmentMapper.selectByIdForUpdate(record.getEnrollmentId());
        if (enrollment == null) {
            // 单测/无锁场景回退普通查询（生产事务内前者已命中并加锁）
            enrollment = enrollmentMapper.selectById(record.getEnrollmentId());
        }
        if (enrollment == null) throw new BusinessException(404, "报名记录不存在");
        // null-safe 状态比较，防止 null 自动拆箱 NPE
        if (!Integer.valueOf(2).equals(enrollment.getStatus()) && !Integer.valueOf(3).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "仅审核通过或已缴费的报名可缴费（续费），当前报名状态不可缴费");
        }

        // 强制从报名记录获取 studentId/courseId，防止前端传入错误值
        record.setStudentId(enrollment.getStudentId());
        record.setCourseId(enrollment.getCourseId());

        // 停用课程不得继续收费（课程本身已软删时 enrollmentMapper 侧仍可能保留历史报名，这里按存在性校验状态）
        Course payingCourse = courseMapper.selectById(record.getCourseId());
        if (payingCourse != null && !Integer.valueOf(1).equals(payingCourse.getStatus())) {
            throw new BusinessException(409, "课程已停用，无法继续缴费，请先恢复课程或调整报名");
        }

        // INC-15：报名挂靠的班级必须仍在开班状态，否则不允许缴费
        // （原实现只校验报名状态，班级已结课/已关闭仍可收钱，进来就欠着课上不完）
        if (enrollment.getClassId() != null) {
            ClassGroup payingClass = classGroupMapper.selectById(enrollment.getClassId());
            if (payingClass != null && payingClass.getStatus() != null && payingClass.getStatus() != 1) {
                throw new BusinessException(409, "报名所在班级已结课或已关闭，无法缴费，请先调整班级");
            }
        }

        // V23：bizNo 幂等 —— 双击/重试直接返回原缴费记录（必须核对学员，防止跨学员泄露）
        if (record.getBizNo() != null && !record.getBizNo().isBlank()) {
            record.setBizNo(record.getBizNo().trim());
            PaymentRecord existed = paymentRecordMapper.selectOne(new LambdaQueryWrapper<PaymentRecord>()
                    .eq(PaymentRecord::getBizNo, record.getBizNo()));
            if (existed != null) {
                if (!Objects.equals(existed.getStudentId(), record.getStudentId())
                        || !Objects.equals(existed.getCourseId(), record.getCourseId())) {
                    throw new BusinessException(409, "该请求流水号已被其他缴费使用，请刷新页面后重试");
                }
                populatePaymentNames(List.of(existed));
                return existed;
            }
        }

        // V23：套餐/优惠券强制服务端重算（前端金额不一致直接 409）
        PricingQuoteVO quote = null;
        if (priced) {
            Integer lessons = record.getLessonCount() != null ? record.getLessonCount().intValue() : null;
            quote = pricingService.quote(record.getCourseId(), record.getPackageId(),
                    record.getPromotionCode(), lessons, record.getStudentId());
            if (record.getAmount() != null && record.getAmount().compareTo(quote.getPayable()) != 0) {
                throw new BusinessException(409, "金额与计价引擎不一致（应付 "
                        + quote.getPayable().toPlainString() + " 元），请刷新后重试");
            }
            record.setOriginalAmount(quote.getOriginalAmount());
            record.setDiscountAmount(quote.getPackageDiscount().add(quote.getPromotionDiscount()));
            record.setBonusLessons(quote.getBonusLessons());
            record.setLessonCount(quote.getTotalLessons());
            record.setAmount(quote.getPayable());
            record.setPackageId(quote.getPackageId());
            record.setPromotionId(quote.getPromotionId());
            record.setUnitPrice(quote.getUnitPrice().setScale(2, RoundingMode.HALF_UP));
        } else if (record.getOriginalAmount() == null) {
            // 非计价模式：优惠相关字段一律由服务端清零，客户端不可伪造
            record.setOriginalAmount(record.getAmount());
            record.setDiscountAmount(BigDecimal.ZERO);
            record.setBonusLessons(BigDecimal.ZERO);
            record.setPromotionId(null);
        }
        if (record.getLessonCount() == null || record.getLessonCount().signum() <= 0) {
            throw new BusinessException(400, "课时数必须为正数");
        }
        if (record.getAmount() == null || record.getAmount().signum() <= 0) {
            throw new BusinessException(400, "缴费金额必须大于零");
        }
        if (!priced) {
            // 手动非定价收款也必须固化折后单价，避免后续欠费/退费估价回退到课程目录原价
            record.setUnitPrice(record.getAmount().divide(record.getLessonCount(), 2, RoundingMode.HALF_UP));
        }

        // CAS 原子更新报名状态作为第一个写操作，防止并发重复缴费。
        // V23：移除秒级 update_time 条件（同秒双提交会误通过），
        // 改由 bizNo 唯一键 + 课时账户 version CAS 兜底防双扣。
        int casRows = enrollmentMapper.update(null,
                new LambdaUpdateWrapper<Enrollment>()
                        .eq(Enrollment::getId, enrollment.getId())
                        .eq(Enrollment::getStatus, enrollment.getStatus())
                        .set(Enrollment::getStatus, 3)
                        .setSql("update_time = NOW()"));
        if (casRows == 0) {
            throw new BusinessException(409, "该报名状态已变更，请刷新重试");
        }
        enrollment.setStatus(3);

        // 缴费类别：显式传值优先；未传时按“学员+课程是否已有有效缴费”推导，避免续费被记成新报
        if (record.getPayCategory() == null) {
            Long priorPayments = paymentRecordMapper.selectCount(new LambdaQueryWrapper<PaymentRecord>()
                    .eq(PaymentRecord::getStudentId, record.getStudentId())
                    .eq(PaymentRecord::getCourseId, record.getCourseId())
                    .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
            record.setPayCategory(priorPayments != null && priorPayments > 0 ? 2 : 1);
        }
        try {
            paymentRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 并发双击撞 biz_no 唯一键：回读并幂等返回
            if (record.getBizNo() != null) {
                PaymentRecord existed = paymentRecordMapper.selectOne(new LambdaQueryWrapper<PaymentRecord>()
                        .eq(PaymentRecord::getBizNo, record.getBizNo()));
                if (existed != null) {
                    populatePaymentNames(List.of(existed));
                    return existed;
                }
            }
            throw new BusinessException(409, "该缴费请求正在处理，请勿重复提交");
        }
        // 电子收据编号：拿到主键后回填 RCPT-8 位流水（同事务，uk_payment_receipt_no 兜底唯一）
        fillReceiptNo(record);

        // V23：优惠核销（锁券行 + 条件占用配额 + 写核销记录；失败整体回滚）
        if (quote != null && quote.getPromotionId() != null) {
            redeemPromotion(record, quote);
        }

        // 课时账户：version CAS 原子加课时，防同秒并发丢失更新
        LessonAccount account = creditLessonAccount(record);
        BigDecimal beforeBalance = account.getRemainingLessons().subtract(record.getLessonCount());

        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(record.getStudentId());
        flow.setSourceType(1);
        flow.setSourceId(record.getId());
        flow.setChangeAmount(record.getLessonCount());
        flow.setChangeType(1);
        flow.setBeforeBalance(beforeBalance);
        flow.setAfterBalance(account.getRemainingLessons());
        flow.setRemark(record.getRemark());
        lessonFlowMapper.insert(flow);

        // P1 欠费核销：本次缴费到账后，优先核销该学员该课程的历史欠费课时（先欠先销）
        settleArrears(record, account, false);

        if (enrollment.getClassId() != null) {
            ClassGroup classGroup = classGroupMapper.selectByIdForUpdate(enrollment.getClassId());
            if (classGroup == null) {
                classGroup = classGroupMapper.selectById(enrollment.getClassId());
            }
            if (classGroup == null) throw new BusinessException(404, "所属班级不存在或已删除");
            // 先检查是否已有活跃记录（status=1），防止续费时重复插入
            ClassStudent activeRecord = classStudentMapper.selectOne(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getClassId, enrollment.getClassId())
                    .eq(ClassStudent::getStudentId, record.getStudentId())
                    .eq(ClassStudent::getStatus, 1));
            long currentCount = classStudentMapper.selectCount(
                    new LambdaQueryWrapper<ClassStudent>()
                            .eq(ClassStudent::getClassId, enrollment.getClassId())
                            .eq(ClassStudent::getStatus, 1));
            long reservedCount = countReservedSeats(enrollment.getClassId(), record.getStudentId());
            int maxCount = effectiveCapacity(classGroup);
            // 仅当学员尚无活跃座位（新入班/恢复）时才做容量预检。
            // 占用名额 = 在班学员 + 待审核/待缴费留位；1对1班型有效容量恒为 1。
            if (activeRecord == null && maxCount > 0 && currentCount + reservedCount >= maxCount) {
                throw new BusinessException(409, "班级已满，无法入班");
            }
            // 检查是否存在退费后的记录（status=3），若有则恢复为活跃状态
            if (activeRecord != null) {
                // 学员已在班级中，续费无需重复加入
            } else {
                ClassStudent refundedRecord = classStudentMapper.selectOne(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, enrollment.getClassId())
                        .eq(ClassStudent::getStudentId, record.getStudentId())
                        .eq(ClassStudent::getStatus, 3));
                if (refundedRecord != null) {
                    refundedRecord.setStatus(1);
                    // 恢复在班：清空离班时间，避免 leaveTime < joinTime 的脏区间
                    refundedRecord.setLeaveTime(null);
                    classStudentMapper.updateById(refundedRecord);
                } else {
                    ClassStudent cs = new ClassStudent();
                    cs.setClassId(enrollment.getClassId());
                    cs.setStudentId(record.getStudentId());
                    cs.setStatus(1);
                    classStudentMapper.insert(cs);
                }
            }
            // 插入/恢复后再次校验班级人数，防止并发请求同时通过预检导致超员。
            // 仅在本次确实新增/恢复座位(activeRecord==null)时复检；在班学员续费不占新座位，
            // 班级已被调成超员时不应拒绝续费（与上方预检豁免一致）
            if (activeRecord == null && maxCount > 0) {
                long newCount = classStudentMapper.selectCount(
                        new LambdaQueryWrapper<ClassStudent>()
                                .eq(ClassStudent::getClassId, enrollment.getClassId())
                                .eq(ClassStudent::getStatus, 1));
                long newReserved = countReservedSeats(enrollment.getClassId(), record.getStudentId());
                if (newCount + newReserved > maxCount) {
                    throw new BusinessException(409, "班级已满，无法入班");
                }
            }
        }

        // INC-42/INC-48：退班（student.status=4）后重新报名缴费，必须把学员状态恢复为在读，
        // 否则重报学员在学员列表里永远显示"已退班"，但实际在班上课、消耗课时。
        Student payingStudent = studentMapper.selectById(record.getStudentId());
        if (payingStudent != null && Integer.valueOf(4).equals(payingStudent.getStatus())) {
            studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<Student>()
                    .eq("id", record.getStudentId())
                    .eq("status", 4)
                    .set("status", 1));
        }

        // 操作日志（日志失败不回滚业务事务）
        try {
            operationLogService.log("财务管理", "登记收费（学员=" + nameResolver.getStudentName(record.getStudentId())
                    + "，金额=" + record.getAmount() + "，id=" + record.getId() + "）");
        } catch (Exception e) {
            log.warn("操作日志写入失败，不影响缴费业务", e);
        }

        return record;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public PaymentRecord voidPayment(Long id, Long operatorId, String reason) {
        // 内部/测试调用保持原语义（视为已确认）
        return doVoidPayment(id, operatorId, reason, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public PaymentRecord voidPayment(Long id, Long operatorId, String reason, boolean confirmWithdraw) {
        return doVoidPayment(id, operatorId, reason, confirmWithdraw);
    }

    private PaymentRecord doVoidPayment(Long id, Long operatorId, String reason, boolean confirmWithdraw) {
        PaymentRecord record = paymentRecordMapper.selectById(id);
        if (record == null) throw new BusinessException(404, "缴费记录不存在");
        // 幂等：已作废直接返回
        if (Integer.valueOf(2).equals(record.getStatus())) {
            return record;
        }
        if (record.getStatus() != null && !Integer.valueOf(1).equals(record.getStatus())) {
            throw new BusinessException(409, "当前缴费状态不支持作废");
        }
        // 有效退费校验：待审核(1)/已通过(2) 均视为有效退费，已驳回(3)/已撤回(4) 不阻断
        Long activeRefunds = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                .eq(RefundRecord::getPaymentRecordId, id)
                .in(RefundRecord::getStatus, 1, 2));
        if (activeRefunds != null && activeRefunds > 0) {
            throw new BusinessException(409, "该笔收费存在待审核或已通过的退费，不能作废");
        }
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, record.getStudentId())
                .eq(LessonAccount::getCourseId, record.getCourseId()));
        if (account == null) {
            throw new BusinessException(409, "该学员不存在课时账户，无法作废");
        }
        BigDecimal lessonCount = record.getLessonCount() != null ? record.getLessonCount() : BigDecimal.ZERO;
        BigDecimal before = account.getRemainingLessons() != null ? account.getRemainingLessons() : BigDecimal.ZERO;
        // V43：若该笔缴费此前自动核销过欠费，作废时需同步回冲欠费核销（恢复欠费、回退已核销课时）
        BigDecimal settledByThisPayment = sumArrearsSettledByPayment(
                id, record.getStudentId(), account.getId());
        BigDecimal netLessonDelta = lessonCount.subtract(settledByThisPayment);
        if (netLessonDelta.compareTo(BigDecimal.ZERO) < 0) netLessonDelta = BigDecimal.ZERO;
        if (before.compareTo(netLessonDelta) < 0) {
            throw new BusinessException(409, "该笔课时已消耗，剩余课时不足回冲，不能作废");
        }
        // V43：作废前先判断该缴费对应课时是否完全未消耗，避免多笔缴费场景误退优惠券配额
        boolean voidLessonsUntouched = lessonsUntouchedForPayment(record);
        LocalDateTime now = LocalDateTime.now();
        // INC-61：作废最后一笔有效缴费会连带把报名置 6 并把学员移出班级（不可逆联动）。
        // 前端必须先弹二次确认，确认后带 confirmWithdraw=true 再提交。
        Long otherValidPayments = paymentRecordMapper.selectCount(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getEnrollmentId, record.getEnrollmentId())
                .ne(PaymentRecord::getId, id)
                .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        if ((otherValidPayments == null || otherValidPayments == 0) && !confirmWithdraw) {
            throw new BusinessException(409,
                    "这是该报名最后一笔有效缴费，作废会联动退班（课时清零、移出班级）。"
                            + "如确需作废，请确认后勾选“同时退班”再提交");
        }
        // CAS：仅正常状态可作废
        int updated = paymentRecordMapper.update(null, new LambdaUpdateWrapper<PaymentRecord>()
                .eq(PaymentRecord::getId, id)
                .and(com.pzhu.eduadmin.common.QueryConditions.validPaymentForUpdate())
                .set(PaymentRecord::getStatus, 2)
                .set(PaymentRecord::getVoidReason, reason)
                .set(PaymentRecord::getVoidTime, now)
                .set(PaymentRecord::getVoidOperatorId, operatorId));
        if (updated == 0) {
            PaymentRecord latest = paymentRecordMapper.selectById(id);
            if (latest != null && Integer.valueOf(2).equals(latest.getStatus())) {
                return latest;
            }
            throw new BusinessException(409, "缴费状态已变更，请刷新后重试");
        }
        // 回冲已加课时（remaining + total 同步扣减，version CAS 防并发）
        int version = account.getVersion() == null ? 0 : account.getVersion();
        int rows = lessonAccountMapper.update(null, new LambdaUpdateWrapper<LessonAccount>()
                .eq(LessonAccount::getId, account.getId())
                .eq(LessonAccount::getVersion, version)
                .setSql("remaining_lessons = remaining_lessons - " + netLessonDelta.toPlainString()
                        + ", total_lessons = total_lessons - " + lessonCount.toPlainString()
                        + ", version = version + 1"));
        if (rows == 0) {
            throw new BusinessException(409, "课时账户更新冲突，请重试");
        }
        BigDecimal after = before.subtract(netLessonDelta);
        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(record.getStudentId());
        flow.setSourceType(1);
        flow.setSourceId(record.getId());
        flow.setChangeAmount(lessonCount.negate());
        flow.setChangeType(2);
        flow.setBeforeBalance(before);
        flow.setAfterBalance(before.subtract(lessonCount));
        flow.setRemark("收费作废回冲（原因：" + reason + "）");
        lessonFlowMapper.insert(flow);

        // V43：回冲欠费核销流水与考勤欠费；净余额变化 = -lessonCount + settled
        if (settledByThisPayment.compareTo(BigDecimal.ZERO) > 0) {
            LessonFlow settleReverse = new LessonFlow();
            settleReverse.setAccountId(account.getId());
            settleReverse.setStudentId(record.getStudentId());
            settleReverse.setSourceType(6);
            settleReverse.setSourceId(record.getId());
            settleReverse.setChangeAmount(settledByThisPayment);
            settleReverse.setChangeType(1);
            settleReverse.setBeforeBalance(before.subtract(lessonCount));
            settleReverse.setAfterBalance(after);
            settleReverse.setRemark("收费作废回冲欠费核销（原因：" + reason + "）");
            lessonFlowMapper.insert(settleReverse);
            reverseArrearsSettlement(record, settledByThisPayment);
        }

        // 作废等同退班：该报名无其他有效缴费时，报名置 6 并移出班级。
        // 之前只把报名退回待缴费(2)，会留下“待缴费、人在班、课时 0”的悬空状态。
        Long validPayments = paymentRecordMapper.selectCount(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getEnrollmentId, record.getEnrollmentId())
                .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        if (validPayments == null || validPayments == 0) {
            Enrollment enrollment = enrollmentMapper.selectById(record.getEnrollmentId());
            enrollmentMapper.update(null, new LambdaUpdateWrapper<Enrollment>()
                    .eq(Enrollment::getId, record.getEnrollmentId())
                    .eq(Enrollment::getStatus, 3)
                    .set(Enrollment::getStatus, 6));
            if (enrollment != null && enrollment.getClassId() != null) {
                ClassStudent cs = classStudentMapper.selectOne(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, enrollment.getClassId())
                        .eq(ClassStudent::getStudentId, record.getStudentId())
                        .eq(ClassStudent::getStatus, 1));
                if (cs != null) {
                    cs.setStatus(3);
                    cs.setLeaveTime(now);
                    classStudentMapper.updateById(cs);
                }
            }
            Long otherActive = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                    .eq(ClassStudent::getStudentId, record.getStudentId())
                    .eq(ClassStudent::getStatus, 1));
            if (otherActive == null || otherActive == 0) {
                com.pzhu.eduadmin.modules.student.entity.Student student = studentMapper.selectById(record.getStudentId());
                if (student != null && !Integer.valueOf(4).equals(student.getStatus())) {
                    student.setStatus(4);
                    studentMapper.updateById(student);
                }
            }
            // INC-78：作废最后一笔缴费同样构成事实退班，但此前没有做退班收尾——
            // 该生待补课仍是「待补课」（多课程学员还能被标记完成，把补课到课写进已退班的课次），
            // 待审批请假仍能审批通过、显示「已通过」却不落考勤，形成假闭环。
            // 按课程收尾：只收这门课的在途申请，不影响该生其他在读课程。
            if (studentService != null && record.getCourseId() != null) {
                studentService.closePendingRequestsAfterWithdraw(
                        record.getStudentId(), record.getCourseId(), "缴费作废联动退班，系统自动撤回");
            }
            // V43：作废最后一笔缴费导致报名终止时，同步终止该报名下未终止的合同
            if (enrollmentContractMapper != null && record.getEnrollmentId() != null) {
                List<EnrollmentContract> contracts = enrollmentContractMapper.selectList(
                        new LambdaQueryWrapper<EnrollmentContract>()
                                .eq(EnrollmentContract::getEnrollmentId, record.getEnrollmentId())
                                .ne(EnrollmentContract::getStatus, 4));
                for (EnrollmentContract contract : contracts) {
                    contract.setStatus(4);
                    String suffix = "缴费作废联动退班，合同终止（缴费id " + id + "）";
                    contract.setRemark(contract.getRemark() == null || contract.getRemark().isBlank()
                            ? suffix : contract.getRemark() + "；" + suffix);
                    enrollmentContractMapper.updateById(contract);
                }
            }
        }

        record.setStatus(2);
        record.setVoidReason(reason);
        record.setVoidTime(now);
        record.setVoidOperatorId(operatorId);

        // INC-137：作废同样只在券开了 quota_return_on_refund 时才退回活动名额，与退费口径一致
        // V43：按该缴费课时是否真的未消耗判断，避免多笔缴费场景误退配额
        releasePromotionOnVoid(id, "作废撤销", voidLessonsUntouched);

        // 审计留痕必须成功：失败回滚整个作废事务
        operationLogService.logStrict("财务管理",
                "作废收费（学员=" + nameResolver.getStudentName(record.getStudentId())
                        + "，缴费id=" + id + "，金额=" + record.getAmount()
                        + "，回冲课时=" + lessonCount.toPlainString()
                        + "，原因=" + reason + "）",
                "PAYMENT", id);
        return record;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RefundRecord withdrawRefund(Long id, Long parentUserId, String reason) {
        RefundRecord record = refundRecordMapper.selectById(id);
        if (record == null) throw new BusinessException(404, "退费记录不存在");
        if (!Objects.equals(record.getApplicantId(), parentUserId)
                || !"PARENT".equals(record.getApplicantRole())) {
            throw new BusinessException(403, "无权撤回该退费申请");
        }
        // V43：家长已与学员解绑时，不得再撤回该学员的退费申请
        if (parentStudentMapper != null && record.getStudentId() != null) {
            Long bound = parentStudentMapper.selectCount(
                    new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.ParentStudent>()
                            .eq(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getParentUserId, parentUserId)
                            .eq(com.pzhu.eduadmin.modules.student.entity.ParentStudent::getStudentId, record.getStudentId()));
            if (bound == null || bound == 0) {
                throw new BusinessException(403, "您已与该学员解绑，无权撤回该学员的退费申请");
            }
        }
        if (Integer.valueOf(4).equals(record.getStatus())) {
            return record;
        }
        if (!Integer.valueOf(1).equals(record.getStatus())) {
            throw new BusinessException(409, "仅待审核的退费申请可撤回");
        }
        String remark = (reason == null || reason.isBlank())
                ? "家长撤回退费申请" : "家长撤回退费申请：" + reason;
        int updated = refundRecordMapper.update(null, new LambdaUpdateWrapper<RefundRecord>()
                .eq(RefundRecord::getId, id)
                .eq(RefundRecord::getStatus, 1)
                .set(RefundRecord::getStatus, 4)
                .set(RefundRecord::getAuditRemark, remark));
        if (updated == 0) {
            RefundRecord latest = refundRecordMapper.selectById(id);
            if (latest != null && Integer.valueOf(4).equals(latest.getStatus())) {
                return latest;
            }
            throw new BusinessException(409, "退费申请状态已变更，请刷新后重试");
        }
        record.setStatus(4);
        record.setAuditRemark(remark);
        operationLogService.logStrict("财务管理",
                "家长撤回退费申请（学员=" + nameResolver.getStudentName(record.getStudentId())
                        + "，退费id=" + id + "，原因=" + (reason == null || reason.isBlank() ? "未填写" : reason) + "）",
                "REFUND", id);
        return record;
    }

    /**
     * 课时账户加课时：version CAS（{@code version = version + 1}）原子递增，
     * 替代秒级 update_time，防止同秒并发续费丢失更新/重复加课时。
     */
    private LessonAccount creditLessonAccount(PaymentRecord record) {
        BigDecimal add = record.getLessonCount();
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, record.getStudentId())
                .eq(LessonAccount::getCourseId, record.getCourseId()));
        if (account == null) {
            account = new LessonAccount();
            account.setStudentId(record.getStudentId());
            account.setCourseId(record.getCourseId());
            account.setTotalLessons(add);
            account.setRemainingLessons(add);
            account.setExpireDate(LocalDate.now()
                    .plusYears(sysConfigService.getInt("lesson_account.default_valid_years", 1)));
            account.setVersion(0);
            try {
                lessonAccountMapper.insert(account);
                return account;
            } catch (DuplicateKeyException e) {
                // 另一线程先创建了账户，改为查询并走 version CAS 追加
                account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                        .eq(LessonAccount::getStudentId, record.getStudentId())
                        .eq(LessonAccount::getCourseId, record.getCourseId()));
                if (account == null) throw new BusinessException(500, "课时账户创建异常，请重试");
            }
        }
        int currentVersion = account.getVersion() == null ? 0 : account.getVersion();
        BigDecimal beforeRemaining = account.getRemainingLessons() != null
                ? account.getRemainingLessons() : BigDecimal.ZERO;
        BigDecimal beforeTotal = account.getTotalLessons() != null
                ? account.getTotalLessons() : BigDecimal.ZERO;
        // 续费有效期顺延：max(当前有效期, 今天) + 课程有效期（年）。
        // 已过期账户从今天重新起算，避免续费后仍是过期状态导致无法扣课。
        int validYears = sysConfigService.getInt("lesson_account.default_valid_years", 1);
        LocalDate baseDate = account.getExpireDate() != null && account.getExpireDate().isAfter(LocalDate.now())
                ? account.getExpireDate() : LocalDate.now();
        LocalDate newExpireDate = baseDate.plusYears(validYears);
        int rows = lessonAccountMapper.update(null, new LambdaUpdateWrapper<LessonAccount>()
                .eq(LessonAccount::getId, account.getId())
                .eq(LessonAccount::getVersion, currentVersion)
                .setSql("remaining_lessons = remaining_lessons + " + add.toPlainString()
                        + ", total_lessons = total_lessons + " + add.toPlainString()
                        + ", version = version + 1")
                .set(LessonAccount::getExpireDate, newExpireDate));
        if (rows == 0) {
            throw new BusinessException(409, "课时账户更新冲突，请重试");
        }
        account.setRemainingLessons(beforeRemaining.add(add));
        account.setTotalLessons(beforeTotal.add(add));
        account.setExpireDate(newExpireDate);
        account.setVersion(currentVersion + 1);
        return account;
    }

    /**
     * 欠费自动核销（P1）：缴费/续费到账后，按考勤产生时间从早到晚核销该学员该课程的历史欠费。
     *
     * <p>核销动作：从本次充值的可用课时中扣除欠费课时、把 attendance.arrear_lessons 置 0、
     * 同步累加 attendance.deduct_lessons（表示该次课最终已扣足），并写 source_type=6
     * （欠费核销）的课时流水作为结算凭据。账龄报表只统计 arrear_lessons&gt;0，因此核销后自动出账。</p>
     */
    private void settleArrears(PaymentRecord record, LessonAccount account, boolean manualAdjust) {
        if (attendanceMapper == null || scheduleLessonMapper == null || account == null) {
            return;
        }
        List<ClassGroup> classes = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                .eq(ClassGroup::getCourseId, record.getCourseId()));
        if (classes.isEmpty()) {
            log.warn("[settle] 欠费核销跳过：课程下无班级, paymentId={}, courseId={}",
                    record.getId(), record.getCourseId());
            return;
        }
        List<Long> classIds = classes.stream().map(ClassGroup::getId).collect(Collectors.toList());
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                .in(ScheduleLesson::getClassId, classIds)
                .select(ScheduleLesson::getId));
        if (lessons.isEmpty()) {
            log.warn("[settle] 欠费核销跳过：班级下无课次, paymentId={}, classIds={}",
                    record.getId(), classIds);
            return;
        }
        List<Long> lessonIds = lessons.stream().map(ScheduleLesson::getId).collect(Collectors.toList());
        List<Attendance> arrears = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                .eq(Attendance::getStudentId, record.getStudentId())
                .in(Attendance::getLessonId, lessonIds)
                .gt(Attendance::getArrearLessons, BigDecimal.ZERO)
                .orderByAsc(Attendance::getCreateTime));
        if (arrears.isEmpty()) return;

        BigDecimal creditedRemaining = account.getRemainingLessons() == null
                ? BigDecimal.ZERO : account.getRemainingLessons();
        BigDecimal available = creditedRemaining;
        BigDecimal totalSettled = BigDecimal.ZERO;
        for (Attendance arrear : arrears) {
            if (available.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal owed = arrear.getArrearLessons();
            BigDecimal settle = owed.min(available);
            if (settle.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal remainingArrear = owed.subtract(settle);
            int arrearRows = attendanceMapper.update(null,
                    new LambdaUpdateWrapper<Attendance>()
                            .eq(Attendance::getId, arrear.getId())
                            .eq(Attendance::getArrearLessons, owed)
                            .set(Attendance::getArrearLessons, remainingArrear)
                            .setSql("deduct_lessons = deduct_lessons + " + settle.toPlainString()));
            if (arrearRows == 0) {
                throw new BusinessException(409, "欠费核销失败：考勤欠费数据已变更，请重试");
            }
            available = available.subtract(settle);
            totalSettled = totalSettled.add(settle);
        }
        if (totalSettled.compareTo(BigDecimal.ZERO) <= 0) return;

        int currentVersion = account.getVersion() == null ? 0 : account.getVersion();
        int rows = lessonAccountMapper.update(null,
                new LambdaUpdateWrapper<LessonAccount>()
                        .eq(LessonAccount::getId, account.getId())
                        .eq(LessonAccount::getVersion, currentVersion)
                        .ge(LessonAccount::getRemainingLessons, totalSettled)
                        .setSql("remaining_lessons = remaining_lessons - " + totalSettled.toPlainString()
                                + ", version = version + 1"));
        if (rows == 0) {
            throw new BusinessException(409, "欠费核销失败：课时账户余额已变更，请重试");
        }

        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(record.getStudentId());
        flow.setSourceType(6); // 欠费核销
        flow.setSourceId(record.getId());
        flow.setChangeAmount(totalSettled.negate());
        flow.setChangeType(2);
        flow.setBeforeBalance(creditedRemaining);
        flow.setAfterBalance(available);
        flow.setRemark((manualAdjust ? "人工调整加课自动核销历史欠费 " : "缴费自动核销历史欠费 ")
                + totalSettled.stripTrailingZeros().toPlainString() + " 课时");
        lessonFlowMapper.insert(flow);

        account.setRemainingLessons(available);
        account.setVersion(currentVersion + 1);
        try {
            operationLogService.log("财务管理", "欠费自动核销（学员="
                    + nameResolver.getStudentName(record.getStudentId())
                    + "，核销=" + totalSettled.stripTrailingZeros().toPlainString()
                    + "，" + (manualAdjust ? "人工调整流水id=" : "缴费id=") + record.getId() + "）");
        } catch (Exception e) {
            log.warn("欠费核销日志写入失败", e);
        }
    }

    /**
     * 优惠核销：先锁券行（FOR UPDATE）→ 复核每生限领 → 条件更新占用配额 → 写核销记录。
     * 配额条件更新 affected=0 时抛 409，事务回滚整笔缴费。
     */
    private void redeemPromotion(PaymentRecord record, PricingQuoteVO quote) {
        Promotion promotion = promotionMapper.selectByIdForUpdate(quote.getPromotionId());
        if (promotion == null || !Integer.valueOf(1).equals(promotion.getStatus())) {
            throw new BusinessException(409, "优惠券已停用或不存在");
        }
        long active = promotionRedemptionMapper.countActiveByStudent(
                promotion.getId(), record.getStudentId());
        int limit = promotion.getPerStudentLimit() != null ? promotion.getPerStudentLimit() : 1;
        if (active >= limit) {
            throw new BusinessException(409, "该学员已用完此优惠券的领取次数");
        }
        int affected = promotionMapper.incrementUsedCount(promotion.getId());
        if (affected == 0) {
            throw new BusinessException(409, "该优惠券不可用或已领完");
        }
        PromotionRedemption redemption = new PromotionRedemption();
        redemption.setPromotionId(promotion.getId());
        redemption.setPaymentRecordId(record.getId());
        redemption.setStudentId(record.getStudentId());
        redemption.setPromotionCode(promotion.getCode());
        redemption.setDiscountAmount(quote.getPromotionDiscount() != null
                ? quote.getPromotionDiscount() : BigDecimal.ZERO);
        redemption.setBonusLessons(Integer.valueOf(3).equals(promotion.getType())
                && promotion.getBonusLessons() != null
                ? promotion.getBonusLessons() : BigDecimal.ZERO);
        redemption.setStatus(1);
        try {
            promotionRedemptionMapper.insert(redemption);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该缴费已使用优惠券，请勿重复提交");
        }
    }

    @Override
    public Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword) {
        return pageRefundRecords(pageNum, pageSize, sortField, sortOrder, keyword, null);
    }

    @Override
    public Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword, Integer status) {
        return pageRefundRecords(pageNum, pageSize, sortField, sortOrder, keyword, status, null, null);
    }

    @Override
    public Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder,
                                                String keyword, Integer status, String startDate, String endDate) {
        LocalDate start = parseDateParam(startDate, "startDate");
        LocalDate end = parseDateParam(endDate, "endDate");
        LambdaQueryWrapper<RefundRecord> wrapper = new LambdaQueryWrapper<>();
        // 退费记录没有 course_id，只能按学员姓名匹配
        applyNameKeyword(wrapper, keyword, RefundRecord::getStudentId, null);
        // 状态精确筛选（与 refundStats 的口径同源：1=待审核 2=已通过 3=已驳回）
        wrapper.eq(status != null, RefundRecord::getStatus, status);
        if (start != null) {
            wrapper.ge(RefundRecord::getCreateTime, start.atStartOfDay());
        }
        if (end != null) {
            wrapper.lt(RefundRecord::getCreateTime, end.plusDays(1).atStartOfDay());
        }
        QueryHelper.applySort(wrapper, sortField, sortOrder, REFUND_SORT_MAP, () -> wrapper.orderByDesc(RefundRecord::getCreateTime));
        Page<RefundRecord> page = refundRecordMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateRefundNames(page.getRecords());
        return page;
    }

    /** 解析可选的 yyyy-MM-dd 参数；空串视为未传，格式错误返回 400 */
    private LocalDate parseDateParam(String value, String paramName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new BusinessException(400, paramName + " 日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    @Override
    public Map<String, Object> refundStats() {
        // 退费单量级很小（当前 10 条），直接全量统计即可，不必写聚合 SQL
        List<RefundRecord> all = refundRecordMapper.selectList(null);
        long pending = all.stream().filter(r -> Integer.valueOf(1).equals(r.getStatus())).count();
        long approved = all.stream().filter(r -> Integer.valueOf(2).equals(r.getStatus())).count();
        long rejected = all.stream().filter(r -> Integer.valueOf(3).equals(r.getStatus())).count();
        BigDecimal approvedAmount = all.stream()
                .filter(r -> Integer.valueOf(2).equals(r.getStatus()))
                .map(RefundRecord::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("pending", pending);
        m.put("approved", approved);
        m.put("rejected", rejected);
        m.put("approvedAmount", approvedAmount);
        return m;
    }

    @Override
    public LessonAccount getAccountByStudentAndCourse(Long studentId, Long courseId) {
        if (studentId == null || courseId == null) {
            return null;
        }
        // 不用 selectOne：同一学员同一课程若历史上有重复账户会抛 TooManyResultsException
        List<LessonAccount> list = lessonAccountMapper.selectList(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, studentId)
                .eq(LessonAccount::getCourseId, courseId)
                .orderByDesc(LessonAccount::getId));
        if (list.isEmpty()) {
            return null;
        }
        // 收费页弹窗要显示「学员 / 课程」名称，必须补填关联名称
        populateAccountNames(list);
        return list.get(0);
    }

    private void populateRefundNames(List<RefundRecord> list) {
        if (list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(RefundRecord::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> applicantIds = list.stream().map(RefundRecord::getApplicantId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = loadStudentNamesIncludeDeleted(studentIds);
        // 空集合传入 selectBatchIds 会生成无效 SQL
        Map<Long, String> userNames = applicantIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(applicantIds).stream()
                .collect(Collectors.toMap(User::getId,
                        u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername(),
                        (a, b) -> a));
        for (RefundRecord r : list) {
            r.setStudentName(studentNames.getOrDefault(r.getStudentId(), ""));
            r.setApplicantName(userNames.getOrDefault(r.getApplicantId(), ""));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public RefundRecord createRefund(RefundRecord record) {
        // 完整业务校验
        if (record.getEnrollmentId() == null) throw new BusinessException(400, "报名ID不能为空");
        if (record.getStudentId() == null) throw new BusinessException(400, "学员ID不能为空");

        Enrollment enrollment = enrollmentMapper.selectById(record.getEnrollmentId());
        if (enrollment == null) throw new BusinessException(404, "报名记录不存在");
        if (!Integer.valueOf(3).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "仅已缴费的报名可申请退费");
        }
        // 强制使用 enrollment 的 studentId，防止请求体伪造导致扣错学员课时
        record.setStudentId(enrollment.getStudentId());

        // 校验是否已有待审核的退费申请
        // note: 此 check-then-insert 在极端并发下存在微小竞态窗口（两个请求同时通过检查）。
        // @Transactional(REPEATABLE_READ) 可缓解但不能完全消除。
        // 二次防线：auditRefund 中的 CAS 原子更新确保同一报名仅一条退费能被审核通过。
        Long pendingCount = refundRecordMapper.selectCount(
                new LambdaQueryWrapper<RefundRecord>()
                        .eq(RefundRecord::getEnrollmentId, record.getEnrollmentId())
                        .eq(RefundRecord::getStatus, 1));
        if (pendingCount > 0) {
            throw new BusinessException(409, "该报名已有待审核的退费申请，请勿重复提交");
        }

        if (record.getLessonCount() != null && record.getLessonCount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "退费课时数不能为负数");
        }
        // 提交时若带金额，校验非负，避免待审核列表出现负数金额
        if (record.getAmount() != null && record.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "退费金额不能为负数");
        }

        record.setStatus(1);
        refundRecordMapper.insert(record);
        return record;
    }

    // ==================== 退费审核 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public RefundRecord auditRefund(Long id, Integer status, Long auditorId, BigDecimal refundAmount) {
        // 兼容旧调用（既有的 4 参测试与内部调用）：转调 5 参重载，备注留空。
        // 注意这是同类调用，内层 @Transactional 不生效，但外层已开事务，语义不变
        return auditRefund(id, status, auditorId, refundAmount, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public RefundRecord auditRefund(Long id, Integer status, Long auditorId, BigDecimal refundAmount, String remark) {
        RefundRecord record = refundRecordMapper.selectById(id);
        if (record == null) throw new BusinessException(404, "退费记录不存在");

        // 同人隔离检测：默认强制「审核人≠申请人」，防止一人自报自批退费。
        // 单管理员机构（演示环境只有一名管理员账号）可通过 sys_config
        // refund.self_audit_allowed=1 显式放开；放开时必须在日志中标注，避免事后无从区分。
        boolean selfAuditAllowed = sysConfigService.getBoolean("refund.self_audit_allowed", false);
        boolean selfAuditUsed = selfAuditAllowed && Objects.equals(record.getApplicantId(), auditorId);
        if (!selfAuditAllowed && Objects.equals(record.getApplicantId(), auditorId)) {
            throw new BusinessException(409, "审核人与申请人不可为同一人，请转交其他财务人员复核");
        }

        BigDecimal finalAmount = null;

        if (status == 2) {
            // 在状态更新之前执行超额校验和金额计算。
            // 此时 record 仍为 status=1，sumApprovedByEnrollmentId 不会包含当前记录，避免重复计入。
            finalAmount = validateAndCalculateRefund(record, refundAmount);
        }

        // 原子更新防止并发重复审核
        // V24：写入 audit_time 作为收付实现制对账基准（看板营收与对账单同源）
        LocalDateTime auditTime = LocalDateTime.now();
        int updated = refundRecordMapper.update(null,
                new LambdaUpdateWrapper<RefundRecord>()
                        .eq(RefundRecord::getId, id)
                        .eq(RefundRecord::getStatus, 1)
                        .set(RefundRecord::getStatus, status)
                        .set(RefundRecord::getAuditorId, auditorId)
                        .set(RefundRecord::getAuditRemark, remark)
                        .set(RefundRecord::getAuditTime, auditTime));
        if (updated == 0) {
            throw new BusinessException(409, "该退费申请已被处理，请刷新后重试");
        }
        // update(null,wrapper) 不突变内存对象，同步状态/审核人，避免返回陈旧的 status=1/auditorId=null
        record.setStatus(status);
        record.setAuditorId(auditorId);
        record.setAuditRemark(remark);
        record.setAuditTime(auditTime);

        if (status == 2) {
            // 审核通过 — 执行退费操作（课时扣减、流水写入）
            // V23：退费前记录课时是否完全未消耗，用于判断是否回退优惠券配额
            boolean lessonsUntouched = lessonsUntouched(record);
            // V43：全额退费需撤销该报名下全部有效缴费的优惠核销，提前记录各笔缴费课时消耗口径
            List<PaymentRecord> enrollmentPayments = new ArrayList<>();
            Map<Long, Boolean> paymentUntouched = new HashMap<>();
            if (record.getEnrollmentId() != null) {
                List<PaymentRecord> queried = paymentRecordMapper.selectList(
                        new LambdaQueryWrapper<PaymentRecord>()
                                .eq(PaymentRecord::getEnrollmentId, record.getEnrollmentId())
                                .and(QueryConditions.validPayment()));
                if (queried != null) {
                    enrollmentPayments = queried;
                }
                for (PaymentRecord p : enrollmentPayments) {
                    if (p.getId() != null && !p.getId().equals(record.getPaymentRecordId())) {
                        paymentUntouched.put(p.getId(), lessonsUntouchedForPayment(p));
                    }
                }
            }
            boolean fullyRefunded = executeRefundApproval(record, finalAmount);
            // INC-160：终止合同与撤销优惠核销都必须以「本报名退干净」为前提。
            // 原实现无条件执行，而管理端 createRefund 允许自定义退费课时数（只校验 ≥0），
            // 于是「退 2 节留 18 节」这种部分退费也会：合同 1→4 直接终止（家长手里已签的合同作废）、
            // 报名仍显示已缴费、该笔缴费挂的优惠核销被整笔撤销（名额凭空放回，可被重复使用）。
            if (fullyRefunded) {
                // 退费通过（全额）：关联报名合同置「已终止」并写入退费单ID
                terminateContracts(record);
                // V23/V43：撤销该报名下全部缴费的优惠核销；单笔缴费时不重复撤销
                Set<Long> revokedPaymentIds = new HashSet<>();
                for (PaymentRecord p : enrollmentPayments) {
                    if (p.getId() == null || !revokedPaymentIds.add(p.getId())) {
                        continue;
                    }
                    boolean untouched = p.getId().equals(record.getPaymentRecordId())
                            ? lessonsUntouched
                            : Boolean.TRUE.equals(paymentUntouched.get(p.getId()));
                    revokePromotionRedemption(p.getId(), "退费撤销", untouched);
                }
                if (record.getPaymentRecordId() != null
                        && !revokedPaymentIds.contains(record.getPaymentRecordId())) {
                    revokePromotionRedemption(record.getPaymentRecordId(), "退费撤销", lessonsUntouched);
                }
            } else {
                log.info("部分退费（退费单={}，金额={}）：报名未退干净，保留合同与优惠核销",
                        record.getId(), finalAmount);
            }

            // 无条件持久化最终退费金额（包括自动计算的情况）
            record.setAmount(finalAmount);
            refundRecordMapper.update(null,
                    new LambdaUpdateWrapper<RefundRecord>()
                            .eq(RefundRecord::getId, id)
                            .set(RefundRecord::getAmount, finalAmount));
        } else if (status == 3) {
            // INC-72：退班是直接生效的（学员置退班、在班与报名一并终止），若这次退班的退费单
            // 被全部驳回，说明「退班退钱」这件事没有成立，而系统又没有「撤销退班」入口，
            // 学员课时余额就会永久冻结。这里按退班时写入的状态快照把学员恢复回去。
            restoreWithdrawIfFullyRejected(record);
        }

        // 操作日志（日志失败不回滚业务事务）
        String studentName = nameResolver.getStudentName(record.getStudentId());
        try {
            operationLogService.log("财务管理", status == 2
                    ? "审核通过退费（学员=" + studentName + "，金额=" + finalAmount + "，id=" + id
                        + (selfAuditUsed ? "，同人自审（refund.self_audit_allowed=1）" : "") + "）"
                    : "驳回退费（学员=" + studentName + "，id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志写入失败，不影响退费业务", e);
        }

        return record;
    }

    /**
     * INC-72：退班联动生成的退费单被全部驳回后，按退班前快照恢复学员状态。
     *
     * <p>退班是直接生效的：学员置 4、在班记录置退出、报名置终止，同时为每个已缴费报名生成退费单。
     * 此前一旦驳回，学员已退班但课时余额仍留在账户，而系统只有「停课→复课」、没有「撤销退班」，
     * 余额就此永久冻结。现按 {@code withdraw_snapshot} 精确回滚到退班前的状态值
     * （不是笼统拍成「在读」：学员原本可能是停课状态，报名原本可能处于待缴费等中间态）。</p>
     *
     * <p>同一学员可能因多个报名产生多张退班退费单，只有当该学员已无任何
     * 待审核/已通过的退班退费单时才回滚，避免「一张驳回就恢复、另一张还在审」的半途状态。
     * 补课与请假在退班时是按业务规则撤回的，属于合理收尾，回滚时不复活，避免陈旧申请重现。</p>
     */
    private void restoreWithdrawIfFullyRejected(RefundRecord record) {
        if (record == null || record.getWithdrawSnapshot() == null
                || record.getWithdrawSnapshot().isBlank()) {
            return;
        }
        Long stillActive = refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                .eq(RefundRecord::getStudentId, record.getStudentId())
                .isNotNull(RefundRecord::getWithdrawSnapshot)
                .in(RefundRecord::getStatus, 1, 2));
        if (stillActive != null && stillActive > 0) {
            return;
        }
        Map<String, Object> snapshot;
        try {
            snapshot = WITHDRAW_SNAPSHOT_MAPPER.readValue(record.getWithdrawSnapshot(), Map.class);
        } catch (Exception e) {
            log.warn("退班快照解析失败，无法自动撤销退班：refundId={}", record.getId(), e);
            return;
        }

        List<String> restored = new ArrayList<>();
        // 0. 恢复在班前校验原班级仍启用且未满（在班人数 + 待缴费留位），避免退费驳回把学员塞回已停/已满班级
        Object csForCheck = snapshot.get("classStudentIds");
        if (csForCheck instanceof List<?> csCheckList && !csCheckList.isEmpty()) {
            List<Long> checkIds = new ArrayList<>();
            for (Object o : csCheckList) {
                Long id = snapshotLong(o);
                if (id != null) checkIds.add(id);
            }
            List<ClassStudent> snapshotRows = checkIds.isEmpty() ? Collections.emptyList()
                    : classStudentMapper.selectBatchIds(checkIds);
            if (snapshotRows == null) snapshotRows = Collections.emptyList();
            for (ClassStudent row : snapshotRows) {
                Long classId = row.getClassId();
                if (classId == null) continue;
                ClassGroup group = classGroupMapper.selectByIdForUpdate(classId);
                if (group == null) group = classGroupMapper.selectById(classId);
                if (group == null || (group.getStatus() != null && !Integer.valueOf(1).equals(group.getStatus()))) {
                    throw new BusinessException(409, "原班级已停用或不存在，无法恢复在班，请先调整班级状态后再驳回退费");
                }
                int max = effectiveCapacity(group);
                if (max <= 0) continue;
                Long active = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classId)
                        .eq(ClassStudent::getStatus, 1)
                        .ne(ClassStudent::getStudentId, record.getStudentId()));
                long occupied = (active == null ? 0L : active) + countReservedSeats(classId, record.getStudentId());
                if (occupied >= max) {
                    throw new BusinessException(409, "原班级已满（容量" + max + "），无法恢复在班，请先调整班级容量或转班后再驳回退费");
                }
            }
        }
        // 1. 报名按原状态恢复
        Object enrollmentObj = snapshot.get("enrollments");
        if (enrollmentObj instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> item)) {
                    continue;
                }
                Long enrollmentId = snapshotLong(item.get("id"));
                Integer enrollmentStatus = snapshotInt(item.get("status"));
                if (enrollmentId == null || enrollmentStatus == null) {
                    continue;
                }
                int rows = enrollmentMapper.update(null, new LambdaUpdateWrapper<Enrollment>()
                        .eq(Enrollment::getId, enrollmentId)
                        .eq(Enrollment::getStatus, 6)   // 仅恢复仍处「已退班」的记录，不动后续人工变更
                        .set(Enrollment::getStatus, enrollmentStatus));
                if (rows > 0) {
                    restored.add("报名" + enrollmentId + "→状态" + enrollmentStatus);
                }
            }
        }
        // 2. 在班记录恢复为在读
        Object classStudentObj = snapshot.get("classStudentIds");
        if (classStudentObj instanceof List<?> csList && !csList.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (Object o : csList) {
                Long id = snapshotLong(o);
                if (id != null) {
                    ids.add(id);
                }
            }
            if (!ids.isEmpty()) {
                int rows = classStudentMapper.update(null, new LambdaUpdateWrapper<ClassStudent>()
                        .in(ClassStudent::getId, ids)
                        .eq(ClassStudent::getStatus, 3)
                        .set(ClassStudent::getStatus, 1)
                        .set(ClassStudent::getLeaveTime, null));
                if (rows > 0) {
                    restored.add("在班记录" + rows + "条→在读");
                }
            }
        }
        // 3. 学员状态恢复（快照缺省按在读 1 处理）
        Integer studentStatus = snapshotInt(snapshot.get("studentStatus"));
        if (studentStatus == null) {
            studentStatus = 1;
        }
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, record.getStudentId())
                .eq(Student::getStatus, 4)               // 仅撤销仍处于退班的学员
                .set(Student::getStatus, studentStatus));
        restored.add("学员→状态" + studentStatus);

        // 状态回滚涉及学籍与资金联动，日志必须严格：写失败连同恢复一起回滚，避免出现无痕改状态
        operationLogService.logStrict("财务管理", "驳回退班退费单（id=" + record.getId()
                + "，学员=" + nameResolver.getStudentName(record.getStudentId())
                + "）后自动撤销退班：" + String.join("，", restored),
                "STUDENT", record.getStudentId());
    }

    private static Long snapshotLong(Object v) {
        return v instanceof Number n ? n.longValue() : null;
    }

    /** 班级有效容量：1对1班型恒为 1，其余取配置上限（0/空表示不限）。 */
    private int effectiveCapacity(ClassGroup classGroup) {
        if (classGroup == null) return 0;
        if (Integer.valueOf(1).equals(classGroup.getClassType())) return 1;
        return classGroup.getMaxStudentCount() != null ? classGroup.getMaxStudentCount() : 0;
    }

    /** 班级待审核/待缴费留位名额：排除已占在班席位的学员与当前学员本人。 */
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

    private static Integer snapshotInt(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    /**
     * INC-70 / INC-86：按「缴费批次 + FIFO 归属」还原某个报名自身的可退额度。
     *
     * <p>课时账户按 (student_id, course_id) 唯一、同一课程多次报名共享余额，且
     * {@code lesson_flow} 没有 enrollment_id，所以「账户剩余课时」不等于「本报名可退课时」。
     * 旧口径 {@code min(账户剩余, 本报名累计购买)} 在本报名课时已上完、而同课程另一报名
     * 仍有剩余时，会把另一报名购买的课时扣掉折现退给本报名。这里改为用缴费批次还原归属。
     *
     * <p>赠送课时一律不折现，消耗顺序为「先冲抵购买课时、再冲抵赠送课时」。
     *
     * @param excludeRefundId 计算「已退课时」时需要排除的退费单 id（审核当前单据时它尚未生效）
     */
    private RefundQuotaCalculator.Quota loadRefundQuota(Long studentId, Long courseId,
                                                         Long enrollmentId, Long excludeRefundId) {
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .eq(PaymentRecord::getStudentId, studentId)
                        .eq(PaymentRecord::getCourseId, courseId)
                        .and(QueryConditions.validPayment()));
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, studentId)
                .eq(LessonAccount::getCourseId, courseId));

        Map<Long, BigDecimal> refundedAmount = new HashMap<>();
        Map<Long, BigDecimal> refundedLessons = new HashMap<>();
        if (!payments.isEmpty()) {
            Set<Long> enrollmentIds = payments.stream().map(PaymentRecord::getEnrollmentId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            List<RefundRecord> approved = refundRecordMapper.selectList(
                    new LambdaQueryWrapper<RefundRecord>()
                            .in(RefundRecord::getEnrollmentId, enrollmentIds)
                            .eq(RefundRecord::getStatus, 2));
            for (RefundRecord r : approved) {
                if (r.getEnrollmentId() == null) {
                    continue;
                }
                if (excludeRefundId != null && excludeRefundId.equals(r.getId())) {
                    continue;
                }
                refundedAmount.merge(r.getEnrollmentId(),
                        r.getAmount() == null ? BigDecimal.ZERO : r.getAmount(), BigDecimal::add);
                refundedLessons.merge(r.getEnrollmentId(),
                        r.getLessonCount() == null ? BigDecimal.ZERO : r.getLessonCount(), BigDecimal::add);
            }
        }

        RefundQuotaCalculator.Quota quota = RefundQuotaCalculator.compute(payments,
                        account == null ? null : account.getTotalLessons(),
                        account == null ? null : account.getRemainingLessons(),
                        refundedAmount, refundedLessons)
                .get(enrollmentId);
        if (quota == null) {
            // 该报名没有任何有效缴费批次可依据（例如老数据缴费未回填 enrollment_id）
            quota = new RefundQuotaCalculator.Quota();
            quota.legacyData = true;
        }
        quota.accountTotal = account == null ? null : account.getTotalLessons();
        quota.accountRemaining = account == null ? null : account.getRemainingLessons();

        if (quota.legacyData) {
            // V23 之前的缴费没有 lesson_count / bonus_lessons 快照，无法按报名归属课时。
            // 沿用历史口径：按账户剩余课时与净缴费额给出可退上限，不误拦旧单据（与修复前行为一致）
            BigDecimal remain = quota.accountRemaining == null ? BigDecimal.ZERO : quota.accountRemaining;
            BigDecimal paidNet = quota.paidAmount.subtract(quota.refundedAmount).max(BigDecimal.ZERO);
            quota.remainingLessons = remain;
            quota.remainingPurchased = remain;
            quota.refundableAmount = paidNet;
            if (quota.unitPrice.compareTo(BigDecimal.ZERO) <= 0 && remain.compareTo(BigDecimal.ZERO) > 0) {
                quota.unitPrice = paidNet.divide(remain, 4, RoundingMode.HALF_UP);
            }
        }
        return quota;
    }

    /**
     * 审核端与家长端共用的退费额度试算出口（INC-76：两个入口必须同源同口径）。
     */
    @Override
    public Map<String, Object> refundQuotaOf(Long enrollmentId) {
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        RefundQuotaCalculator.Quota q = loadRefundQuota(
                enrollment.getStudentId(), enrollment.getCourseId(), enrollmentId, null);
        BigDecimal totalPaid = paymentRecordMapper.sumByEnrollmentId(enrollmentId);
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("enrollmentId", enrollmentId);
        m.put("purchasedLessons", q.purchasedLessons);
        m.put("bonusLessons", q.bonusLessons);
        m.put("consumedPurchased", q.consumedPurchased);
        m.put("consumedBonus", q.consumedBonus);
        m.put("remainingPurchased", q.remainingPurchased);
        m.put("remainingBonus", q.remainingBonus);
        // 家长端与审核端统一展示「本报名剩余课时」，不再是共享账户余额
        m.put("remainingLessons", q.remainingLessons);
        m.put("unitPrice", q.unitPrice.setScale(2, RoundingMode.HALF_UP));
        m.put("refundableAmount", q.refundableAmount);
        m.put("paidAmount", totalPaid == null ? BigDecimal.ZERO : totalPaid);
        m.put("legacyData", q.legacyData);
        return m;
    }

    /**
     * 在记录状态仍为 1（待审核）时执行超额校验和金额计算。
     * 此时 sumApprovedByEnrollmentId 不包含当前记录，避免重复计入导致合法全额退费被拦截。
     *
     * @return 最终退费金额（显式指定或自动计算）
     */
    private BigDecimal validateAndCalculateRefund(RefundRecord record, BigDecimal refundAmount) {
        // 0. 取报名对应的课程ID（绕过逻辑删除）
        Long courseId = enrollmentMapper.selectCourseIdById(record.getEnrollmentId());
        if (courseId == null) throw new BusinessException(404, "报名记录不存在");

        // 1. 金额上限校验：该 enrollment 累计缴费（已排除作废） - 累计已退费
        BigDecimal totalPaid = paymentRecordMapper.sumByEnrollmentId(record.getEnrollmentId());
        if (totalPaid == null || totalPaid.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(409, "该报名已无有效缴费（可能已作废），退费申请只能驳回");
        }
        BigDecimal totalRefunded = refundRecordMapper.sumApprovedByEnrollmentId(record.getEnrollmentId());
        BigDecimal maxRefundable = totalPaid.subtract(totalRefunded);

        // 获取课时账户
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, record.getStudentId())
                .eq(LessonAccount::getCourseId, courseId));
        if (account == null) {
            throw new BusinessException(404, "该学员无课时账户，无法退费");
        }

        // INC-70 / INC-86：以缴费批次还原「本报名自身」的额度，赠送课时不折现。
        // 课时账户按 (student_id, course_id) 共享，本报名的剩余课时必须由批次归属推得，
        // 不能用账户剩余课时封顶，否则会把同课程其他报名购买的课时退给本报名。
        RefundQuotaCalculator.Quota quota = loadRefundQuota(
                record.getStudentId(), courseId, record.getEnrollmentId(), null);
        BigDecimal originalTotalLessons = paymentRecordMapper.sumLessonCountByEnrollmentId(record.getEnrollmentId());
        BigDecimal pricePerLesson = quota.unitPrice;
        BigDecimal refundableRemaining;

        if (quota.legacyData) {
            // 历史数据缺 lesson_count / bonus_lessons 快照：无法按报名归属课时，
            // 退回原「账户余额 ∩ 本报名累计购买」口径，不误拦旧单据
            BigDecimal enrollmentRemaining = originalTotalLessons == null ? BigDecimal.ZERO : originalTotalLessons;
            BigDecimal alreadyRefundedLessons = refundRecordMapper.sumApprovedLessonCountByEnrollmentId(record.getEnrollmentId());
            if (alreadyRefundedLessons != null) {
                enrollmentRemaining = enrollmentRemaining.subtract(alreadyRefundedLessons);
            }
            if (enrollmentRemaining.compareTo(BigDecimal.ZERO) < 0) {
                enrollmentRemaining = BigDecimal.ZERO;
            }
            refundableRemaining = account.getRemainingLessons() == null
                    ? BigDecimal.ZERO
                    : account.getRemainingLessons().min(enrollmentRemaining);
            if (pricePerLesson.compareTo(BigDecimal.ZERO) <= 0
                    && originalTotalLessons != null && originalTotalLessons.compareTo(BigDecimal.ZERO) > 0
                    && totalPaid.compareTo(BigDecimal.ZERO) > 0) {
                pricePerLesson = totalPaid.divide(originalTotalLessons, 4, java.math.RoundingMode.HALF_UP);
            }
        } else {
            refundableRemaining = quota.remainingLessons;
        }
        if (refundableRemaining.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(409, "该报名名下已无可退课时（本报名购买的课时已全部消耗或已退完），退费申请只能驳回");
        }

        // 自动计算退费金额（审核人未显式指定时）
        // INC-86：新口径下可退金额只按「剩余购买课时 × 购买课时单价」，赠送课时不折现；
        // 仅在缺缴费快照的历史数据上沿用原来的单步比例公式
        if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            if (!quota.legacyData) {
                refundAmount = quota.refundableAmount;
            } else if (originalTotalLessons != null && originalTotalLessons.compareTo(BigDecimal.ZERO) > 0
                    && totalPaid.compareTo(BigDecimal.ZERO) > 0) {
                refundAmount = totalPaid.multiply(refundableRemaining)
                        .divide(originalTotalLessons, 2, java.math.RoundingMode.HALF_UP);
            } else {
                refundAmount = BigDecimal.ZERO;
            }
        }

        if (refundAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "退费金额不能为负数");
        }
        if (refundAmount.compareTo(maxRefundable) > 0) {
            throw new BusinessException(409,
                    String.format("退费金额(%.2f)超过可退上限(%.2f)，超出部分需人工核实", refundAmount, maxRefundable));
        }

        // 退费金额不得超过剩余课时价值，防止超额退费
        // INC-86：新口径直接取批次还原出的可退现金额（只含购买课时），
        // 历史数据仍用与自动计算一致的单步比例公式，避免两步法舍入导致合法全额退费被误拒
        BigDecimal lessonValueCap = BigDecimal.ZERO;
        if (!quota.legacyData) {
            lessonValueCap = quota.refundableAmount;
        } else if (originalTotalLessons != null && originalTotalLessons.compareTo(BigDecimal.ZERO) > 0
                && totalPaid.compareTo(BigDecimal.ZERO) > 0) {
            lessonValueCap = totalPaid.multiply(refundableRemaining)
                    .divide(originalTotalLessons, 2, java.math.RoundingMode.HALF_UP);
        }
        if (refundAmount.compareTo(lessonValueCap) > 0) {
            throw new BusinessException(409, "退费金额超过剩余课时价值(" + lessonValueCap + ")");
        }

        return refundAmount;
    }

    /**
     * 审核通过后执行退费操作：课时扣减、流水写入、报名状态更新。
     * 调用前 record 状态已通过 CAS 更新为 2（已审核通过）。
     */
    private boolean executeRefundApproval(RefundRecord record, BigDecimal finalAmount) {
        Long courseId = enrollmentMapper.selectCourseIdById(record.getEnrollmentId());
        if (courseId == null) throw new BusinessException(404, "报名记录不存在");

        BigDecimal totalPaid = paymentRecordMapper.sumByEnrollmentId(record.getEnrollmentId());

        // 获取课时账户
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, record.getStudentId())
                .eq(LessonAccount::getCourseId, courseId));
        if (account == null) {
            throw new BusinessException(404, "该学员无课时账户，无法退费");
        }

        // 剩余课时为 0 时直接拒绝，避免 0 课时扣减的空操作退费
        if (account.getRemainingLessons().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(409, "剩余课时为0，无可退费课时");
        }

        // INC-70 / INC-86：与审核校验同源，按缴费批次还原本报名自身可回退的课时与单价。
        // 进入本方法时当前退费单已被 CAS 置为 status=2，须显式排除，否则会把自己计入「已退」
        BigDecimal originalTotalLessons = paymentRecordMapper.sumLessonCountByEnrollmentId(record.getEnrollmentId());
        RefundQuotaCalculator.Quota quota = loadRefundQuota(
                record.getStudentId(), courseId, record.getEnrollmentId(), record.getId());
        BigDecimal pricePerLesson = quota.unitPrice;
        BigDecimal refundableRemaining;
        if (quota.legacyData) {
            // 历史数据缺 lesson_count 快照：退回账户余额口径（不误拦旧数据）
            BigDecimal enrollmentRemaining = originalTotalLessons == null ? BigDecimal.ZERO : originalTotalLessons;
            BigDecimal alreadyRefundedLessons = refundRecordMapper
                    .sumApprovedLessonCountByEnrollmentIdExcluding(record.getEnrollmentId(), record.getId());
            if (alreadyRefundedLessons != null) {
                enrollmentRemaining = enrollmentRemaining.subtract(alreadyRefundedLessons);
            }
            if (enrollmentRemaining.compareTo(BigDecimal.ZERO) < 0) {
                enrollmentRemaining = BigDecimal.ZERO;
            }
            refundableRemaining = account.getRemainingLessons().min(enrollmentRemaining);
            if (pricePerLesson.compareTo(BigDecimal.ZERO) <= 0
                    && originalTotalLessons != null && originalTotalLessons.compareTo(BigDecimal.ZERO) > 0
                    && totalPaid.compareTo(BigDecimal.ZERO) > 0) {
                pricePerLesson = totalPaid.divide(originalTotalLessons, 4, java.math.RoundingMode.HALF_UP);
            }
        } else {
            refundableRemaining = quota.remainingLessons;
        }
        if (refundableRemaining.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(409, "该报名名下已无可退课时（本报名购买的课时已全部消耗或已退完），无法退费");
        }

        // lessonCount 为 null 时根据退费金额反算课时数
        BigDecimal refundLessonCount;
        if (record.getLessonCount() != null && record.getLessonCount().compareTo(BigDecimal.ZERO) > 0) {
            // 提交时的 lessonCount 可能已过期（期间有考勤消耗），上限为本报名可退课时
            refundLessonCount = record.getLessonCount().min(refundableRemaining);
        } else if (pricePerLesson.compareTo(BigDecimal.ZERO) > 0 && finalAmount.compareTo(BigDecimal.ZERO) > 0) {
            // 反算课时数用高精度(scale=10)，避免 2 位小数舍入误差(最高 0.005×单价)超过下方 0.01 容差，
            // 误拒合法退费（如 50元/单价150 → 0.33课时×150=49.50 < 50 触发假 409）
            refundLessonCount = finalAmount.divide(pricePerLesson, 10, java.math.RoundingMode.HALF_UP);
            // 不超过本报名可退课时
            if (refundLessonCount.compareTo(refundableRemaining) > 0) {
                refundLessonCount = refundableRemaining;
            }
        } else if (finalAmount.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException(400, "无法自动计算退费课时数，请手动填写 lessonCount");
        } else {
            refundLessonCount = BigDecimal.ZERO;
        }
        // 本报名是否被退干净（用于决定报名状态 6），与账户整体是否归零分开判断，
        // 避免同一课程还有其他报名余额时把报名状态错误置为已退费
        boolean enrollmentFullyRefunded = refundLessonCount.compareTo(refundableRemaining) >= 0;

        // 退费金额不得超过"实际回退课时"的价值，防止"退全款只扣 1 课时"的超额退费。
        // validateAndCalculateRefund 的上限是按全部剩余课时计算的，此处按真正回退的课时数二次校验。
        // INC-86：赠送课时不折现，价值上限只按本次回退课时中的「购买课时」部分计算
        BigDecimal chargeablePurchased = quota.legacyData
                ? refundLessonCount
                : refundLessonCount.min(quota.remainingPurchased);
        BigDecimal refundValueCap = chargeablePurchased.multiply(pricePerLesson)
                .setScale(2, java.math.RoundingMode.HALF_UP);
        if (finalAmount.compareTo(refundValueCap.add(new BigDecimal("0.01"))) > 0) {
            throw new BusinessException(409,
                    String.format("退费金额(%.2f)超过回退课时价值(%.2f)，请调整退费课时数或金额", finalAmount, refundValueCap));
        }

        BigDecimal before = account.getRemainingLessons();
        if (before.compareTo(refundLessonCount) < 0) {
            throw new BusinessException(409, "剩余课时不足，无法完成退费课时回退");
        }

        account.setRemainingLessons(before.subtract(refundLessonCount));
        account.setTotalLessons(account.getTotalLessons().subtract(refundLessonCount)); // 同步扣减 totalLessons
        int rows = lessonAccountMapper.updateById(account);
        if (rows == 0) throw new BusinessException(409, "课时账户更新冲突，请重试");

        // 3. 写入退费负向流水（sourceType=4 退费）
        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(record.getStudentId());
        flow.setSourceType(4); // 退费
        flow.setSourceId(record.getId());
        flow.setChangeAmount(refundLessonCount.negate());
        flow.setChangeType(2);
        flow.setBeforeBalance(before);
        flow.setAfterBalance(account.getRemainingLessons());
        flow.setRemark("退费审核通过，回退课时");
        lessonFlowMapper.insert(flow);

        // 3.1 回写实际回退课时数：lessonCount 为空（按金额反算）时原实现不留痕，
        // 导致该报名「已退课时」统计为 0，下次退费会重复侵占配额（INC-05 配套）
        record.setLessonCount(refundLessonCount);
        refundRecordMapper.update(null,
                new LambdaUpdateWrapper<RefundRecord>()
                        .eq(RefundRecord::getId, record.getId())
                        .set(RefundRecord::getLessonCount, refundLessonCount));

        // 4. 本报名被退干净时更新为已退费(6)，防止重复退费。
        // 用「本报名可退课时是否退完」而不是「账户是否归零」判断：
        // 同一课程还有其他报名余额时账户不会归零，报名状态却应当置 6。
        if (enrollmentFullyRefunded) {
            enrollmentMapper.update(null,
                    new LambdaUpdateWrapper<Enrollment>()
                            .eq(Enrollment::getId, record.getEnrollmentId())
                            .eq(Enrollment::getStatus, 3)
                            .set(Enrollment::getStatus, 6));
        }
        // 账户整体归零才把学员从该课程所有班级退出（否则会误退其他报名所在班级）
        if (account.getRemainingLessons().compareTo(BigDecimal.ZERO) <= 0) {
            Set<Long> courseClassIds = classGroupMapper.selectList(
                    new LambdaQueryWrapper<ClassGroup>()
                            .eq(ClassGroup::getCourseId, courseId))
                    .stream()
                    .map(ClassGroup::getId)
                    .collect(Collectors.toSet());

            if (!courseClassIds.isEmpty()) {
                classStudentMapper.update(null,
                        new LambdaUpdateWrapper<ClassStudent>()
                                .eq(ClassStudent::getStudentId, record.getStudentId())
                                .in(ClassStudent::getClassId, courseClassIds)
                                .eq(ClassStudent::getStatus, 1) // 仅影响活跃状态的报名记录
                                .set(ClassStudent::getStatus, 3)
                                .set(ClassStudent::getLeaveTime, java.time.LocalDateTime.now())
                                // update_time 必须同刷：流失统计按 update_time 计月，
                                // 此前该路径只改 status 不写 update_time，导致全额退费退班永久漏计
                                .set(ClassStudent::getUpdateTime, java.time.LocalDateTime.now()));
            }

            // INC-79：全额退费把学员从班级退出后，此前不收尾在途补课/请假，
            // 与手动退班口径不一致——退班学员的待补课仍可被标记完成、待审批请假仍可审批通过，把考勤与到课率带偏。
            // 注意这里刻意不把 student.status 打成 4（退班）：退班态会阻断该生重新报名，
            // 而「全额退费后复购」是 RefundFlowIntegrationTest 断言的产品预期；
            // 学籍状态的退班只能由教务在学员管理里显式操作。
            if (studentService != null) {
                studentService.closePendingRequestsAfterWithdraw(
                        record.getStudentId(), courseId, "全额退费退班，系统自动撤回");
            }
        }
        // INC-160：把「本报名是否退干净」回传给调用方，合同终止与优惠核销撤销只在退干净时执行
        return enrollmentFullyRefunded;
    }

    /**
     * 退费审核通过：把该报名的合同置为「已终止(4)」并关联退费单，保留合同归档与审计链。
     * 合同状态仅做终止标记，不物理删除；后续如需重签由教务新建合同。
     */
    private void terminateContracts(RefundRecord record) {
        if (enrollmentContractMapper == null || record.getEnrollmentId() == null) {
            return;
        }
        List<EnrollmentContract> contracts = enrollmentContractMapper.selectList(
                new LambdaQueryWrapper<EnrollmentContract>()
                        .eq(EnrollmentContract::getEnrollmentId, record.getEnrollmentId())
                        .ne(EnrollmentContract::getStatus, 4));
        for (EnrollmentContract contract : contracts) {
            int previous = contract.getStatus() == null ? 1 : contract.getStatus();
            contract.setStatus(4);
            contract.setRefundRecordId(record.getId());
            // INC-160：待签署(1)的合同在手工入口是禁止直接跳到已终止(4)的（见
            // EnrollmentContractService.updateStatus 的状态机），退费收尾属于服务端豁免，
            // 这里把原状态如实写进备注，避免审计上出现「无签署记录却被终止」的断裂。
            String suffix = "学员退费，合同终止（退费单 " + record.getId()
                    + (previous == 1 ? "，终止前为待签署" : "") + "）";
            contract.setRemark(contract.getRemark() == null ? suffix : contract.getRemark() + "；" + suffix);
            enrollmentContractMapper.updateById(contract);
            operationLogService.log("报名合同",
                    "学员退费自动终止合同（合同ID=" + contract.getId() + "，退费单=" + record.getId()
                            + "，终止前状态=" + previous + "）",
                    "ENROLLMENT_CONTRACT", contract.getId());
        }
    }

    // ==================== 优惠核销撤销（V23） ====================

    /** 退费前判断课时是否完全未消耗（用于 quota_return_on_refund=1 时回退配额）。 */
    private boolean lessonsUntouched(RefundRecord record) {
        Long courseId = enrollmentMapper.selectCourseIdById(record.getEnrollmentId());
        if (courseId == null) {
            return false;
        }
        // INC-70/86 同源问题：课时账户按 (学员, 课程) 唯一，同一课程多次报名共用余额，
        // 旧判断用「账户 total == remaining」，另一报名上过课就会把本报名误判为「已消耗」，
        // 反之亦然，导致活动名额该不该退全看运气。现按缴费批次归属判断本报名自身是否被消耗。
        RefundQuotaCalculator.Quota quota = loadRefundQuota(
                record.getStudentId(), courseId, record.getEnrollmentId(), record.getId());
        if (quota.legacyData) {
            // V23 之前无 lesson_count 快照，无法按报名归属，退回账户整体口径
            return quota.accountRemaining != null
                    && quota.accountTotal != null
                    && quota.accountRemaining.compareTo(quota.accountTotal) == 0;
        }
        return quota.consumedPurchased.compareTo(BigDecimal.ZERO) == 0
                && quota.consumedBonus.compareTo(BigDecimal.ZERO) == 0;
    }

    /**
     * INC-137：优惠名额回退的唯一出口。
     * 此前退费链路要同时满足「红冲成功 + 课时未消耗 + 券开了 quota_return_on_refund」才退名额，
     * 而缴费作废链路只要红冲成功就无条件退名额。同一个「优惠码已用但钱已退回」的业务事实，
     * 走退费不退名额、走作废退名额，promotion.used_count 的含义随入口漂移，
     * 刻意关掉回退的机构会被作废悄悄放回名额。
     * 现两条链路收敛到本方法，统一受机构自己的 quota_return_on_refund 开关约束。
     *
     * @param lessonsUntouched 该笔缴费对应课时是否完全未消耗
     */
    private void revokePromotionRedemption(Long paymentId, String reason, boolean lessonsUntouched) {
        if (paymentId == null) {
            return;
        }
        PromotionRedemption redemption = promotionRedemptionMapper.selectActiveByPaymentId(paymentId);
        if (redemption == null) {
            return;
        }
        int revoked = promotionRedemptionMapper.revokeByPaymentId(paymentId, reason);
        if (revoked == 0 || !lessonsUntouched) {
            return;
        }
        Promotion promotion = promotionMapper.selectById(redemption.getPromotionId());
        if (promotion != null && Integer.valueOf(1).equals(promotion.getQuotaReturnOnRefund())) {
            promotionMapper.decrementUsedCount(redemption.getPromotionId());
        }
    }

    /**
     * 缴费作废：撤销核销。作废的前置条件本身要求课时未被消耗，故 lessonsUntouched 恒为 true，
     * 但是否退回活动名额仍由券上的 quota_return_on_refund 决定（INC-137 统一口径）。
     */
    private void releasePromotionOnVoid(Long paymentId, String reason) {
        releasePromotionOnVoid(paymentId, reason, true);
    }

    private void releasePromotionOnVoid(Long paymentId, String reason, boolean lessonsUntouched) {
        revokePromotionRedemption(paymentId, reason, lessonsUntouched);
    }

    /**
     * V43/V50：统计某笔缴费已自动核销的欠费课时（source_type=6 的负向流水）。
     * 必须按学员 + 账户过滤，并排除人工加课触发的核销流水（source_id 记的是调课流水 id，
     * 可能与另一笔 payment_record.id 撞号），避免作废收款时把别人的/其他业务的核销算进来。
     */
    private BigDecimal sumArrearsSettledByPayment(Long paymentId, Long studentId, Long accountId) {
        if (paymentId == null || lessonFlowMapper == null) {
            return BigDecimal.ZERO;
        }
        try {
            List<LessonFlow> flows = lessonFlowMapper.selectList(new LambdaQueryWrapper<LessonFlow>()
                    .eq(LessonFlow::getSourceType, 6)
                    .eq(LessonFlow::getSourceId, paymentId)
                    .eq(studentId != null, LessonFlow::getStudentId, studentId)
                    .eq(accountId != null, LessonFlow::getAccountId, accountId)
                    .and(w -> w.isNull(LessonFlow::getRemark)
                            .or().notLike(LessonFlow::getRemark, "人工调整加课自动核销%")));
            if (flows == null) {
                return BigDecimal.ZERO;
            }
            BigDecimal total = BigDecimal.ZERO;
            for (LessonFlow f : flows) {
                if (f.getChangeAmount() != null && f.getChangeAmount().compareTo(BigDecimal.ZERO) < 0) {
                    total = total.add(f.getChangeAmount().negate());
                }
            }
            return total;
        } catch (Exception e) {
            log.warn("查询欠费核销流水失败: paymentId={}", paymentId, e);
            return BigDecimal.ZERO;
        }
    }

    /** V43：缴费作废时回冲欠费核销——恢复考勤欠费课时并回退对应实扣。 */
    private void reverseArrearsSettlement(PaymentRecord record, BigDecimal settled) {
        if (record == null || settled == null || settled.compareTo(BigDecimal.ZERO) <= 0
                || attendanceMapper == null || scheduleLessonMapper == null) {
            return;
        }
        try {
            List<ClassGroup> classes = classGroupMapper.selectList(new LambdaQueryWrapper<ClassGroup>()
                    .eq(ClassGroup::getCourseId, record.getCourseId()));
            if (classes == null || classes.isEmpty()) {
                return;
            }
            List<Long> classIds = classes.stream().map(ClassGroup::getId).collect(Collectors.toList());
            List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                    .in(ScheduleLesson::getClassId, classIds)
                    .select(ScheduleLesson::getId));
            if (lessons == null || lessons.isEmpty()) {
                return;
            }
            List<Long> lessonIds = lessons.stream().map(ScheduleLesson::getId).collect(Collectors.toList());
            List<Attendance> rows = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                    .eq(Attendance::getStudentId, record.getStudentId())
                    .in(Attendance::getLessonId, lessonIds)
                    .gt(Attendance::getDeductLessons, BigDecimal.ZERO)
                    .orderByAsc(Attendance::getCreateTime));
            if (rows == null) {
                return;
            }
            BigDecimal remaining = settled;
            for (Attendance a : rows) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                BigDecimal deduct = a.getDeductLessons() == null ? BigDecimal.ZERO : a.getDeductLessons();
                if (deduct.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal take = deduct.min(remaining);
                BigDecimal arrear = a.getArrearLessons() == null ? BigDecimal.ZERO : a.getArrearLessons();
                a.setDeductLessons(deduct.subtract(take));
                a.setArrearLessons(arrear.add(take));
                attendanceMapper.updateById(a);
                remaining = remaining.subtract(take);
            }
        } catch (Exception e) {
            log.warn("回冲欠费核销考勤失败: paymentId={}", record.getId(), e);
        }
    }

    /** V43：某笔缴费对应课时是否完全未消耗（作废/退费撤销优惠核销共用，按缴费批次归属口径）。 */
    private boolean lessonsUntouchedForPayment(PaymentRecord record) {
        if (record == null) {
            return false;
        }
        try {
            if (promotionRedemptionMapper == null
                    || promotionRedemptionMapper.selectActiveByPaymentId(record.getId()) == null) {
                return false;
            }
            Long courseId = record.getCourseId();
            if (courseId == null && record.getEnrollmentId() != null) {
                courseId = enrollmentMapper.selectCourseIdById(record.getEnrollmentId());
            }
            if (courseId == null || record.getEnrollmentId() == null) {
                return false;
            }
            RefundQuotaCalculator.Quota quota = loadRefundQuota(
                    record.getStudentId(), courseId, record.getEnrollmentId(), null);
            if (quota == null) {
                return false;
            }
            if (quota.legacyData) {
                return quota.accountRemaining != null && quota.accountTotal != null
                        && quota.accountRemaining.compareTo(quota.accountTotal) == 0;
            }
            return quota.consumedPurchased.compareTo(BigDecimal.ZERO) == 0
                    && quota.consumedBonus.compareTo(BigDecimal.ZERO) == 0;
        } catch (Exception e) {
            log.warn("判断缴费课时是否未消耗失败: paymentId={}", record.getId(), e);
            return false;
        }
    }

    // ==================== 课时账户 ====================

    @Override
    public Page<LessonAccount> pageLessonAccounts(int pageNum, int pageSize, String sortField, String sortOrder, String keyword) {
        return pageLessonAccounts(pageNum, pageSize, sortField, sortOrder, keyword, null);
    }

    @Override
    public Page<LessonAccount> pageLessonAccounts(int pageNum, int pageSize, String sortField, String sortOrder, String keyword, Long studentId) {
        LambdaQueryWrapper<LessonAccount> wrapper = new LambdaQueryWrapper<>();
        if (studentId != null) {
            wrapper.eq(LessonAccount::getStudentId, studentId);
        }
        applyNameKeyword(wrapper, keyword, LessonAccount::getStudentId, LessonAccount::getCourseId);
        QueryHelper.applySort(wrapper, sortField, sortOrder, ACCOUNT_SORT_MAP, () -> wrapper.orderByDesc(LessonAccount::getId));
        Page<LessonAccount> page = lessonAccountMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateAccountNames(page.getRecords());
        return page;
    }

    private void populateAccountNames(List<LessonAccount> list) {
        if (list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(LessonAccount::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> courseIds = list.stream().map(LessonAccount::getCourseId).collect(Collectors.toSet());
        Map<Long, String> studentNames = loadStudentNamesIncludeDeleted(studentIds);
        Map<Long, String> courseNames = loadCourseNamesIncludeDeleted(courseIds);
        // 续费定价参考：课程整包价与总课时（软删课程查不到 → null，家长端不展示续费入口）
        Map<Long, Course> courseMap = courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
        for (LessonAccount a : list) {
            a.setStudentName(studentNames.getOrDefault(a.getStudentId(), ""));
            a.setCourseName(courseNames.getOrDefault(a.getCourseId(), ""));
            Course c = courseMap.get(a.getCourseId());
            a.setCoursePrice(c != null ? c.getPrice() : null);
            a.setCourseTotalLessons(c != null ? c.getTotalLessons() : null);
        }
    }

    @Override
    public Map<String, Object> getStudentArrears(Long studentId) {
        BigDecimal arrearLessons = BigDecimal.ZERO;
        BigDecimal arrearAmount = BigDecimal.ZERO;
        boolean estimated = false;
        if (studentId != null && attendanceMapper != null) {
            List<Attendance> arrears = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>()
                            .eq(Attendance::getStudentId, studentId)
                            .gt(Attendance::getArrearLessons, BigDecimal.ZERO));
            if (!arrears.isEmpty()) {
                Set<Long> lessonIds = arrears.stream().map(Attendance::getLessonId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, ScheduleLesson> lessonMap = lessonIds.isEmpty() ? Map.of()
                        : scheduleLessonMapper.selectBatchIds(lessonIds).stream()
                                .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
                Set<Long> classIds = lessonMap.values().stream().map(ScheduleLesson::getClassId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, ClassGroup> classMap = classIds.isEmpty() ? Map.of()
                        : classGroupMapper.selectBatchIds(classIds).stream()
                                .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));
                Set<Long> courseIds = classMap.values().stream().map(ClassGroup::getCourseId)
                        .filter(Objects::nonNull).collect(Collectors.toSet());
                Map<Long, Course> courseMap = courseIds.isEmpty() ? Map.of()
                        : courseMapper.selectBatchIds(courseIds).stream()
                                .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
                // INC-83 + 83-bis：欠费金额是「估算值」，此前一律用课程当前挂牌价 ÷ 当前总课时折算，
                // 机构调价或改课时后历史欠费金额会当场变化，而该学员该课程实际成交的折后单价
                // 早已作为 payment_record.unit_price 快照落库，却没被使用。
                // 现优先取最近一笔有效缴费的实付单价，无缴费记录才回落挂牌价折算，并标注估算口径。
                Map<Long, BigDecimal> unitPriceCache = new HashMap<>();
                Set<Long> listPriceFallbackCourses = new java.util.HashSet<>();
                for (Attendance arrear : arrears) {
                    arrearLessons = arrearLessons.add(arrear.getArrearLessons());
                    ScheduleLesson lesson = lessonMap.get(arrear.getLessonId());
                    ClassGroup classGroup = lesson != null ? classMap.get(lesson.getClassId()) : null;
                    Long arrearCourseId = classGroup != null ? classGroup.getCourseId() : null;
                    if (arrearCourseId == null) {
                        continue;
                    }
                    if (!unitPriceCache.containsKey(arrearCourseId)) {
                        BigDecimal up = arrearUnitPrice(studentId, arrearCourseId,
                                courseMap.get(arrearCourseId), listPriceFallbackCourses);
                        if (up != null) {
                            unitPriceCache.put(arrearCourseId, up);
                        }
                    }
                    BigDecimal unitPrice = unitPriceCache.get(arrearCourseId);
                    if (unitPrice == null) {
                        continue;
                    }
                    arrearAmount = arrearAmount.add(arrear.getArrearLessons().multiply(unitPrice));
                }
                estimated = !listPriceFallbackCourses.isEmpty();
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("arrearLessons", arrearLessons);
        result.put("arrearAmount", arrearAmount.setScale(2, RoundingMode.HALF_UP));
        result.put("hasArrears", arrearLessons.compareTo(BigDecimal.ZERO) > 0);
        // INC-83：欠费金额是按课时折算的估算值，不是账单确定额，返回体显式给出口径，
        // 前端「欠费」列 hover 展示，避免机构把它当成应收实数对账。
        result.put("estimated", true);
        result.put("estimateNote", estimated
                ? "按学员该课程实付单价估算；无缴费单价快照的课程已按当前挂牌价折算，调价后金额会变化"
                : "按学员各课程最近一笔缴费的实付单价估算，未使用课程挂牌价");
        return result;
    }

    /**
     * INC-83 + 83-bis：欠费折算单价的取数口径。
     * 优先该学员该课程最近一笔<b>有效</b>缴费的 {@code unit_price} 快照（V23 起落库的折后单价），
     * 取不到才回落到课程挂牌价 ÷ 总课时，并把该课程登记进 {@code listPriceFallbackCourses}
     * 以便返回体标注估算口径。
     */
    private BigDecimal arrearUnitPrice(Long studentId, Long courseId, Course course,
                                       Set<Long> listPriceFallbackCourses) {
        if (courseId == null) {
            return null;
        }
        try {
            List<PaymentRecord> latest = paymentRecordMapper.selectList(
                    new LambdaQueryWrapper<PaymentRecord>()
                            .eq(PaymentRecord::getStudentId, studentId)
                            .eq(PaymentRecord::getCourseId, courseId)
                            .isNotNull(PaymentRecord::getUnitPrice)
                            .and(QueryConditions.validPayment())
                            .orderByDesc(PaymentRecord::getPayTime)
                            .orderByDesc(PaymentRecord::getId)
                            .last("LIMIT 1"));
            if (!latest.isEmpty()) {
                BigDecimal snap = latest.get(0).getUnitPrice();
                if (snap != null && snap.compareTo(BigDecimal.ZERO) > 0) {
                    return snap;
                }
            }
        } catch (Exception e) {
            log.warn("读取缴费单价快照失败，回落挂牌价：studentId={}, courseId={}", studentId, courseId, e);
        }
        if (course != null && course.getPrice() != null
                && course.getTotalLessons() != null && course.getTotalLessons() > 0) {
            listPriceFallbackCourses.add(courseId);
            return course.getPrice().divide(BigDecimal.valueOf(course.getTotalLessons()),
                    4, RoundingMode.HALF_UP);
        }
        return null;
    }

    @Override
    public LessonAccount getLessonAccountById(Long id) {
        return lessonAccountMapper.selectById(id);
    }

    @Override
    public List<LessonAccount> getByStudentId(Long studentId) {
        List<LessonAccount> list = lessonAccountMapper.selectList(
                new LambdaQueryWrapper<LessonAccount>().eq(LessonAccount::getStudentId, studentId));
        populateAccountNames(list);
        return list;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public LessonFlow adjustLessons(Long accountId, LessonAccountAdjustRequest req) {
        if (accountId == null) {
            throw new BusinessException(400, "课时账户ID不能为空");
        }

        BigDecimal delta = req.getDirection() == 1 ? req.getAmount() : req.getAmount().negate();

        // 1. 幂等前置：同一 bizNo 已处理则返回原流水（覆盖"请求超时后人工重试"这类串行重放）。
        //    若 bizNo 被复用到别的账户或别的金额，不能静默返回，否则等于吞掉一次真实调整。
        LessonFlow existed = lessonFlowMapper.selectOne(
                new LambdaQueryWrapper<LessonFlow>().eq(LessonFlow::getBizNo, req.getBizNo()));
        if (existed != null) {
            boolean sameAccount = Objects.equals(existed.getAccountId(), accountId);
            boolean sameAmount = existed.getChangeAmount() != null
                    && existed.getChangeAmount().compareTo(delta) == 0;
            if (!sameAccount || !sameAmount) {
                throw new BusinessException(409, "请求流水号已被其他调整使用，请刷新页面后重试");
            }
            return existed;
        }

        LessonAccount account = lessonAccountMapper.selectById(accountId);
        if (account == null) {
            throw new BusinessException(404, "课时账户不存在");
        }

        BigDecimal before = account.getRemainingLessons();
        BigDecimal after = before.add(delta);
        // 人工调账必须把"输错数"当场暴露，不能像考勤那样截断到 0（考勤是课已上完的既成事实）
        if (after.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(409,
                    String.format("扣减课时超过剩余课时（当前剩余 %s），请调整后重试", before.toPlainString()));
        }
        BigDecimal beforeTotal = account.getTotalLessons() == null ? BigDecimal.ZERO : account.getTotalLessons();
        BigDecimal afterTotal = beforeTotal.add(delta);
        // 维持 total >= remaining，否则移动端"已消耗 = total - remaining"会出现负值
        if (afterTotal.compareTo(after) < 0) {
            throw new BusinessException(409, "总课时不足以抵扣本次调整，请核对账户数据");
        }

        // 2. 显式 CAS：remaining + version 双条件，与考勤扣减/退费/充值共用同一 version 序列
        int currentVersion = account.getVersion() == null ? 0 : account.getVersion();
        int rows = lessonAccountMapper.update(null,
                new LambdaUpdateWrapper<LessonAccount>()
                        .eq(LessonAccount::getId, account.getId())
                        .eq(LessonAccount::getRemainingLessons, before)
                        .eq(LessonAccount::getVersion, currentVersion)
                        .set(LessonAccount::getRemainingLessons, after)
                        .set(LessonAccount::getTotalLessons, afterTotal)
                        .set(LessonAccount::getVersion, currentVersion + 1));
        if (rows == 0) {
            throw new BusinessException(409, "课时账户已被其他操作修改，请刷新后重试");
        }

        // 3. 流水：source_type=5 人工调整 / change_type=4 / 金额带符号
        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(account.getStudentId());
        flow.setSourceType(5);
        flow.setBizNo(req.getBizNo());
        flow.setChangeAmount(delta);
        flow.setChangeType(4);
        flow.setBeforeBalance(before);
        flow.setAfterBalance(after);
        flow.setRemark("人工调整：" + req.getRemark());
        try {
            lessonFlowMapper.insert(flow);
        } catch (DuplicateKeyException e) {
            // 并发双击时另一请求已写入同一 bizNo → 409，让事务回滚本次账户变更
            throw new BusinessException(409, "该调整请求正在处理，请勿重复提交");
        }

        // V43：正向人工加课同样需要触发欠费核销，避免「余额与欠费并存」
        if (delta.compareTo(BigDecimal.ZERO) > 0 && account.getStudentId() != null && account.getCourseId() != null) {
            account.setRemainingLessons(after);
            account.setVersion(currentVersion + 1);
            PaymentRecord pseudo = new PaymentRecord();
            pseudo.setId(flow.getId());
            pseudo.setStudentId(account.getStudentId());
            pseudo.setCourseId(account.getCourseId());
            settleArrears(pseudo, account, true);
            after = account.getRemainingLessons();
            flow.setAfterBalance(after);
        }

        // 4. 操作日志（失败不回滚业务事务），操作人由 OperationLogService 从当前登录态取
        try {
            operationLogService.log("财务管理",
                    "人工调整课时（学员=" + nameResolver.getStudentName(account.getStudentId())
                            + "，课程ID=" + account.getCourseId()
                            + "，" + (delta.signum() > 0 ? "+" : "") + delta.toPlainString()
                            + "，调整后=" + after.toPlainString()
                            + "，原因=" + req.getRemark() + "）",
                    "LESSON_ACCOUNT", account.getId());
        } catch (Exception e) {
            log.warn("操作日志写入失败，不影响课时调整", e);
        }

        return flow;
    }

    @Override
    public Page<LessonFlow> pageLessonFlows(int pageNum, int pageSize, String sortField, String sortOrder, String keyword) {
        LambdaQueryWrapper<LessonFlow> wrapper = new LambdaQueryWrapper<>();
        // 课时流水没有 course_id，只能按学员姓名匹配
        applyNameKeyword(wrapper, keyword, LessonFlow::getStudentId, null);
        QueryHelper.applySort(wrapper, sortField, sortOrder, FLOW_SORT_MAP, () -> wrapper.orderByDesc(LessonFlow::getCreateTime));
        Page<LessonFlow> page = lessonFlowMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateFlowNames(page.getRecords());
        return page;
    }

    private void populateFlowNames(List<LessonFlow> list) {
        if (list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(LessonFlow::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (studentIds.isEmpty()) return;
        Map<Long, String> studentNames = loadStudentNamesIncludeDeleted(studentIds);
        for (LessonFlow f : list) {
            f.setStudentName(studentNames.getOrDefault(f.getStudentId(), ""));
        }
    }

    /**
     * 加载学员姓名映射（绕过 @TableLogic，包含已逻辑删除的学员）。
     *
     * <p>用于历史流水/退费/收费/课时账户等可能引用已删学员的页面。
     * 历史记录必须保留当时姓名，不能因学员被软删而消失。</p>
     */
    private Map<Long, String> loadStudentNamesIncludeDeleted(Set<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) return Collections.emptyMap();
        List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
        return raw.stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> (String) m.get("name"),
                        (a, b) -> a));
    }

    /** 绕过 @TableLogic 加载课程名映射（含已软删课程） */
    private Map<Long, String> loadCourseNamesIncludeDeleted(Set<Long> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) return Collections.emptyMap();
        List<Map<String, Object>> raw = courseMapper.selectNamesByIdsIncludeDeleted(courseIds);
        return raw.stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> (String) m.get("name"),
                        (a, b) -> a));
    }

    @Override
    public List<PaymentRecord> getPaymentsByStudentIds(List<Long> studentIds) {
        List<PaymentRecord> list = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .in(PaymentRecord::getStudentId, studentIds)
                        .orderByDesc(PaymentRecord::getPayTime));
        populatePaymentNames(list);
        return list;
    }

    @Override
    public List<LessonFlow> getFlowsByStudentId(Long studentId, int limit) {
        Page<LessonFlow> page = lessonFlowMapper.selectPage(
                new Page<>(1, limit),
                new LambdaQueryWrapper<LessonFlow>().eq(LessonFlow::getStudentId, studentId)
                        .orderByDesc(LessonFlow::getCreateTime));
        return page.getRecords();
    }

    @Override
    public Page<LessonFlow> pageFlowsByStudentId(Long studentId, int pageNum, int pageSize) {
        Page<LessonFlow> page = lessonFlowMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<LessonFlow>()
                        .eq(LessonFlow::getStudentId, studentId)
                        .orderByDesc(LessonFlow::getCreateTime)
                        .orderByDesc(LessonFlow::getId));
        populateFlowNames(page.getRecords());
        return page;
    }

    // ==================== 家长一键续费 + 电子收据（V17） ====================

    /** 电子收据编号：insert 拿到主键后回填 RCPT-8 位流水（uk_payment_receipt_no 兜底唯一）。 */
    private void fillReceiptNo(PaymentRecord record) {
        if (record.getId() == null || record.getReceiptNo() != null) {
            return;
        }
        String receiptNo = String.format("RCPT-%08d", record.getId());
        paymentRecordMapper.update(null, new LambdaUpdateWrapper<PaymentRecord>()
                .eq(PaymentRecord::getId, record.getId())
                .set(PaymentRecord::getReceiptNo, receiptNo));
        record.setReceiptNo(receiptNo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ParentRenewalResult parentRenewal(Long parentUserId, ParentRenewalRequest request) {
        // 1. 参数校验（金额绝不来自前端）
        if (request == null || request.getStudentId() == null || request.getCourseId() == null) {
            throw new BusinessException(400, "学员与课程不能为空");
        }
        // V52：续费幂等键必填，防报名已是 status=3 时 3->3 CAS 失效导致双击双倍入账
        if (request.getBizNo() == null || request.getBizNo().isBlank()) {
            throw new BusinessException(400, "续费请求流水号不能为空，请刷新后重试");
        }
        if (request.getBizNo().trim().length() > 64) {
            throw new BusinessException(400, "续费请求流水号长度不能超过64");
        }
        request.setBizNo(request.getBizNo().trim());
        // V23：选套餐/券时课时由计价引擎推导（套餐按套餐课时，券只影响金额/赠课）
        boolean priced = request.getPackageId() != null
                || (request.getPromotionCode() != null && !request.getPromotionCode().isBlank());
        if (!priced && (request.getLessons() == null
                || request.getLessons() < 1 || request.getLessons() > 200)) {
            throw new BusinessException(400, "续费课时数须为 1~200 的整数");
        }
        // 2. 家长-学员绑定归属校验
        Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, request.getStudentId()));
        if (binding == null || binding == 0) {
            throw new BusinessException(403, "您与该学员没有绑定关系，无法续费");
        }
        // 3. 课程与定价：单价 = 课程整包价 / 总课时（BigDecimal 精确计算，金额全部由后端推导）
        Course course = courseMapper.selectById(request.getCourseId());
        if (course == null) {
            throw new BusinessException(404, "课程不存在或已下架");
        }
        if (!Integer.valueOf(1).equals(course.getStatus())) {
            throw new BusinessException(409, "课程已下架，无法在线续费");
        }
        if (course.getPrice() == null || course.getPrice().signum() <= 0
                || course.getTotalLessons() == null || course.getTotalLessons() <= 0) {
            throw new BusinessException(409, "课程价格配置异常，无法在线续费，请联系教务");
        }
        // 4. 学员须已有该课程课时账户或有效报名（二者其一）
        LessonAccount account = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, request.getStudentId())
                .eq(LessonAccount::getCourseId, request.getCourseId()));
        if (account == null) {
            Long activeEnrollment = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                    .eq(Enrollment::getStudentId, request.getStudentId())
                    .eq(Enrollment::getCourseId, request.getCourseId())
                    .in(Enrollment::getStatus, List.of(2, 3)));
            if (activeEnrollment == null || activeEnrollment == 0) {
                throw new BusinessException(409, "该学员在该课程下无课时账户且无有效报名，请联系教务办理");
            }
        }
        // 5. 定位有效报名（优先已完成 3；仅有待缴费 2 时由 createPayment CAS 置为已完成）
        List<Enrollment> enrollments = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, request.getStudentId())
                .eq(Enrollment::getCourseId, request.getCourseId())
                .in(Enrollment::getStatus, List.of(2, 3))
                .orderByDesc(Enrollment::getId));
        if (enrollments.isEmpty()) {
            throw new BusinessException(409, "未找到该课程的有效报名记录，无法续费");
        }
        Enrollment enrollment = enrollments.get(0);
        // 6. 构造缴费记录并复用现有入账逻辑（同事务：缴费记录 → 课时账户 → 流水 → 班级座位恢复）
        PaymentRecord record = new PaymentRecord();
        record.setEnrollmentId(enrollment.getId());
        record.setPayType(2); // 模拟支付
        record.setPayTime(LocalDateTime.now());
        record.setOperatorId(parentUserId);
        record.setOperatorRole("PARENT");
        record.setPayCategory(2); // 续费
        record.setPackageId(request.getPackageId());
        record.setPromotionCode(request.getPromotionCode());
        record.setBizNo(request.getBizNo());
        String method = "ALIPAY".equals(request.getPayMethod()) ? "支付宝" : "微信";
        if (!priced) {
            // 原口径：线性单价 × 课时（未选套餐/优惠券时 100% 保持旧行为）
            BigDecimal perLesson = course.getPrice()
                    .divide(BigDecimal.valueOf(course.getTotalLessons()), 4, RoundingMode.HALF_UP);
            BigDecimal amount = perLesson
                    .multiply(BigDecimal.valueOf(request.getLessons()))
                    .setScale(2, RoundingMode.HALF_UP);
            record.setLessonCount(BigDecimal.valueOf(request.getLessons()));
            record.setAmount(amount);
            record.setRemark("家长一键续费（" + method + "模拟支付）");
        } else {
            // 计价引擎重算：金额/课时/赠课/优惠在 createPayment 内统一下单校验
            record.setLessonCount(request.getLessons() != null
                    ? BigDecimal.valueOf(request.getLessons()) : null);
            record.setRemark("家长一键续费（" + method + "模拟支付，套餐/优惠券）");
        }
        // 同类调用：外层 parentRenewal 事务已开启，内层 @Transactional 注解失效但语义一致。
        // 必须接住返回值：重复 bizNo 幂等命中时返回的是原缴费记录，而不是入参 record。
        PaymentRecord saved = createPayment(record);
        // 7. 续费后余额
        LessonAccount after = lessonAccountMapper.selectOne(new LambdaQueryWrapper<LessonAccount>()
                .eq(LessonAccount::getStudentId, request.getStudentId())
                .eq(LessonAccount::getCourseId, request.getCourseId()));
        return ParentRenewalResult.builder()
                .paymentId(saved.getId())
                .receiptNo(saved.getReceiptNo())
                .amount(saved.getAmount())
                .remainingLessons(after != null ? after.getRemainingLessons() : null)
                .courseName(course.getName())
                .build();
    }

    @Override
    public PaymentReceiptVO getPaymentReceipt(Long paymentId) {
        return buildReceipt(requirePayment(paymentId));
    }

    @Override
    public PaymentReceiptVO getParentPaymentReceipt(Long parentUserId, Long paymentId) {
        PaymentRecord record = requirePayment(paymentId);
        Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, record.getStudentId()));
        if (binding == null || binding == 0) {
            throw new BusinessException(403, "无权查看该缴费记录");
        }
        return buildReceipt(record);
    }

    private PaymentRecord requirePayment(Long paymentId) {
        PaymentRecord record = paymentRecordMapper.selectById(paymentId);
        if (record == null) {
            throw new BusinessException(404, "缴费记录不存在");
        }
        return record;
    }

    @Override
    public PaymentRecord getPaymentRecord(Long paymentId) {
        return paymentRecordMapper.selectById(paymentId);
    }

    /** 组装电子收据：未支付拦截 + 关联退费已通过则作废。 */
    private PaymentReceiptVO buildReceipt(PaymentRecord record) {
        if (record.getPayTime() == null) {
            throw new BusinessException(400, "该缴费记录未支付，不能开具电子收据");
        }
        Organization org = statisticsService.getOrganization();
        BigDecimal unitPrice = null;
        if (record.getLessonCount() != null && record.getLessonCount().signum() > 0) {
            unitPrice = record.getAmount().divide(record.getLessonCount(), 2, RoundingMode.HALF_UP);
        }
        // 作废口径：缴费已作废(status=2)，或存在已审核通过(status=2)且关联本笔缴费的退费记录（课时已扣回）
        boolean voided = Integer.valueOf(2).equals(record.getStatus())
                || refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                        .eq(RefundRecord::getPaymentRecordId, record.getId())
                        .eq(RefundRecord::getStatus, 2)) > 0;
        String payTypeText = switch (record.getPayType() == null ? 0 : record.getPayType()) {
            case 1 -> "现金";
            case 2 -> "模拟支付";
            case 3 -> "其他";
            default -> "未知";
        };
        // V23：套餐/优惠券名称（历史缴费未使用则为 null）
        String packageName = null;
        if (record.getPackageId() != null) {
            CoursePackage pkg = coursePackageMapper.selectByIdIncludeDeleted(record.getPackageId());
            if (pkg == null) {
                // 兼容历史/单测桩仅实现 selectById 的场景
                pkg = coursePackageMapper.selectById(record.getPackageId());
            }
            if (pkg != null) {
                packageName = pkg.getName() != null && !pkg.getName().isBlank()
                        ? pkg.getName() : "课时包";
            }
        }
        String promotionName = null;
        if (record.getPromotionId() != null) {
            Promotion promotion = promotionMapper.selectById(record.getPromotionId());
            promotionName = promotion != null ? promotion.getName() : null;
        }
        return PaymentReceiptVO.builder()
                .receiptNo(record.getReceiptNo())
                .paymentNo(record.getId())
                .orgName(org != null ? org.getOrgName() : null)
                .campus(org != null ? org.getCampus() : null)
                .contactPhone(org != null ? org.getContactPhone() : null)
                .address(org != null ? org.getAddress() : null)
                .studentName(nameResolver.getStudentName(record.getStudentId()))
                .courseName(nameResolver.getCourseName(record.getCourseId()))
                .payCategoryText(Integer.valueOf(2).equals(record.getPayCategory()) ? "续费" : "新报")
                .lessonCount(record.getLessonCount())
                .unitPrice(unitPrice)
                .amount(record.getAmount())
                .originalAmount(record.getOriginalAmount())
                .discountAmount(record.getDiscountAmount())
                .bonusLessons(record.getBonusLessons())
                .packageName(packageName)
                .promotionName(promotionName)
                .payTypeText(payTypeText)
                .payTime(record.getPayTime())
                .status(voided ? "INVALID" : "VALID")
                .build();
    }
}
