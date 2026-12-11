package com.pzhu.eduadmin;

import com.pzhu.eduadmin.modules.risk.RiskBacktestCalculator;
import com.pzhu.eduadmin.modules.risk.RiskScoreResult;
import com.pzhu.eduadmin.modules.risk.dto.RiskBacktestVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 流失评分回测指标计算：有足够退班样本 / 样本不足两种口径。
 */
@DisplayName("流失评分回测指标")
class RiskBacktestCalculatorTest {

    private RiskBacktestCalculator.Sample sample(long studentId, boolean churned, int score, String level) {
        return RiskBacktestCalculator.Sample.builder()
                .studentId(studentId)
                .studentName("学员" + studentId)
                .classId(1L)
                .className("回测班")
                .referenceDate(LocalDate.now().minusDays(10))
                .churned(churned)
                .riskScore(score)
                .riskLevel(level)
                .f1(score)
                .f2(0).f3(0).f4(0).f5(0)
                .build();
    }

    @Test
    @DisplayName("有样本：25 退班 + 25 在班，命中率/前20%召回率/样本量正确")
    void evaluate_sufficientSamples() {
        List<RiskBacktestCalculator.Sample> samples = new ArrayList<>();
        for (long i = 1; i <= 25; i++) {
            samples.add(sample(i, true, 80, RiskScoreResult.LEVEL_HIGH));
        }
        for (long i = 26; i <= 50; i++) {
            samples.add(sample(i, false, 20, RiskScoreResult.LEVEL_LOW));
        }

        RiskBacktestVO vo = RiskBacktestCalculator.evaluate(samples,
                RiskBacktestCalculator.DEFAULT_MIN_CHURN_SAMPLE);

        assertThat(vo.isSufficient()).isTrue();
        assertThat(vo.getChurnSampleSize()).isEqualTo(25);
        assertThat(vo.getActiveSampleSize()).isEqualTo(25);
        assertThat(vo.getTotalSampleSize()).isEqualTo(50);
        assertThat(vo.getHighRiskCount()).isEqualTo(25);
        assertThat(vo.getHighRiskChurnCount()).isEqualTo(25);
        assertThat(vo.getHighRiskHitRate()).isEqualTo(100.0);
        assertThat(vo.getHighRiskCoverage()).isEqualTo(100.0);
        // 50 样本的前 20% = 10 个，全部为退班样本 → 10/25 = 40%
        assertThat(vo.getTop20Count()).isEqualTo(10);
        assertThat(vo.getTop20Recall()).isEqualTo(40.0);
        assertThat(vo.getItems()).hasSize(50);
        assertThat(vo.getMessage()).contains("样本充足");
        assertThat(vo.getItems().get(0).getRank()).isEqualTo(1);
        assertThat(vo.getItems().get(0).isChurned()).isTrue();
    }

    @Test
    @DisplayName("样本不足：退班样本 2 人时明确提示且 sufficient=false")
    void evaluate_insufficientSamples() {
        List<RiskBacktestCalculator.Sample> samples = List.of(
                sample(1L, true, 80, RiskScoreResult.LEVEL_HIGH),
                sample(2L, true, 75, RiskScoreResult.LEVEL_HIGH),
                sample(3L, false, 10, RiskScoreResult.LEVEL_LOW));

        RiskBacktestVO vo = RiskBacktestCalculator.evaluate(samples,
                RiskBacktestCalculator.DEFAULT_MIN_CHURN_SAMPLE);

        assertThat(vo.isSufficient()).isFalse();
        assertThat(vo.getChurnSampleSize()).isEqualTo(2);
        assertThat(vo.getMinChurnSampleSize()).isEqualTo(20);
        assertThat(vo.getMessage()).contains("历史退班样本仅 2 人").contains("少于 20 人");
        assertThat(vo.getHighRiskHitRate()).isEqualTo(100.0);
        // 3 样本前 20% = 1 个，命中 1 个退班样本 → 1/2 = 50%
        assertThat(vo.getTop20Recall()).isEqualTo(50.0);
    }
}
