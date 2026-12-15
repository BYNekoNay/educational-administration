package com.pzhu.eduadmin.common;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;

import java.util.List;
import java.util.function.Consumer;

/**
 * 统一查询条件公共件（增量审计 A6）：把散落在统计/导出/对账里的「有效缴费」「有效考勤」
 * 口径收敛到一处，避免各入口各自实现导致漏过滤或口径漂移。
 *
 * <p>用法（作为 {@code .and(...)} 的嵌套条件接入既有链式查询，SQL 与原内联写法等价）：</p>
 * <pre>
 * wrapper.eq(PaymentRecord::getStudentId, id)
 *        .and(QueryConditions.validPayment());
 * </pre>
 */
public final class QueryConditions {

    private QueryConditions() {
    }

    /**
     * 有效缴费（未作废）：{@code status=1 或历史空值}；{@code status=2} 为作废/冲正。
     *
     * <p>历史口径：原先 10+ 处内联 {@code .and(w -> w.eq(status,1).or().isNull(status))}，
     * 与个别入口的 {@code .ne(status,2)} 并存——两者仅在 status 取值域 {1,2,null} 下等价，
     * 统一后以本条件为准。</p>
     */
    public static Consumer<LambdaQueryWrapper<PaymentRecord>> validPayment() {
        return w -> w.eq(PaymentRecord::getStatus, 1).or().isNull(PaymentRecord::getStatus);
    }

    /** 同 {@link #validPayment()}，供 {@code LambdaUpdateWrapper}（作废/冲正的 CAS 条件）复用。 */
    public static Consumer<LambdaUpdateWrapper<PaymentRecord>> validPaymentForUpdate() {
        return w -> w.eq(PaymentRecord::getStatus, 1).or().isNull(PaymentRecord::getStatus);
    }

    /**
     * 有效考勤（已点名记录）：{@code status ∈ {1到课, 2迟到, 3请假, 4缺勤}}。
     *
     * <p>注意与 {@link com.pzhu.eduadmin.modules.statistics.service.AttendanceRateCalculator}
     * 的「到课/迟到(1,2)」分子口径区分：本条件是"这条考勤行有效"，不是"学员到了"。</p>
     */
    public static Consumer<LambdaQueryWrapper<Attendance>> validAttendance() {
        return w -> w.in(Attendance::getStatus, List.of(1, 2, 3, 4));
    }
}
