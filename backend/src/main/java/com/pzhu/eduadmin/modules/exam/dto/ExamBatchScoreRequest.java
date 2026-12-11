package com.pzhu.eduadmin.modules.exam.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 考级批量录成绩请求体：{"items":[{"signupId":1,"score":95}]}。
 */
@Data
public class ExamBatchScoreRequest {

    private List<Item> items;

    @Data
    public static class Item {

        private Long signupId;

        private BigDecimal score;
    }
}
