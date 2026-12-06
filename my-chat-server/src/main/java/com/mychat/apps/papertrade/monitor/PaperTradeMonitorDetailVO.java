package com.mychat.apps.papertrade.monitor;

import com.mychat.apps.papertrade.trader.entity.vo.PaperAiDecisionVO;
import com.mychat.apps.papertrade.workflow.entity.vo.PaperWorkflowStepStatusVO;

import java.util.List;

/** 交易轮详情：指标快照 + domainSteps + 决策。 */
public record PaperTradeMonitorDetailVO(
        PaperTradeMonitorRunVO run,
        List<PaperWorkflowStepStatusVO> domainSteps,
        List<PaperAiDecisionVO> decisions,
        String rawResponse,
        String contextJson,
        String errorMessage) {

    /** 固化集合。 */
    public PaperTradeMonitorDetailVO {
        domainSteps = domainSteps == null ? List.of() : List.copyOf(domainSteps);
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
    }
}
