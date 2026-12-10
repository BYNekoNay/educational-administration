package com.pzhu.eduadmin.modules.notification.service;

/**
 * 通知文案模板（P2：文案模板化）。
 *
 * <p>统一放置站内/外发通知的文案，使用 {@link String#format(String, Object...)} 占位符，
 * 便于后续接入多语言或运营配置，避免文案散落在各业务服务中。</p>
 */
public final class NotificationTemplates {

    private NotificationTemplates() {
    }

    /** 上课提醒：日期, 开始时间 */
    public static final String CLASS_REMINDER = "%s %s 即将上课";

    /** 课时到期提醒：剩余课时, 有效期片段 */
    public static final String LESSON_EXPIRY = "剩余课时 %s%s";

    /** 低课时提醒：剩余课时, 阈值 */
    public static final String LOW_BALANCE = "学员剩余课时 %s，已低于/达到预警阈值 %s，请及时续费以免影响上课。";

    /** 课时欠费提醒：应扣, 实扣, 欠费 */
    public static final String LESSON_ARREAR = "本次课应扣 %s 课时，实际扣减 %s 课时，欠费 %s 课时，请尽快续费。";

    /** 结课考勤待补录：课次日期, 未考勤学员 */
    public static final String ATTENDANCE_PENDING = "%s 的课次已结课，但以下学员考勤未录入：%s，请及时补录。";

    /** 欠费核销完成：核销课时 */
    public static final String ARREAR_SETTLED = "本次缴费已自动核销历史欠费 %s 课时，剩余可用课时 %s。";

    public static String format(String template, Object... args) {
        return String.format(template, args);
    }
}
