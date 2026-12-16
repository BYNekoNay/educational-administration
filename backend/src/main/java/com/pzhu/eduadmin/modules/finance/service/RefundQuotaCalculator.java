package com.pzhu.eduadmin.modules.finance.service;

import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 退费额度计算器（INC-70 / INC-86 的统一口径来源）。
 *
 * <p>背景：课时账户 {@code lesson_account} 按 (student_id, course_id) 唯一，
 * 同一学员同一课程的多次报名共用一个余额；而 {@code lesson_flow} 没有 enrollment_id，
 * 因此「账户剩余课时」并不能直接等价于「本报名可退课时」。旧实现用
 * {@code min(账户剩余, 本报名累计购买)} 作上限，在本报名课时已上完、
 * 而同一课程另一报名仍有剩余时，会把另一报名购买的课时扣掉并折现退给本报名。
 *
 * <p>本类改用「缴费批次 + FIFO 归属」求解，不依赖任何新增列：
 * <ol>
 *   <li>每一笔有效缴费视为一个批次，拆成购买课时（{@code lesson_count - bonus_lessons}）
 *       与赠送课时（{@code bonus_lessons}）两部分；</li>
 *   <li>该报名已退过的课时按 FIFO 先从批次中扣掉（退费同时扣减了账户 total 与 remaining，
 *       不扣会造成二次消耗）；</li>
 *   <li>账户级真实消耗 = 账户 total - remaining，按缴费时间 FIFO 归属到各批次；
 *       <b>先冲抵购买课时、再冲抵赠送课时</b>——与机构「赠送课时后消耗、且不退现」的口径一致；</li>
 *   <li>可退现金额只按<b>剩余购买课时 × 该报名购买课时单价</b>计算，赠送课时一律不折现。</li>
 * </ol>
 *
 * <p>无状态纯函数，不注入任何 Mapper，便于单测与在多处（家长端试算、管理端提交、审核端复核）
 * 复用同一份逻辑，避免三处算法再次分叉。
 */
public final class RefundQuotaCalculator {

    private RefundQuotaCalculator() {
    }

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    /** 单个报名的退费额度分解结果。所有课时均为「非负」。 */
    public static final class Quota {
        /** 本报名累计购买课时（不含赠送）。 */
        public BigDecimal purchasedLessons = ZERO;
        /** 本报名累计赠送课时。 */
        public BigDecimal bonusLessons = ZERO;
        /** 本报名累计有效缴费金额。 */
        public BigDecimal paidAmount = ZERO;
        /** 本报名已退金额。 */
        public BigDecimal refundedAmount = ZERO;
        /** 本报名已退课时。 */
        public BigDecimal refundedLessons = ZERO;
        /** 已归属到本报名购买课时上的实际消耗。 */
        public BigDecimal consumedPurchased = ZERO;
        /** 已归属到本报名赠送课时上的实际消耗。 */
        public BigDecimal consumedBonus = ZERO;
        /** 剩余购买课时（可折现部分）。 */
        public BigDecimal remainingPurchased = ZERO;
        /** 剩余赠送课时（不可折现）。 */
        public BigDecimal remainingBonus = ZERO;
        /** 本报名在账户中实际剩余的课时总数，审核通过时应从账户扣减该数值。 */
        public BigDecimal remainingLessons = ZERO;
        /** 购买课时单价（4 位小数），= 累计缴费 / 累计购买课时。 */
        public BigDecimal unitPrice = ZERO;
        /** 可退现金额（2 位小数），已按净缴费额封顶。 */
        public BigDecimal refundableAmount = ZERO;
        /** 课时账户累计课时（跨报名），供历史数据兜底使用；无账户时为 null。 */
        public BigDecimal accountTotal;
        /** 课时账户剩余课时（跨报名），供历史数据兜底使用；无账户时为 null。 */
        public BigDecimal accountRemaining;
        /**
         * 历史数据缺 lesson_count 快照时为 true：此时无法按报名归属课时，
         * 调用方需回退到账户余额口径，不能按 0 额度直接拒绝旧单据。
         */
        public boolean legacyData = false;
    }

