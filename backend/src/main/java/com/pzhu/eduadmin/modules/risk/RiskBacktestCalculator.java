package com.pzhu.eduadmin.modules.risk;

import com.pzhu.eduadmin.modules.risk.dto.RiskBacktestItemVO;
import com.pzhu.eduadmin.modules.risk.dto.RiskBacktestVO;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 流失评分回测指标计算（纯计算、无 Spring 依赖）。
 *
 * <p>把退班样本与在班对照样本按风险分降序排列：
 * <ul>
 *   <li>高风险命中率 = 高风险中退班样本数 / 高风险样本数；</li>
 *   <li>前 20% 召回率 = 风险分前 20% 样本中退班样本数 / 退班样本总数；</li>
 *   <li>高风险覆盖率 = 高风险中退班样本数 / 退班样本总数。</li>
 * </ul>
 * 指标均按百分比保留 1 位小数。样本不足时仍给出可用指标，但 sufficient=false 并在 message 中说明。</p>
 */
public final class RiskBacktestCalculator {

    public static final int DEFAULT_MIN_CHURN_SAMPLE = 20;

    private RiskBacktestCalculator() {
    }

    /** 单个回测样本：基准日重算后的五因子结果与展示信息。 */
    @Data
    @Builder
    public static class Sample {
        private Long studentId;
        private String studentName;
        private Long classId;
        private String className;
        private LocalDate referenceDate;
        private boolean churned;
        private Integer riskScore;
        private String riskLevel;
        private Integer f1;
        private Integer f2;
        private Integer f3;
        private Integer f4;
        private Integer f5;
        private LocalDate lastAttendDate;
        private Integer scheduledCount;
        private Integer absentCount;
        private BigDecimal remainingLessons;
        private LocalDate expireDate;
    }

    public static RiskBacktestVO evaluate(List<Sample> samples, int minChurnSample) {
        RiskBacktestVO vo = new RiskBacktestVO();
        vo.setMinChurnSampleSize(minChurnSample);
        vo.setMethodology("退班样本取退班日前 30 天数据、在班样本取今天数据，按现有五因子公式重算；"
                + "F1/F4 基准日随样本日期调整，公式阈值未改动。课时余量/到期使用账户当前快照。");
        if (samples == null || samples.isEmpty()) {
            vo.setSufficient(false);
            vo.setMessage("暂无可回测样本（无历史退班学员与在班学员数据）");
            return vo;
        }

        List<Sample> sorted = new ArrayList<>(samples);
        sorted.sort(Comparator
                .comparing((Sample s) -> s.getRiskScore() == null ? 0 : s.getRiskScore())
                .reversed()
                .thenComparing(s -> s.getStudentId() == null ? Long.MAX_VALUE : s.getStudentId()));

        int churnSize = 0;
        int activeSize = 0;
        LocalDate minDate = null;
        LocalDate maxDate = null;
        int highRiskCount = 0;
        int highRiskChurnCount = 0;
        List<RiskBacktestItemVO> items = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            Sample s = sorted.get(i);
            int score = s.getRiskScore() == null ? 0 : s.getRiskScore();
            boolean high = RiskScoreResult.LEVEL_HIGH.equals(s.getRiskLevel());
            if (s.isChurned()) {
                churnSize++;
                if (s.getReferenceDate() != null) {
                    minDate = minDate == null || s.getReferenceDate().isBefore(minDate)
                            ? s.getReferenceDate() : minDate;
                    maxDate = maxDate == null || s.getReferenceDate().isAfter(maxDate)
                            ? s.getReferenceDate() : maxDate;
                }
            } else {
                activeSize++;
            }
            if (high) {
                highRiskCount++;
                if (s.isChurned()) {
                    highRiskChurnCount++;
                }
            }
            items.add(toItem(i + 1, s));
        }

        int top20Count = (int) Math.ceil(sorted.size() * 0.2);
        int top20ChurnCount = 0;
        for (int i = 0; i < top20Count; i++) {
            if (sorted.get(i).isChurned()) {
                top20ChurnCount++;
            }
        }

        vo.setChurnSampleSize(churnSize);
        vo.setActiveSampleSize(activeSize);
        vo.setTotalSampleSize(sorted.size());
        vo.setSampleStartDate(minDate);
        vo.setSampleEndDate(maxDate);
        vo.setHighRiskCount(highRiskCount);
        vo.setHighRiskChurnCount(highRiskChurnCount);
        vo.setTop20Count(top20Count);
        vo.setTop20ChurnCount(top20ChurnCount);
        vo.setHighRiskHitRate(percent(highRiskChurnCount, highRiskCount));
        vo.setHighRiskCoverage(percent(highRiskChurnCount, churnSize));
        vo.setTop20Recall(percent(top20ChurnCount, churnSize));
        vo.setItems(items);

        boolean sufficient = churnSize >= minChurnSample && activeSize > 0;
        vo.setSufficient(sufficient);
        if (churnSize == 0) {
            vo.setMessage("暂无历史退班样本，无法评估命中率与召回率");
        } else if (churnSize < minChurnSample) {
            vo.setMessage("历史退班样本仅 " + churnSize + " 人（少于 " + minChurnSample
                    + " 人），回测结果仅供参考");
        } else if (activeSize == 0) {
            vo.setMessage("缺少当前在班对照样本，命中率与召回率无法可靠计算");
        } else {
            vo.setMessage("样本充足：退班 " + churnSize + " 人，在班对照 " + activeSize + " 人");
        }
        return vo;
    }

    private static RiskBacktestItemVO toItem(int rank, Sample s) {
        RiskBacktestItemVO item = new RiskBacktestItemVO();
        item.setRank(rank);
        item.setStudentId(s.getStudentId());
        item.setStudentName(s.getStudentName());
        item.setClassId(s.getClassId());
        item.setClassName(s.getClassName());
        item.setChurned(s.isChurned());
        item.setReferenceDate(s.getReferenceDate());
        item.setRiskScore(s.getRiskScore());
        item.setRiskLevel(s.getRiskLevel());
        item.setF1(s.getF1());
        item.setF2(s.getF2());
        item.setF3(s.getF3());
        item.setF4(s.getF4());
        item.setF5(s.getF5());
        item.setLastAttendDate(s.getLastAttendDate());
        item.setScheduledCount(s.getScheduledCount());
        item.setAbsentCount(s.getAbsentCount());
        item.setRemainingLessons(s.getRemainingLessons());
        item.setExpireDate(s.getExpireDate());
        return item;
    }

    private static Double percent(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return Math.round(numerator * 1000.0 / denominator) / 10.0;
    }
}
