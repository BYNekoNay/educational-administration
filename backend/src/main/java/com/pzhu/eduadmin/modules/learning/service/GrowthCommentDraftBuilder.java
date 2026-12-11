package com.pzhu.eduadmin.modules.learning.service;

import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentDraftVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 成长报告总评初稿生成（纯计算、无 Spring 依赖）。
 *
 * <p>按六个维度匹配模板句并填入统计变量：出勤（含实消课时）、作业提交、作业评分、
 * 作业趋势、考级证书、成长标签。每个命中维度同时返回规则说明，教师可核对后修改。</p>
 */
public final class GrowthCommentDraftBuilder {

    /** 作业趋势判定阈值：首尾相差 ≥5 分视为进步/下滑 */
    private static final double TREND_THRESHOLD = 5.0;

    private GrowthCommentDraftBuilder() {
    }

    public static GrowthReportCommentDraftVO build(Map<String, Object> stats) {
        List<GrowthReportCommentDraftVO.Rule> rules = new ArrayList<>();
        Map<String, Object> attendance = map(stats.get("attendance"));
        long attendanceTotal = longValue(attendance.get("total"));
        double attendanceRate = number(attendance.get("rate"));
        double consumed = number(stats.get("lessonConsumed"));
        if (attendanceTotal > 0) {
            String sentence;
            String rule;
            if (attendanceRate >= 0.9) {
                rule = "attendance.rate>=0.9";
                sentence = "本阶段出勤率" + percent(attendanceRate) + "，到课稳定，学习节奏保持良好。";
            } else if (attendanceRate < 0.7) {
                rule = "attendance.rate<0.7";
                sentence = "本阶段出勤率" + percent(attendanceRate) + "，缺课较多，建议家长协助安排固定上课时间，避免影响学习进度。";
            } else {
                rule = "0.7<=attendance.rate<0.9";
                sentence = "本阶段出勤率" + percent(attendanceRate) + "，整体到课情况尚可，建议继续保持稳定出勤。";
            }
            if (consumed > 0) {
                sentence = sentence.replace("。", "（实消课时" + trimNumber(consumed) + "节）。");
            }
            rules.add(new GrowthReportCommentDraftVO.Rule("attendance", rule, sentence));
        }

        Map<String, Object> homework = map(stats.get("homework"));
        long homeworkTotal = longValue(homework.get("total"));
        long submitted = longValue(homework.get("submitted"));
        if (homeworkTotal > 0) {
            double submitRate = (double) submitted / homeworkTotal;
            String sentence;
            String rule;
            if (submitRate >= 0.9) {
                rule = "homework.submitRate>=0.9";
                sentence = "作业提交率" + percent(submitRate) + "，学习任务完成及时。";
            } else if (submitRate < 0.6) {
                rule = "homework.submitRate<0.6";
                sentence = "作业提交率" + percent(submitRate) + "，部分作业未按时完成，建议加强课后督促。";
            } else {
                rule = "0.6<=homework.submitRate<0.9";
                sentence = "作业提交率" + percent(submitRate) + "，大部分作业能按时完成。";
            }
            rules.add(new GrowthReportCommentDraftVO.Rule("homeworkSubmit", rule, sentence));
        }

        long numericCount = longValue(homework.get("numericCount"));
        long gradeCount = longValue(homework.get("gradeCount"));
        Double avgScore = null;
        String scoreSource = null;
        if (numericCount > 0) {
            avgScore = number(homework.get("numericAvg"));
            scoreSource = "数字评分";
        } else if (gradeCount > 0) {
            avgScore = number(homework.get("gradeAvg"));
            scoreSource = "等级折算";
        }
        if (avgScore != null && avgScore > 0) {
            String sentence;
            String rule;
            if (avgScore >= 85) {
                rule = "homework.avg>=85";
                sentence = "作业" + scoreSource + "平均" + trimNumber(avgScore) + "分，完成质量较高。";
            } else if (avgScore < 70) {
                rule = "homework.avg<70";
                sentence = "作业" + scoreSource + "平均" + trimNumber(avgScore) + "分，仍有提升空间，建议针对薄弱环节加强练习。";
            } else {
                rule = "70<=homework.avg<85";
                sentence = "作业" + scoreSource + "平均" + trimNumber(avgScore) + "分，完成质量平稳。";
            }
            rules.add(new GrowthReportCommentDraftVO.Rule("homeworkScore", rule, sentence));
        }

        List<Map<String, Object>> trend = mapList(homework.get("trend"));
        if (trend.size() >= 2) {
            double first = number(trend.get(0).get("score"));
            double last = number(trend.get(trend.size() - 1).get("score"));
            double diff = last - first;
            String sentence;
            String rule;
            if (diff >= TREND_THRESHOLD) {
                rule = "homework.trendDelta>=" + trimNumber(TREND_THRESHOLD);
                sentence = "作业成绩呈上升趋势（从" + trimNumber(first) + "分提升至"
                        + trimNumber(last) + "分），进步明显。";
            } else if (diff <= -TREND_THRESHOLD) {
                rule = "homework.trendDelta<=" + trimNumber(-TREND_THRESHOLD);
                sentence = "作业成绩有所下滑（从" + trimNumber(first) + "分降至"
                        + trimNumber(last) + "分），需关注近期学习状态。";
            } else {
                rule = "|homework.trendDelta|<" + trimNumber(TREND_THRESHOLD);
                sentence = "作业成绩整体平稳（" + trimNumber(first) + "分至" + trimNumber(last) + "分）。";
            }
            rules.add(new GrowthReportCommentDraftVO.Rule("homeworkTrend", rule, sentence));
        }

        long certificateCount = longValue(stats.get("certificateCount"));
        if (certificateCount > 0) {
            rules.add(new GrowthReportCommentDraftVO.Rule("certificate", "certificateCount>0",
                    "本阶段获得" + certificateCount + "项考级证书，阶段性成果值得肯定。"));
        }

        List<String> tags = stringList(stats.get("growthTags"));
        if (!tags.isEmpty()) {
            rules.add(new GrowthReportCommentDraftVO.Rule("growthTags", "growthTags非空",
                    "成长亮点：" + String.join("、", tags) + "。"));
        }

        GrowthReportCommentDraftVO vo = new GrowthReportCommentDraftVO();
        vo.setRules(rules);
        if (rules.isEmpty()) {
            vo.setDraft("本阶段暂无足够统计样本，建议结合课堂观察补充评价。");
            return vo;
        }
        StringBuilder draft = new StringBuilder();
        rules.forEach(rule -> draft.append(rule.getSentence()));
        if (attendanceTotal > 0 && attendanceRate < 0.7) {
            draft.append("下阶段建议优先恢复出勤节奏，并与家长保持沟通。");
        } else if (avgScore != null && avgScore < 70) {
            draft.append("下阶段建议加强课后练习与针对性辅导。");
        } else {
            draft.append("下阶段请继续保持练习频率，稳步提升。");
        }
        vo.setDraft(draft.toString());
        return vo;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : (List<Object>) value) {
            if (item instanceof Map) {
                result.add((Map<String, Object>) item);
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Object value) {
        if (!(value instanceof List)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : (List<Object>) value) {
            if (item != null && !String.valueOf(item).isBlank()) {
                result.add(String.valueOf(item));
            }
        }
        return result;
    }

    private static double number(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static long longValue(Object value) {
        return (long) number(value);
    }

    private static String percent(double rate) {
        double pct = Math.round(rate * 1000.0) / 10.0;
        return trimNumber(pct) + "%";
    }

    private static String trimNumber(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(Math.round(value * 10.0) / 10.0);
    }
}
