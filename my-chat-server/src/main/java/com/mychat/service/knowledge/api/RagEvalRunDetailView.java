package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评估运行详情：摘要、配置快照与单题结果。
 */
@Data
public class RagEvalRunDetailView {

    private RagEvalRunSummaryView run;
    private Map<String, Object> configSnapshot = new LinkedHashMap<>();
    private List<RagEvalCaseResultView> results = new ArrayList<>();
}
