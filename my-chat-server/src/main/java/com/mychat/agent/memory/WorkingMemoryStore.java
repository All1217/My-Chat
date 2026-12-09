package com.mychat.agent.memory;

import com.mychat.agent.api.AgentStepResult;

/** 运行工作记忆存储：写时治理落库，读时装配取用。 */
public interface WorkingMemoryStore {

    /** 读取 Run 的记忆；无记录时返回空记忆。 */
    RunWorkingMemory load(String runId);

    /** 记录 Run 目标。 */
    void recordGoal(String runId, String goal);

    /** 记录上一步意图（假设）。 */
    void recordPlan(String runId, int stepIndex, String instruction, String reason);

    /** 记录一步观察的治理结果与最近步骤窗口。 */
    void record(String runId, AgentStepResult step, ObservationDigest digest);

    /** 清理进程内缓存；DB 仍保留。 */
    void evict(String runId);
}
