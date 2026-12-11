package com.pzhu.eduadmin;

import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentDraftVO;
import com.pzhu.eduadmin.modules.learning.service.GrowthCommentDraftBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 成长报告总评初稿：高出勤 / 低出勤 / 作业进步 / 作业下滑。
 */
@DisplayName("成长报告评语初稿")
class GrowthCommentDraftBuilderTest {

    private Map<String, Object> stats(double attendanceRate, long attendanceTotal,
                                      List<Map<String, Object>> trend) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("attendance", Map.of("rate", attendanceRate, "total", attendanceTotal, "present", 0));
        stats.put("lessonConsumed", 0);
        Map<String, Object> homework = new LinkedHashMap<>();
        homework.put("total", 10);
        homework.put("submitted", 9);
        homework.put("numericCount", trend.size());
        homework.put("numericAvg", 80);
        homework.put("gradeCount", 0);
        homework.put("trend", trend);
        stats.put("homework", homework);
        stats.put("certificateCount", 0);
        stats.put("growthTags", List.of());
        return stats;
    }

    private Map<String, Object> point(String date, double score) {
        return Map.of("date", date, "score", score);
    }

    @Test
    @DisplayName("高出勤：出勤率 95% 命中优秀模板句")
    void highAttendance() {
        GrowthReportCommentDraftVO vo = GrowthCommentDraftBuilder.build(
                stats(0.95, 20, List.of()));

        assertThat(vo.getDraft()).contains("出勤率95%").contains("到课稳定");
        assertThat(vo.getRules()).anySatisfy(rule -> {
            assertThat(rule.getDimension()).isEqualTo("attendance");
            assertThat(rule.getRule()).isEqualTo("attendance.rate>=0.9");
            assertThat(rule.getSentence()).contains("出勤率95%");
        });
    }

    @Test
    @DisplayName("低出勤：出勤率 50% 命中缺课提醒模板句")
    void lowAttendance() {
        GrowthReportCommentDraftVO vo = GrowthCommentDraftBuilder.build(
                stats(0.5, 20, List.of()));

        assertThat(vo.getDraft()).contains("出勤率50%").contains("缺课较多");
        assertThat(vo.getDraft()).contains("下阶段建议优先恢复出勤节奏");
        assertThat(vo.getRules()).anySatisfy(rule ->
                assertThat(rule.getRule()).isEqualTo("attendance.rate<0.7"));
    }

    @Test
    @DisplayName("作业进步：首尾从 75 分提升到 90 分，命中上升模板句")
    void homeworkImproving() {
        GrowthReportCommentDraftVO vo = GrowthCommentDraftBuilder.build(stats(0.95, 20,
                List.of(point("2026-09-06", 75), point("2026-09-20", 90))));

        assertThat(vo.getDraft()).contains("上升趋势").contains("75分").contains("90分").contains("进步明显");
        assertThat(vo.getRules()).anySatisfy(rule -> {
            assertThat(rule.getDimension()).isEqualTo("homeworkTrend");
            assertThat(rule.getRule()).isEqualTo("homework.trendDelta>=5");
        });
    }

    @Test
    @DisplayName("作业下滑：首尾从 92 分降至 70 分，命下滑模板句")
    void homeworkDeclining() {
        GrowthReportCommentDraftVO vo = GrowthCommentDraftBuilder.build(stats(0.95, 20,
                List.of(point("2026-09-06", 92), point("2026-09-20", 70))));

        assertThat(vo.getDraft()).contains("有所下滑").contains("92分").contains("70分");
        assertThat(vo.getRules()).anySatisfy(rule -> {
            assertThat(rule.getDimension()).isEqualTo("homeworkTrend");
            assertThat(rule.getRule()).isEqualTo("homework.trendDelta<=-5");
        });
    }
}
