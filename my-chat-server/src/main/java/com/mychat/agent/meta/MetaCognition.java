package com.mychat.agent.meta;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;

/**
 * 元认知对运行时的全部触点。
 * <p>
 * 收成一个接口是为了让 {@code AgentLoop} 只多一个依赖；未启用时用 {@link NoopMetaCognition} 短路。
 */
public interface MetaCognition {

    /** 该场景这一轮是否启用元认知。 */
    boolean active(AgentScenarioProfile profile);

    /** 建立这一轮的步数包络。 */
    BudgetEnvelope envelope(AgentRunRequest request, AgentScenarioProfile profile);

    /** 决策前：更新提示与预算伸缩（包络在内部被改写，循环直接读同一个对象）。 */
    void beforeStep(MetaContext ctx);

    /** 动作后：更新特征、计划项判定与自评。 */
    void afterStep(MetaContext ctx, AgentStepResult step);

    /** 模型提出 finish 时的裁决。 */
    StopGate.Decision adjudicate(MetaContext ctx, AgentDecision decision);

    /** 注入 Planner 提示的元认知提示；无内容返回空串。 */
    String plannerHint(String runId);

    /** 上一轮评审给出的修订要求；无内容返回空串。 */
    String reflectionFeedback(String runId);

    /** 取出并清零本轮元认知 token 用量。 */
    MetaUsage drainUsage(String runId);

    /** 账本渲染文本，供工作集使用。 */
    String planRender(String runId);

    /** 本次 Run 的停止原因；未裁决返回空串。 */
    String stopReason(String runId);

    /** Run 结束清理内存状态。 */
    void forget(String runId);
}
