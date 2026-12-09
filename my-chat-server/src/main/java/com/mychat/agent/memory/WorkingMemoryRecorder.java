package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentRunListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 写时治理：每步完成即治理并落库；任何异常都不得影响 Run。 */
@Component
@Order(100)
public class WorkingMemoryRecorder implements AgentRunListener {

    private static final Logger log = LoggerFactory.getLogger(WorkingMemoryRecorder.class);

    private final WorkingMemoryStore store;
    private final ObservationGovernor governor;

    /** 注入存储与治理器。 */
    public WorkingMemoryRecorder(WorkingMemoryStore store, ObservationGovernor governor) {
        this.store = store;
        this.governor = governor;
    }

    /** Run 开始：记录目标。 */
    @Override
    public void onRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
        try {
            store.recordGoal(runId(request), request.input());
        } catch (RuntimeException exception) {
            log.warn("记录 Run 目标失败: {}", exception.getMessage());
        }
    }

    /** Step 开始：记录上一步意图。 */
    @Override
    public void onStepStarted(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        try {
            store.recordPlan(runId(request), stepIndex,
                    decision.instruction(), decision.reason());
        } catch (RuntimeException exception) {
            log.warn("记录步骤意图失败: {}", exception.getMessage());
        }
    }

    /** Step 完成：治理并写入事实/产物/废弃与最近步骤。 */
    @Override
    public void onStepCompleted(AgentRunRequest request, AgentStepResult result) {
        try {
            String runId = runId(request);
            ObservationDigest digest = governor.govern(result, store.load(runId).dedupeKeys());
            store.record(runId, result, digest);
        } catch (RuntimeException exception) {
            log.warn("治理步骤观察失败: {}", exception.getMessage());
        }
    }

    /** Run 结束：清理进程内缓存，DB 保留。 */
    @Override
    public void onRunCompleted(AgentRunRequest request, AgentRunResult result) {
        try {
            store.evict(runId(request));
        } catch (RuntimeException exception) {
            log.warn("清理运行记忆缓存失败: {}", exception.getMessage());
        }
    }

    /** 安全取 runId。 */
    private static String runId(AgentRunRequest request) {
        return request == null || request.context() == null
                ? "" : request.context().runId();
    }
}
