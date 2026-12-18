package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 单项指标对比：基准值、目标值与目标减基准差值。
 */
@Data
public class RagEvalMetricDelta {

    private Double base;
    private Double target;
    private Double delta;
}
