package com.pzhu.eduadmin.modules.finance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.finance.dto.LessonAccountAdjustRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalResult;
import com.pzhu.eduadmin.modules.finance.dto.PaymentReceiptVO;
import com.pzhu.eduadmin.modules.finance.entity.*;

import java.math.BigDecimal;
import java.util.List;

public interface FinanceService {

    // 收费
    Page<PaymentRecord> pagePaymentRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword);

    /**
     * 收费分页（P2）：支持日期区间（按 payTime，边界含首尾）与支付方式筛选。
     */
    Page<PaymentRecord> pagePaymentRecords(int pageNum, int pageSize, String sortField, String sortOrder,
                                           String keyword, String startDate, String endDate, Integer payType);

    /** 家长端收费分页：按学员 ID 集合过滤（空集合返回空页） */
    Page<PaymentRecord> pagePaymentsByStudentIds(List<Long> studentIds, int pageNum, int pageSize);

    PaymentRecord createPayment(PaymentRecord record);

    /**
     * 收费作废/冲正：校验无有效退费、回冲已加课时、释放报名关联，并写审计日志。
     * 已作废记录重复调用按幂等返回。
     */
    PaymentRecord voidPayment(Long id, Long operatorId, String reason);

    /**
     * INC-61：作废时若该报名将因此没有任何有效缴费（会连带退班），
     * 必须 confirmWithdraw=true 才执行；否则抛 409 让前端二次确认。
     */
    PaymentRecord voidPayment(Long id, Long operatorId, String reason, boolean confirmWithdraw);

    /** 家长撤回本人待审核退费申请（status 1→4），幂等。 */
    RefundRecord withdrawRefund(Long id, Long parentUserId, String reason);

    // 退费
    Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword);

    /** 带 status 精确筛选的重载（status 为 null 时不过滤；1=待审核 2=已通过 3=已驳回） */
    Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder, String keyword, Integer status);

    /** 退费分页（P2）：在 status 基础上增加申请时间区间（按 createTime，边界含首尾） */
    Page<RefundRecord> pageRefundRecords(int pageNum, int pageSize, String sortField, String sortOrder,
                                          String keyword, Integer status, String startDate, String endDate);

    /** 根据学员ID列表查询缴费记录（家长端） */
    List<PaymentRecord> getPaymentsByStudentIds(List<Long> studentIds);

    RefundRecord createRefund(RefundRecord record);

    /**
     * INC-70 / INC-76 / INC-86：按「缴费批次 + FIFO 归属」试算某个报名自身的退费额度。
     * 家长端可退列表、家长端提交、管理端审核三处必须共用本出口，避免口径再次分叉。
     * 返回字段含购买/赠送课时、已消耗、剩余、购买课时单价与可退现金额（赠送课时不折现）。
     */
    java.util.Map<String, Object> refundQuotaOf(Long enrollmentId);

    RefundRecord auditRefund(Long id, Integer status, Long auditorId, BigDecimal refundAmount);

    /**
     * 带审核备注的重载（V14 新增）。旧签名保留给既有调用与测试，内部转调本方法。
     */
    RefundRecord auditRefund(Long id, Integer status, Long auditorId, BigDecimal refundAmount, String remark);

    /** 退费状态分布：待审 / 通过 / 驳回 计数 + 通过金额合计 */
    java.util.Map<String, Object> refundStats();

    // 课时账户
    Page<LessonAccount> pageLessonAccounts(int pageNum, int pageSize, String sortField, String sortOrder, String keyword);

    /** 按 studentId 过滤的分页查询（studentId 为 null 时不过滤） */
    Page<LessonAccount> pageLessonAccounts(int pageNum, int pageSize, String sortField, String sortOrder, String keyword, Long studentId);

    /** 按 学员+课程 定位课时账户（收费页「调整课时」入口用），不存在返回 null */
    LessonAccount getAccountByStudentAndCourse(Long studentId, Long courseId);

    LessonAccount getLessonAccountById(Long id);

    List<LessonAccount> getByStudentId(Long studentId);

    /**
     * 家长端：学员历史欠费汇总（未核销的考勤 arrear_lessons 合计，折合金额）。
     */
    java.util.Map<String, Object> getStudentArrears(Long studentId);

    /**
     * 人工调整课时（补课/扣课）。
     *
     * <p>区别于考勤扣减：扣减超过剩余课时时直接拒绝（不做截断到 0），
     * 避免把输入错误静默变成真实账目变化。</p>
     *
     * @param accountId lesson_account 主键
     * @param request   方向、数量、原因、幂等键
     * @return 新写入的课时流水
     */
    LessonFlow adjustLessons(Long accountId, LessonAccountAdjustRequest request);

    // 课时流水
    Page<LessonFlow> pageLessonFlows(int pageNum, int pageSize, String sortField, String sortOrder, String keyword);

    List<LessonFlow> getFlowsByStudentId(Long studentId, int limit);

    /** 家长端课时流水分页 */
    Page<LessonFlow> pageFlowsByStudentId(Long studentId, int pageNum, int pageSize);

    // ==================== 家长一键续费 + 电子收据（V17） ====================

    /**
     * 家长一键续费：绑定归属校验 + 后端按课程单价精确计价（严禁信任前端金额）；
     * 同事务内复用 createPayment 入账（缴费记录含 receipt_no → 课时账户增加 → 课时流水 → 班级座位）。
     * 返回 paymentId/receiptNo/金额/续费后剩余课时；通知由调用方在事务提交后发送。
     */
    ParentRenewalResult parentRenewal(Long parentUserId, ParentRenewalRequest request);

    /** 电子收据（管理后台，SUPER_ADMIN/FINANCE）：未支付记录不开具 */
    PaymentReceiptVO getPaymentReceipt(Long paymentId);

    /** 电子收据（家长端）：缴费记录学员须与该家长绑定；未支付记录不开具 */
    PaymentReceiptVO getParentPaymentReceipt(Long parentUserId, Long paymentId);

    /** 按 ID 查询缴费记录（通知等内部场景）；不存在返回 null */
    PaymentRecord getPaymentRecord(Long paymentId);
}
