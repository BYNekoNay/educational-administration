package com.pzhu.eduadmin.modules.learning.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 教师总评初稿：按六维统计匹配模板句并填入变量，同时返回命中的规则，便于教师核对。
 */
@Data
public class GrowthReportCommentDraftVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 生成的初稿文本 */
    private String draft;

    /** 命中的规则（维度、条件、模板句） */
    private List<Rule> rules = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Rule {
        /** attendance / homeworkSubmit / homeworkScore / homeworkTrend / certificate / growthTags */
        private String dimension;
        /** 命中条件，如 attendance.rate>=0.9 */
        private String rule;
        /** 实际填入变量后的句子 */
        private String sentence;
    }
}
