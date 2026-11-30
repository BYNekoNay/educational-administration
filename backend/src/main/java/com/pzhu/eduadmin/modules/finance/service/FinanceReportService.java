package com.pzhu.eduadmin.modules.finance.service;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Map;

/**
 * 财务对账与续费转化（V24）。
 *
 * <p>口径：退费按 {@code refund_record.audit_time}（收付实现制）归属期间，
 * 与看板月度营收同源；历史空值回退 update_time/create_time。</p>
 */
public interface FinanceReportService {

    /** 日结/月结汇总（跨度 ≤ 31 天）。 */
    Map<String, Object> reconciliation(String mode, String date, String startDate, String endDate);

    /** 待缴费应收账龄（仅 enrollment.status=2）。 */
    Map<String, Object> receivableAging();

    /** 课时到期提醒 → 续费转化（N 天窗口）。 */
    Map<String, Object> renewalConversion(Integer days);

    /** 月度对账单流式导出（单月 ≤ 50,000 行）。 */
    void exportReconciliation(HttpServletResponse response, String month) throws IOException;
}
