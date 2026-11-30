package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.dto.ApproveAndPayRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「报名审核通过 + 收款入账」复合门面。
 *
 * <p>独立 Bean 是硬约束：audit 与 createPayment 各自带 {@code @Transactional(REQUIRED)}，
 * 只有跨 Bean 调用才会加入本方法开启的事务；同类自调用不走代理，事务会失效，
 * 一旦收款失败就会留下 status=2 的半成品挂单。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentPaymentFacade {

    private final EnrollmentService enrollmentService;
    private final FinanceService financeService;
    private final EnrollmentMapper enrollmentMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final CourseMapper courseMapper;
    private final ParentNotifyService parentNotifyService;
    private final OperationLogService operationLogService;

    /**
     * 通过并收款。
     *
     * @return 缴费摘要；status 已为 3 时返回最近一笔缴费并标记 alreadyPaid=true（幂等）
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Map<String, Object> approveAndPay(Long enrollmentId, ApproveAndPayRequest request) {
        Enrollment enrollment = enrollmentMapper.selectById(enrollmentId);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;

        // 终态幂等：已缴费直接返回最近一笔，前端可据此跳转收据
        if (Integer.valueOf(3).equals(enrollment.getStatus())) {
            Map<String, Object> paid = latestPaymentResult(enrollment);
            paid.put("alreadyPaid", true);
            return paid;
        }
        if (Integer.valueOf(4).equals(enrollment.getStatus()) || Integer.valueOf(5).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "该报名已驳回或已失效，不能收款");
        }
        if (Integer.valueOf(1).equals(enrollment.getStatus())) {
            // 审计留痕：备注写清这是一步式办理，便于后续对账追溯
            enrollmentService.audit(enrollmentId, 2, operatorId, "通过并收款");
            enrollment.setStatus(2);
        } else if (!Integer.valueOf(2).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "当前报名状态不可收款");
        }

        Course course = courseMapper.selectById(enrollment.getCourseId());
        if (course == null) {
            throw new BusinessException(404, "课程不存在，无法收款");
        }

        PaymentRecord record = new PaymentRecord();
        record.setEnrollmentId(enrollmentId);
        record.setLessonCount(resolveLessonCount(request, course));
        record.setAmount(resolveAmount(request, course));
        record.setPayType(request != null && request.getPayType() != null ? request.getPayType() : 2);
        record.setPayTime(LocalDateTime.now());
        record.setOperatorId(operatorId);
        record.setOperatorRole("EDU_ADMIN");
        record.setPayCategory(1);
        String remark = request != null && request.getRemark() != null ? request.getRemark().trim() : "";
        record.setRemark(remark.isEmpty() ? "报名通过并收款" : remark);
        financeService.createPayment(record);

        // 收款成功后才清留位时间：先清后付一旦失败会让报名永不过期，变成挂单
        enrollmentMapper.update(null, new LambdaUpdateWrapper<Enrollment>()
                .eq(Enrollment::getId, enrollmentId)
                .set(Enrollment::getHoldExpireTime, null));
        enrollment.setHoldExpireTime(null);
        enrollment.setStatus(3);

        // 操作日志：失败不回滚主业务（与仓库既有做法一致）
        try {
            operationLogService.log("报名管理", "通过并收款（报名id=" + enrollmentId
                    + "，金额=" + record.getAmount() + "，缴费id=" + record.getId() + "）");
        } catch (Exception e) {
            log.warn("通过并收款操作日志写入失败，不影响业务: enrollmentId={}", enrollmentId, e);
        }

        // 通知必须在事务提交后发送，避免回滚却已打扰家长
        notifyAfterCommit(enrollment, record);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enrollmentId", enrollmentId);
        result.put("alreadyPaid", false);
        result.put("paymentId", record.getId());
        result.put("receiptNo", record.getReceiptNo());
        result.put("amount", record.getAmount());
        result.put("lessonCount", record.getLessonCount());
        result.put("payTime", record.getPayTime());
        result.put("courseName", course.getName());
        return result;
    }

    private BigDecimal resolveLessonCount(ApproveAndPayRequest request, Course course) {
        if (request != null && request.getLessonCount() != null) {
            return request.getLessonCount();
        }
        if (course.getTotalLessons() == null || course.getTotalLessons() <= 0) {
            throw new BusinessException(409, "课程课时配置异常，请先维护课程信息");
        }
        return BigDecimal.valueOf(course.getTotalLessons());
    }

    private BigDecimal resolveAmount(ApproveAndPayRequest request, Course course) {
        if (request != null && request.getAmount() != null) {
            return request.getAmount();
        }
        if (course.getPrice() == null || course.getPrice().signum() <= 0) {
            throw new BusinessException(409, "课程价格配置异常，请先维护课程信息");
        }
        return course.getPrice();
    }

    private Map<String, Object> latestPaymentResult(Enrollment enrollment) {
        PaymentRecord last = paymentRecordMapper.selectOne(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getEnrollmentId, enrollment.getId())
                .orderByDesc(PaymentRecord::getId)
                .last("LIMIT 1"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enrollmentId", enrollment.getId());
        result.put("paymentId", last != null ? last.getId() : null);
        result.put("receiptNo", last != null ? last.getReceiptNo() : null);
        result.put("amount", last != null ? last.getAmount() : null);
        result.put("lessonCount", last != null ? last.getLessonCount() : null);
        result.put("payTime", last != null ? last.getPayTime() : null);
        return result;
    }

    private void notifyAfterCommit(Enrollment enrollment, PaymentRecord payment) {
        Runnable task = () -> {
            try {
                parentNotifyService.notifyEnrollmentPaid(enrollment, payment);
            } catch (Exception e) {
                log.warn("报名通过并收款通知发送失败, enrollmentId={}", enrollment.getId(), e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
