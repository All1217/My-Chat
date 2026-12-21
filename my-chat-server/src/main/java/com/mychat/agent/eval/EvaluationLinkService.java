package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.entity.po.AgentRun;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 评估关联解析器集合：按场景分发到 apps 实现的 SPI，未登记场景回退空链接。 */
@Component
public class EvaluationLinkService {

    private final Map<AgentScenarioId, EvaluationLinkResolver> resolvers;

    /** 收集全部解析器。 */
    public EvaluationLinkService(List<EvaluationLinkResolver> resolvers) {
        Map<AgentScenarioId, EvaluationLinkResolver> map = new java.util.EnumMap<>(AgentScenarioId.class);
        for (EvaluationLinkResolver resolver : resolvers == null ? List.<EvaluationLinkResolver>of() : resolvers) {
            if (resolver == null || resolver.scenarios() == null) {
                continue;
            }
            for (AgentScenarioId scenario : resolver.scenarios()) {
                if (scenario != null) {
                    map.put(scenario, resolver);
                }
            }
        }
        this.resolvers = map;
    }

    /** Run 的业务链接；未登记 scene 返回空。 */
    public List<EvaluationLinkResolver.LinkedObject> links(AgentRun run) {
        EvaluationLinkResolver resolver = run == null ? null : resolvers.get(scenarioOf(run));
        if (resolver == null) {
            return List.of();
        }
        try {
            return resolver.links(run) == null ? List.of() : resolver.links(run);
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    /** 业务摘要；未登记或异常返回空。 */
    public Map<String, Object> businessSummary(AgentRun run) {
        EvaluationLinkResolver resolver = run == null ? null : resolvers.get(scenarioOf(run));
        if (resolver == null) {
            return Map.of();
        }
        try {
            return resolver.businessSummary(run) == null ? Map.of() : resolver.businessSummary(run);
        } catch (RuntimeException exception) {
            return Map.of();
        }
    }

    /** 任务分组口径。 */
    public EvaluationLinkResolver.TaskGrouping taskGrouping(AgentScenarioId scenario) {
        EvaluationLinkResolver resolver = scenario == null ? null : resolvers.get(scenario);
        return resolver == null ? EvaluationLinkResolver.TaskGrouping.SINGLE_RUN : resolver.taskGrouping();
    }

    /** 已登记的场景列表（排障用）。 */
    public List<AgentScenarioId> registered() {
        return new ArrayList<>(resolvers.keySet());
    }

    /** 安全解析场景枚举。 */
    private static AgentScenarioId scenarioOf(AgentRun run) {
        try {
            return run.getScenario() == null ? null : AgentScenarioId.valueOf(run.getScenario());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
