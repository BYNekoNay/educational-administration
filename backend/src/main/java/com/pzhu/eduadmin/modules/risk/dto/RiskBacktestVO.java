package com.pzhu.eduadmin.modules.risk.dto;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 流失评分回测结果（只读）。
 *
 * <p>口径：历史退班学员取「退班日前 30 天」数据，按现有五因子公式重算；
 * 同时纳入当前在班学员作为对照样本，用于计算命中率与前 20% 召回率。
 * 五因子公式与阈值不变，仅把 F1/F4 的计算基准日改为样本基准日。</p>
 */
@Data
public class RiskBacktestVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 历史退班样本数 */
    private int churnSampleSize;

    /** 当前在班对照样本数 */
    private int activeSampleSize;

    /** 回测总样本数 */
    private int totalSampleSize;

    /** 退班样本的退班日期范围 */
    private LocalDate sampleStartDate;
    private LocalDate sampleEndDate;

    /** 样本是否充足（退班样本 >= 最小样本数且存在对照样本） */
    private boolean sufficient;
    private int minChurnSampleSize;
    private String message;

    /** 高风险命中率：高风险样本中真实退班的比例（%） */
    private Double highRiskHitRate;

    /** 高风险覆盖率：退班学员中被判为高风险的比例（%） */
    private Double highRiskCoverage;

    /** 前 20% 召回率：风险分排名前 20% 样本覆盖退班学员的比例（%） */
    private Double top20Recall;

    private int highRiskCount;
    private int highRiskChurnCount;
    private int top20Count;
    private int top20ChurnCount;

    /** 逐人明细（按风险分降序） */
    private List<RiskBacktestItemVO> items = new ArrayList<>();

    /** 计算口径说明（供前端原样展示） */
    private String methodology;
}
