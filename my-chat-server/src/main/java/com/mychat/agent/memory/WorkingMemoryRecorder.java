package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.agent.runtime.AgentRunListener;
import com.mychat.config.AgentMemoryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 写时治理：每步完成即治理并落库；任何异常都不得影响 Run。 */
@Component
@Order(100)
public class WorkingMemoryRecorder implements AgentRunListener {

    private static final Logger log = LoggerFactory.getLogger(WorkingMemoryRecorder.class);

    private final WorkingMemoryStore store;
    private final ObservationGovernor governor;
    private final AgentMemoryProperties properties;

    /** 测试/手工装配：始终记账。 */
    public WorkingMemoryRecorder(WorkingMemoryStore store, ObservationGovernor governor) {
        this(store, governor, null);
    }

    /** 生产装配：legacy 默认不记账，避免默认配置新增写放大。 */
    @Autowired
    public WorkingMemoryRecorder(WorkingMemoryStore store, ObservationGovernor governor,
                                 AgentMemoryProperties properties) {
        this.store = store;
        this.governor = governor;
        this.properties = properties;
    }

    /** Run 开始：记录目标。 */
    @Override
    public void onRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
        if (!enabled()) {
            return;
        }
        try {
            store.recordGoal(runId(request), request.input());
        } catch (RuntimeException exception) {
            log.warn("记录 Run 目标失败: {}", exception.getMessage());
        }
    }

    /** Step 开始：记录上一步意图。 */
    @Override
    public void onStepStarted(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        if (!enabled()) {
            return;
        }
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
        if (!enabled()) {
            return;
        }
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
        if (!enabled()) {
            return;
        }
        try {
            store.evict(runId(request));
        } catch (RuntimeException exception) {
            log.warn("清理运行记忆缓存失败: {}", exception.getMessage());
        }
    }

    /** legacy 默认关闭；shadow/working-set 或显式开启时记账。 */
    private boolean enabled() {
        if (properties == null) {
            return true;
        }
        if (!"legacy".equalsIgnoreCase(properties.getMode())) {
            return true;
        }
        return properties.isRecordInLegacy();
    }

    /** 安全取 runId。 */
    private static String runId(AgentRunRequest request) {
        return request == null || request.context() == null
                ? "" : request.context().runId();
    }
}
