package com.pzhu.eduadmin.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 「不得落在过去」时间校验公共件（增量审计 A1，消化 INC-27/35/36/51/60）。
 *
 * <p>统一排课新增、批量排课、模板生成、智能排课、快速调课、调课审批、
 * 补课目标、教室预约的时间口径，避免各入口各自实现导致漏拦：</p>
 * <ul>
 *   <li>{@link #assertNotPastDate}：日期粒度——只拦「早于今天」的日期，
 *       允许补录当天已上完的课次（考勤允许对过去课次提交，排课需保留补录能力）。</li>
 *   <li>{@link #assertNotPastStart}：时刻粒度——除日期外，还拦「今天但开始时刻已过」，
 *       用于调课目标 / 补课目标这类「把课挪到过去」的场景。</li>
 *   <li>{@link #assertNotPastDateTime}：完整时刻粒度（预约开始时间、调课期望时间）。</li>
 * </ul>
 *
 * <p>全部为 400 业务异常；label 由调用方给出（如「上课日期」「目标日期」），
 * 错误文案 = label + 固定后缀，调用方与既有测试断言保持兼容。</p>
 */
public final class TimeRules {

    private TimeRules() {
    }

    /** 日期粒度：date 不能早于今天（null 视为“未传”，由调用方自行做非空校验）。 */
    public static void assertNotPastDate(LocalDate date, String label) {
        if (date == null) {
            return;
        }
        if (date.isBefore(LocalDate.now())) {
            throw new BusinessException(400, label + "不能早于今天");
        }
    }

    /**
     * 时刻粒度：date 不能早于今天；date 为今天时 startTime 必须尚未开始
     * （startTime 为 null 时不追加时刻判断，由调用方做非空校验）。
     */
    public static void assertNotPastStart(LocalDate date, LocalTime startTime, String label) {
        if (date == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        if (date.isBefore(today)) {
            throw new BusinessException(400, label + "不能早于今天");
        }
        if (date.equals(today) && startTime != null && !startTime.isAfter(LocalTime.now())) {
            throw new BusinessException(400, label + "的开始时间已过，不能安排在过去");
        }
    }

    /** 完整时刻粒度：moment 不能早于当前时刻（null 视为“未传”，跳过）。 */
    public static void assertNotPastDateTime(LocalDateTime moment, String label) {
        if (moment == null) {
            return;
        }
        if (moment.isBefore(LocalDateTime.now())) {
            throw new BusinessException(400, label + "不能早于当前时间");
        }
    }
}
