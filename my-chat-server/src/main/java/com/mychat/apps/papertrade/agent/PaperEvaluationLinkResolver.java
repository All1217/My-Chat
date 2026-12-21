package com.mychat.apps.papertrade.agent;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.eval.EvaluationLinkResolver;
import com.mychat.entity.po.AgentRun;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 模拟炒股关联解析：按业务引用跳转监控/业绩/回放；任务按 business_ref 聚合重试。 */
@Component
public class PaperEvaluationLinkResolver implements EvaluationLinkResolver {

    private static final List<AgentScenarioId> SCENARIOS = List.of(
            AgentScenarioId.PAPER_RESEARCH,
            AgentScenarioId.PAPER_TRADER,
            AgentScenarioId.PAPER_WAREHOUSE_ANALYST,
            AgentScenarioId.PAPER_TRADE_EVALUATOR,
            AgentScenarioId.PAPER_TRADE_REVIEW);

    /** 负责模拟炒股 5 个场景。 */
    @Override
    public List<AgentScenarioId> scenarios() {
        return SCENARIOS;
    }

    /** 业务记录与页面链接。 */
    @Override
    public List<LinkedObject> links(AgentRun run) {
        List<LinkedObject> out = new ArrayList<>();
        String ref = run.getBusinessRef() == null ? "" : run.getBusinessRef();
        if (!ref.isBlank()) {
            out.add(new LinkedObject("PAPER_BUSINESS", "模拟炒股业务记录", ref,
                    "/app/paper-trade/monitor"));
        }
        AgentScenarioId scenario = scenarioOf(run.getScenario());
        if (scenario == AgentScenarioId.PAPER_TRADE_EVALUATOR
                || scenario == AgentScenarioId.PAPER_TRADER) {
            out.add(new LinkedObject("PAPER_PERFORMANCE", "业绩分析", "performance",
                    "/app/paper-trade/performance"));
        }
        if (scenario == AgentScenarioId.PAPER_RESEARCH
                || scenario == AgentScenarioId.PAPER_WAREHOUSE_ANALYST) {
            out.add(new LinkedObject("PAPER_ANALYSIS", "股市分析", "analysis",
                    "/app/paper-trade/analysis"));
        }
        if (scenario == AgentScenarioId.PAPER_RESEARCH
                || scenario == AgentScenarioId.PAPER_TRADER) {
            out.add(new LinkedObject("PAPER_REPLAY", "策略回放", "replay",
                    "/app/paper-trade/replay"));
        }
        return out;
    }

    /** 模拟炒股重试会新建 Run，任务按 business_ref 聚合。 */
    @Override
    public TaskGrouping taskGrouping() {
        return TaskGrouping.BUSINESS_REF;
    }

    /** 安全解析场景。 */
    private static AgentScenarioId scenarioOf(String name) {
        try {
            return name == null ? null : AgentScenarioId.valueOf(name);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
