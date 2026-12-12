package com.mychat.agent.runtime;

import org.springframework.stereotype.Component;

/**
 * 唯一的工作流执行器：Planner 按观察动态选择 Worker Action 的通用循环。
 * <p>
 * 历史上的 chain / routing / evaluator-optimizer 三个实现与本类行为完全相同，
 * 已合并到这里；场景 Profile 的 {@code workflowStrategy} 只剩声明与启动期校验作用。
 */
@Component
public class OrchestratorWorkersStrategy extends AbstractLoopStrategy {

    /** 注入通用循环。 */
    public OrchestratorWorkersStrategy(AgentLoop loop, DecisionEngine decisionEngine) {
        super(loop, decisionEngine);
    }

    /** 策略 ID。 */
    @Override
    public String id() {
        return "orchestrator-workers";
    }
}