    /** 缴费批次：一笔缴费拆分出的购买/赠送课时余额。 */
    private static final class Batch {
        Long enrollmentId;
        LocalDateTime orderTime;
        long orderId;
        BigDecimal purchased;
        BigDecimal bonus;
    }

    /**
     * 计算某学员某课程下全部报名的退费额度。
     *
     * @param payments        该 (student, course) 下的全部<b>有效</b>缴费（已排除作废与逻辑删除），
     *                        顺序任意，内部按缴费时间重排
     * @param accountTotal    课时账户累计课时（{@code lesson_account.total_lessons}），可为 null
     * @param accountRemaining课时账户剩余课时（{@code lesson_account.remaining_lessons}），可为 null
     * @param refundedAmount  各报名已退金额（报名ID -> 金额），可为 null
     * @param refundedLessons 各报名已退课时（报名ID -> 课时），可为 null
     * @return 报名ID -> 额度；入参无缴费时返回空 Map
     */
    public static Map<Long, Quota> compute(List<PaymentRecord> payments,
                                           BigDecimal accountTotal,
                                           BigDecimal accountRemaining,
                                           Map<Long, BigDecimal> refundedAmount,
                                           Map<Long, BigDecimal> refundedLessons) {
        Map<Long, Quota> result = new LinkedHashMap<>();
        if (payments == null || payments.isEmpty()) {
            return result;
        }

        // 1. 建批次，并按报名聚合累计值
        List<Batch> batches = new ArrayList<>();
        for (PaymentRecord p : payments) {
            if (p == null || p.getEnrollmentId() == null) {
                continue;
            }
            Quota q = result.computeIfAbsent(p.getEnrollmentId(), k -> new Quota());
            BigDecimal granted = nvl(p.getLessonCount());
            if (granted.compareTo(ZERO) <= 0) {
                // 老数据可能没写 lesson_count：标记 legacy，交给调用方兜底
                q.legacyData = true;
            }
            BigDecimal bonus = clamp(nvl(p.getBonusLessons()), ZERO, granted);
            BigDecimal purchased = granted.subtract(bonus).max(ZERO);

            q.purchasedLessons = q.purchasedLessons.add(purchased);
            q.bonusLessons = q.bonusLessons.add(bonus);
            q.paidAmount = q.paidAmount.add(nvl(p.getAmount()));

            Batch b = new Batch();
            b.enrollmentId = p.getEnrollmentId();
            b.orderTime = p.getPayTime() != null ? p.getPayTime() : p.getCreateTime();
            b.orderId = p.getId() == null ? 0L : p.getId();
            b.purchased = purchased;
            b.bonus = bonus;
            batches.add(b);
        }
        if (batches.isEmpty()) {
            return result;
        }

        // 1.5 先按缴费时间 FIFO 排序，再扣减历史已退课时，避免按查询顺序错扣批次
        batches.sort(Comparator.comparing((Batch b) -> b.orderTime == null
                        ? LocalDateTime.of(1970, 1, 1, 0, 0)
                        : b.orderTime)
                .thenComparingLong(b -> b.orderId));

        // 2. 已退课时按 FIFO 从批次中扣掉（先扣所有批次的正课，再扣所有批次的赠课，与消耗口径一致）
        for (Map.Entry<Long, Quota> en : result.entrySet()) {
            BigDecimal refunded = nvl(mapGet(refundedLessons, en.getKey()));
            en.getValue().refundedLessons = refunded.max(ZERO);
            en.getValue().refundedAmount = nvl(mapGet(refundedAmount, en.getKey())).max(ZERO);
            BigDecimal left = refunded;
            if (left.compareTo(ZERO) <= 0) {
                continue;
            }
            for (Batch b : batches) {
                if (left.compareTo(ZERO) <= 0) break;
                if (!b.enrollmentId.equals(en.getKey())) continue;
                BigDecimal take = b.purchased.min(left);
                b.purchased = b.purchased.subtract(take);
                left = left.subtract(take);
            }
            for (Batch b : batches) {
                if (left.compareTo(ZERO) <= 0) break;
                if (!b.enrollmentId.equals(en.getKey())) continue;
                BigDecimal takeBonus = b.bonus.min(left);
                b.bonus = b.bonus.subtract(takeBonus);
                left = left.subtract(takeBonus);
            }
        }

        // 3. 账户级真实消耗：total - remaining（退费已同步扣减两者，故此处只剩上课与人工调整消耗）
        BigDecimal base = ZERO;
        for (Batch b : batches) {
            base = base.add(b.purchased).add(b.bonus);
        }
        BigDecimal consumedAll = (accountTotal == null || accountRemaining == null)
                ? ZERO
                : accountTotal.subtract(accountRemaining).max(ZERO);
        // 人工调整（充值/扣减）会让账户口径与缴费批次口径不完全一致，取交集防止超扣
        consumedAll = consumedAll.min(base);

        // 4. FIFO 分配消耗：先吃全部报名的购买课时，再吃赠送课时（同一轮内按缴费时间排序）
        batches.sort(Comparator.comparing((Batch b) -> b.orderTime == null
                        ? LocalDateTime.of(1970, 1, 1, 0, 0)
                        : b.orderTime)
                .thenComparingLong(b -> b.orderId));

        BigDecimal left = consumedAll;
        for (Batch b : batches) {
            if (left.compareTo(ZERO) <= 0) {
                break;
            }
            BigDecimal take = b.purchased.min(left);
            b.purchased = b.purchased.subtract(take);
            left = left.subtract(take);
            result.get(b.enrollmentId).consumedPurchased =
                    result.get(b.enrollmentId).consumedPurchased.add(take);
        }
        for (Batch b : batches) {
            if (left.compareTo(ZERO) <= 0) {
                break;
            }
            BigDecimal take = b.bonus.min(left);
            b.bonus = b.bonus.subtract(take);
            left = left.subtract(take);
            result.get(b.enrollmentId).consumedBonus =
                    result.get(b.enrollmentId).consumedBonus.add(take);
        }

        // 5. 汇总每个报名的剩余额度与可退金额（赠送课时不折现）
        //    批次余额已同时剔除「已退课时」与「已消耗课时」，直接汇总即为该报名的真实剩余，
        //    不会出现「用同一课程其他报名的课时来退本报名」的侵占
        for (Map.Entry<Long, Quota> en : result.entrySet()) {
            Quota q = en.getValue();
            BigDecimal remainPurchasedFromBatches = ZERO;
            BigDecimal remainBonusFromBatches = ZERO;
            for (Batch b : batches) {
                if (en.getKey().equals(b.enrollmentId)) {
                    remainPurchasedFromBatches = remainPurchasedFromBatches.add(b.purchased);
                    remainBonusFromBatches = remainBonusFromBatches.add(b.bonus);
                }
            }
            q.remainingPurchased = remainPurchasedFromBatches.max(ZERO);
            q.remainingBonus = remainBonusFromBatches.max(ZERO);
            q.remainingLessons = q.remainingPurchased.add(q.remainingBonus);

            if (q.purchasedLessons.compareTo(ZERO) > 0) {
                q.unitPrice = q.paidAmount.divide(q.purchasedLessons, 4, RoundingMode.HALF_UP);
            }
            // 可退现 = 剩余购买课时 × 购买课时单价，并按净缴费额封顶（防止已退金额被重复退）
            BigDecimal gross = q.remainingPurchased.multiply(q.unitPrice)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal paidNet = q.paidAmount.subtract(q.refundedAmount).max(ZERO);
            q.refundableAmount = gross.min(paidNet);

            // 有 lesson_count 快照即按新口径判定；完全无快照才回退给调用方兜底
            q.legacyData = q.purchasedLessons.compareTo(ZERO) <= 0
                    && q.bonusLessons.compareTo(ZERO) <= 0;
        }
        return result;
    }

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? ZERO : v;
    }

    private static BigDecimal clamp(BigDecimal v, BigDecimal min, BigDecimal max) {
        if (v == null) {
            return ZERO;
        }
        if (v.compareTo(min) < 0) {
            return min;
        }
        return v.compareTo(max) > 0 ? max : v;
    }

    private static BigDecimal mapGet(Map<Long, BigDecimal> map, Long key) {
        if (map == null || key == null) {
            return ZERO;
        }
        return map.getOrDefault(key, ZERO);
    }
}
