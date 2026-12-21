package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.entity.po.AgentRun;

import java.util.List;
import java.util.Map;

/**
 * 场景关联解析 SPI：由 apps 实现，评估/监控代码不 import apps；用于抽屉里的业务链接、任务分组与业务摘要。
 */
public interface EvaluationLinkResolver {

    /** 负责的场景集合。 */
    List<AgentScenarioId> scenarios();

    /** 该 Run 关联的业务对象与前端路由。 */
    List<LinkedObject> links(AgentRun run);

    /** 任务聚合方式：主聊天/角色扮演单 Run 即任务；模拟炒股按 (scenario, business_ref) 聚重试。 */
    default TaskGrouping taskGrouping() {
        return TaskGrouping.SINGLE_RUN;
    }

    /** 可选业务摘要（P2 投影上线后由业务实现补齐；默认空）。 */
    default Map<String, Object> businessSummary(AgentRun run) {
        return Map.of();
    }

    /** 关联对象。 */
    record LinkedObject(String kind, String label, String ref, String route) {
    }

    /** 任务分组口径。 */
    enum TaskGrouping {
        SINGLE_RUN,
        BUSINESS_REF
    }
}
