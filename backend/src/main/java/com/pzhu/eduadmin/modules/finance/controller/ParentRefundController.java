package com.pzhu.eduadmin.modules.finance.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/parent")
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentRefundController {

    private final FinanceService financeService;
    private final EnrollmentMapper enrollmentMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final CourseMapper courseMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentMapper studentMapper;

    /**
     * 可退费报名列表：status=3(已缴费)且无待审核退费的报名
     */
    @GetMapping("/refunds/available")
    public Result<List<Map<String, Object>>> available(@RequestParam(required = false) Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        List<Long> studentIds = resolveStudentIds(parentUserId, studentId);
        if (studentIds.isEmpty()) return Result.success(Collections.emptyList());

        // 已缴费的报名
        List<Enrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .in(Enrollment::getStudentId, studentIds)
                        .eq(Enrollment::getStatus, 3));
        if (enrollments.isEmpty()) return Result.success(Collections.emptyList());

        // 过滤已存在待审核退费的报名
        Set<Long> enrollmentIds = enrollments.stream().map(Enrollment::getId).collect(Collectors.toSet());
        Set<Long> pendingRefundIds = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>()
                        .in(RefundRecord::getEnrollmentId, enrollmentIds)
                        .eq(RefundRecord::getStatus, 1))
                .stream().map(RefundRecord::getEnrollmentId).collect(Collectors.toSet());

        List<Enrollment> available = enrollments.stream()
                .filter(e -> !pendingRefundIds.contains(e.getId()))
                .toList();
        if (available.isEmpty()) return Result.success(Collections.emptyList());

        // 批量取 student / course name
        Set<Long> sIds = available.stream().map(Enrollment::getStudentId).collect(Collectors.toSet());
        Set<Long> cIds = available.stream().map(Enrollment::getCourseId).collect(Collectors.toSet());
        Map<Long, String> studentNameMap = studentMapper.selectBatchIds(sIds).stream()
                .collect(Collectors.toMap(Student::getId,
                        s -> s.getName() == null ? "" : s.getName(), (a, b) -> a));
        // 批量取课程名：逐个 selectById 会退化为 N+1（每个课程一次查询），
        // 统一走 selectBatchIds 一次取回（与 studentNameMap 的批量口径一致）。
        Map<Long, String> courseNameMap = courseMapper.selectBatchIds(cIds).stream()
                .collect(Collectors.toMap(Course::getId,
                        c -> c.getName() == null ? "" : c.getName(), (a, b) -> a));

        // 取缴费金额和剩余课时
        // A6：原 `.ne(status, 2)` 会漏掉历史 status 为 NULL 的缴费行（SQL 中 NULL != 2 为 UNKNOWN），
        // 导致已缴金额偏小、可退金额虚高；改走公共「有效缴费」条件（status=1 或 NULL）。
        List<PaymentRecord> payments = paymentRecordMapper.selectList(
                new LambdaQueryWrapper<PaymentRecord>()
                        .in(PaymentRecord::getEnrollmentId, enrollmentIds)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment()));
        Map<Long, BigDecimal> paidMap = new HashMap<>();
        for (PaymentRecord p : payments) {
            paidMap.merge(p.getEnrollmentId(), p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO, BigDecimal::add);
        }

        List<LessonAccount> accounts = lessonAccountMapper.selectList(
                new LambdaQueryWrapper<LessonAccount>()
                        .in(LessonAccount::getStudentId, sIds)
                        .in(LessonAccount::getCourseId, cIds));
        // key = studentId_courseId
        Map<String, BigDecimal> remainMap = new HashMap<>();
        for (LessonAccount a : accounts) {
            String key = a.getStudentId() + "_" + a.getCourseId();
            remainMap.put(key, a.getRemainingLessons() != null ? a.getRemainingLessons() : BigDecimal.ZERO);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Enrollment e : available) {
            // INC-70：课时账户按 (学员, 课程) 共享，账户余额不等于本报名可退课时。
            // 这里改取按缴费批次 FIFO 还原出的本报名额度，与家长提交、财务审核同源（INC-76）。
            Map<String, Object> quota = financeService.refundQuotaOf(e.getId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enrollmentId", e.getId());
            m.put("studentId", e.getStudentId());
            m.put("studentName", studentNameMap.getOrDefault(e.getStudentId(), ""));
            m.put("courseId", e.getCourseId());
            m.put("courseName", courseNameMap.getOrDefault(e.getCourseId(), ""));
            m.put("paidAmount", quota.get("paidAmount"));
            // 本报名剩余课时（含赠送），不再展示共享账户余额
            m.put("remainingLessons", quota.get("remainingLessons"));
            m.put("remainingPurchased", quota.get("remainingPurchased"));
            m.put("remainingBonus", quota.get("remainingBonus"));
            m.put("bonusLessons", quota.get("bonusLessons"));
            m.put("unitPrice", quota.get("unitPrice"));
            // INC-86：赠送课时不折现，可退金额只覆盖购买课时
            m.put("refundableAmount", quota.get("refundableAmount"));
            m.put("accountRemaining", remainMap.getOrDefault(e.getStudentId() + "_" + e.getCourseId(), BigDecimal.ZERO));
            result.add(m);
        }
        return Result.success(result);
    }

    /**
     * 家长提交退费申请
     */
    @PostMapping("/refunds")
    public Result<RefundRecord> create(@RequestBody Map<String, Object> body) {
        Long enrollmentId = toLong(body.get("enrollmentId"));
        if (enrollmentId == null) throw new BusinessException(400, "报名ID不能为空");

        Long parentUserId = CurrentUserHolder.get().getUserId();
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) throw new BusinessException(404, "报名记录不存在");
        // INC-76：提交侧与「可退列表」使用同一准入条件（仅已缴费=3 可申请），
        // 否则会出现列表里看不到、但构造请求仍能提单的情况
        if (!Integer.valueOf(3).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "该报名当前状态不可申请退费（仅已缴费的报名可申请）");
        }

        // 验证家长-学员绑定
        Long bindingCount = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, enrollment.getStudentId()));
        if (bindingCount == 0) throw new BusinessException(403, "无权为该学员申请退费");

        // INC-70 / INC-76：退费金额与课时一律取服务端按缴费批次还原的额度，家长不可自报，
        // 也不再引用共享课时账户的余额（同一课程多次报名共用账户）
        Map<String, Object> quota = financeService.refundQuotaOf(enrollmentId);
        BigDecimal remainingLessons = toDecimal(quota.get("remainingLessons"));
        BigDecimal refundableAmount = toDecimal(quota.get("refundableAmount"));
        BigDecimal totalPaid = toDecimal(quota.get("paidAmount"));
        if (totalPaid.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(404, "未找到关联缴费记录");
        }
        if (remainingLessons.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(409, "本报名课时已全部消耗或已退完，无可退课时");
        }

        // 取最近一笔「有效」缴费记录用于关联引用（原实现未排除已作废缴费，可能把退费挂到作废单据上）
        PaymentRecord latestPayment = paymentRecordMapper.selectOne(
                new LambdaQueryWrapper<PaymentRecord>()
                        .eq(PaymentRecord::getEnrollmentId, enrollmentId)
                        .and(com.pzhu.eduadmin.common.QueryConditions.validPayment())
                        .orderByDesc(PaymentRecord::getCreateTime)
                        .last("LIMIT 1"));
        if (latestPayment == null) {
            throw new BusinessException(404, "未找到有效缴费记录，无法申请退费");
        }

        RefundRecord record = new RefundRecord();
        record.setStudentId(enrollment.getStudentId());
        record.setEnrollmentId(enrollmentId);
        record.setPaymentRecordId(latestPayment.getId());
        record.setApplicantId(parentUserId);
        record.setApplicantRole("PARENT");
        // 回退课时含本报名剩余赠送课时（随报名终止作废），但金额只按购买课时计算（INC-86）
        record.setLessonCount(remainingLessons);
        record.setAmount(refundableAmount);

        return Result.success(financeService.createRefund(record));
    }

    /**
     * 家长撤回本人待审核退费申请（status 1→4），幂等。
     */
    @PostMapping("/refunds/{id}/withdraw")
    public Result<RefundRecord> withdraw(@PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        Object reasonObj = body != null ? body.get("reason") : null;
        String reason = reasonObj != null ? reasonObj.toString().trim() : null;
        if (reason != null && reason.length() > 200) {
            throw new BusinessException(400, "撤回原因不能超过200字");
        }
        return Result.success(financeService.withdrawRefund(id, parentUserId, reason));
    }

    /**
     * 家长查看自己的退费记录
     */
    @GetMapping("/refunds")
    public Result<PageResult<Map<String, Object>>> list(PageQuery query, @RequestParam(required = false) Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        List<Long> studentIds = resolveStudentIds(parentUserId, studentId);
        if (studentIds.isEmpty()) return Result.success(PageResult.empty());

        // 查家长的退费申请
        List<RefundRecord> records = refundRecordMapper.selectList(
                new LambdaQueryWrapper<RefundRecord>()
                        .in(RefundRecord::getStudentId, studentIds)
                        .eq(RefundRecord::getApplicantId, parentUserId)
                        .eq(RefundRecord::getApplicantRole, "PARENT")
                        .orderByDesc(RefundRecord::getCreateTime));

        // 手动分页
        int pageNum = (int) Math.max(1, query.getPageNum());
        int pageSize = (int) Math.min(100, Math.max(1, query.getPageSize()));
        int total = records.size();
        // 用 long 计算偏移并下限取 0，防止超大 pageNum 使 (pageNum-1)*pageSize int 溢出为负，
        // 导致 subList(负数, ...) 抛 IndexOutOfBoundsException(500)
        int from = (int) Math.min(Math.max(0L, (long) (pageNum - 1) * pageSize), total);
        int to = Math.min(from + pageSize, total);
        List<RefundRecord> page = from < total ? records.subList(from, to) : Collections.emptyList();

        // 无记录时直接返回空分页，避免 selectBatchIds(emptySet) 报 `IN ( )` 语法错
        if (page.isEmpty()) {
            return Result.success(PageResult.empty());
        }

        // 填充名称
        Set<Long> sIds = page.stream().map(RefundRecord::getStudentId).collect(Collectors.toSet());
        Set<Long> eIds = page.stream().map(RefundRecord::getEnrollmentId).collect(Collectors.toSet());
        Map<Long, String> studentNameMap = studentMapper.selectBatchIds(sIds).stream()
                .collect(Collectors.toMap(Student::getId, s -> s.getName() == null ? "" : s.getName(), (a, b) -> a));

        List<Enrollment> enrollments = enrollmentMapper.selectBatchIds(eIds);
        Map<Long, Enrollment> enrollmentMap = enrollments.stream()
                .collect(Collectors.toMap(Enrollment::getId, e -> e));

        // 同上：批量取课程名，避免每门课一次 selectById 的 N+1
        Set<Long> courseIds = enrollments.stream().map(Enrollment::getCourseId).collect(Collectors.toSet());
        Map<Long, String> courseNameMap = courseMapper.selectBatchIds(courseIds).stream()
                .collect(Collectors.toMap(Course::getId,
                        c -> c.getName() == null ? "" : c.getName(), (a, b) -> a));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (RefundRecord r : page) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("studentId", r.getStudentId());
            m.put("studentName", studentNameMap.getOrDefault(r.getStudentId(), ""));
            m.put("enrollmentId", r.getEnrollmentId());
            m.put("amount", r.getAmount());
            m.put("lessonCount", r.getLessonCount());
            m.put("status", r.getStatus());
            m.put("auditRemark", r.getAuditRemark());
            m.put("auditTime", r.getAuditTime());
            m.put("createTime", r.getCreateTime());
            Enrollment enr = enrollmentMap.get(r.getEnrollmentId());
            if (enr != null) {
                m.put("courseName", courseNameMap.getOrDefault(enr.getCourseId(), ""));
            }
            rows.add(m);
        }
        return Result.success(PageResult.of(total, rows));
    }

    // ====== helpers ======

    private List<Long> resolveStudentIds(Long parentUserId, Long studentId) {
        if (studentId != null) {
            Long bindingCount = parentStudentMapper.selectCount(
                    new LambdaQueryWrapper<ParentStudent>()
                            .eq(ParentStudent::getParentUserId, parentUserId)
                            .eq(ParentStudent::getStudentId, studentId));
            return bindingCount > 0 ? List.of(studentId) : Collections.emptyList();
        }
        return parentStudentMapper.selectList(
                new LambdaQueryWrapper<ParentStudent>().eq(ParentStudent::getParentUserId, parentUserId))
                .stream().map(ParentStudent::getStudentId).toList();
    }

    private Long toLong(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        try { return Long.valueOf(v.toString()); } catch (NumberFormatException e) { return null; }
    }

    /** 额度试算返回的是 Map，取数时统一兜底为 0，避免 null 参与后续比较 */
    private BigDecimal toDecimal(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try { return new BigDecimal(v.toString()); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }
}
