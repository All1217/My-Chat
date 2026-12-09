package com.mychat.agent.memory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.entity.po.AgentRunMemory;
import com.mychat.mapper.AgentRunMemoryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 工作记忆存储：进程内缓存 + agent_run_memory 落库；任何 DB 异常都 fail-open。 */
@Component
public class PersistentWorkingMemoryStore implements WorkingMemoryStore {

    private static final Logger log = LoggerFactory.getLogger(PersistentWorkingMemoryStore.class);
    private static final int GOAL_CHARS = 500;
    private static final int PLAN_CHARS = 300;

    private final AgentRunMemoryMapper mapper;
    private final Map<String, RunWorkingMemory> cache = new ConcurrentHashMap<>();

    /** 注入 Mapper。 */
    public PersistentWorkingMemoryStore(AgentRunMemoryMapper mapper) {
        this.mapper = mapper;
    }

    /** 先读缓存，未命中再按 runId 查库；查库失败返回空记忆。 */
    @Override
    public RunWorkingMemory load(String runId) {
        if (runId == null || runId.isBlank()) {
            return new RunWorkingMemory("");
        }
        return cache.computeIfAbsent(runId, this::fromDatabase);
    }

    /** 记录目标。 */
    @Override
    public void recordGoal(String runId, String goal) {
        if (goal == null || goal.isBlank()) {
            return;
        }
        MemoryItem item = new MemoryItem(MemoryKind.GOAL, "goal", 0,
                MemoryStatus.ACTIVE, clip(goal, GOAL_CHARS), Map.of(), goal.length());
        load(runId).add(item);
        upsert(runId, item);
    }

    /** 记录上一步意图。 */
    @Override
    public void recordPlan(String runId, int stepIndex, String instruction, String reason) {
        String text = (instruction == null ? "" : instruction)
                + (reason == null || reason.isBlank() ? "" : "（理由：" + reason + "）");
        if (text.isBlank()) {
            return;
        }
        MemoryItem item = new MemoryItem(MemoryKind.HYPOTHESIS, "plan:s" + stepIndex,
                stepIndex, MemoryStatus.ACTIVE, clip(text, PLAN_CHARS), Map.of(), text.length());
        load(runId).add(item);
        upsert(runId, item);
    }

    /** 记录治理结果与最近步骤窗口。 */
    @Override
    public void record(String runId, AgentStepResult step, ObservationDigest digest) {
        if (step == null || digest == null) {
            return;
        }
        RunWorkingMemory memory = load(runId);
        for (MemoryItem item : digest.facts()) {
            supersede(runId, memory, item);
            memory.add(item);
            upsert(runId, item);
        }
        for (MemoryItem item : digest.artifacts()) {
            supersede(runId, memory, item);
            memory.add(item);
            upsert(runId, item);
        }
        for (MemoryItem item : digest.discarded()) {
            memory.add(item);
            upsert(runId, item);
        }
        memory.addRecent(new RunWorkingMemory.RecentStep(step.index(), step.actionId(),
                step.status().name(), step.observation()));
    }

    /** 稳定键冲突时把旧条目标记为 SUPERSEDED 并存档，新条目继续用稳定键。 */
    private void supersede(String runId, RunWorkingMemory memory, MemoryItem item) {
        MemoryItem existing = memory.find(item.kind(), item.memKey());
        if (existing == null || !existing.active()
                || existing.stepIndex() == item.stepIndex()) {
            return;
        }
        MemoryItem archived = new MemoryItem(existing.kind(),
                existing.memKey() + "@superseded", existing.stepIndex(),
                MemoryStatus.SUPERSEDED, existing.text(), existing.detail(),
                existing.originalChars());
        memory.add(archived);
        upsert(runId, archived);
    }

    /** 清理进程内缓存。 */
    @Override
    public void evict(String runId) {
        if (runId != null) {
            cache.remove(runId);
        }
    }

    /** 从 DB 重建；任何异常都降级为空记忆，不抛给调用方。 */
    private RunWorkingMemory fromDatabase(String runId) {
        RunWorkingMemory memory = new RunWorkingMemory(runId);
        try {
            List<AgentRunMemory> rows = mapper.selectList(Wrappers.<AgentRunMemory>lambdaQuery()
                    .eq(AgentRunMemory::getRunId, runId)
                    .orderByAsc(AgentRunMemory::getStepIndex));
            for (AgentRunMemory row : rows == null ? List.<AgentRunMemory>of() : rows) {
                memory.add(toItem(row));
            }
        } catch (RuntimeException exception) {
            log.warn("读取运行工作记忆失败 runId={}: {}", runId, exception.getMessage());
        }
        return memory;
    }

    /** 写入一行；失败只告警，不影响决策。 */
    private void upsert(String runId, MemoryItem item) {
        AgentRunMemory row = new AgentRunMemory();
        row.setId(UUID.randomUUID().toString().replace("-", ""));
        row.setRunId(runId);
        row.setKind(item.kind().name());
        row.setMemKey(item.memKey());
        row.setStepIndex(item.stepIndex());
        row.setStatus(item.status().name());
        row.setText(item.text());
        row.setDetail(item.detail());
        row.setOriginalChars(item.originalChars());
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        try {
            mapper.upsert(row);
        } catch (RuntimeException exception) {
            log.warn("写入运行工作记忆失败 runId={} key={}: {}",
                    runId, item.memKey(), exception.getMessage());
        }
    }

    /** DB 行转记忆条目；非法枚举降级为 FACT/ACTIVE。 */
    private static MemoryItem toItem(AgentRunMemory row) {
        MemoryKind kind;
        MemoryStatus status;
        try {
            kind = MemoryKind.valueOf(row.getKind());
        } catch (RuntimeException exception) {
            kind = MemoryKind.FACT;
        }
        try {
            status = MemoryStatus.valueOf(row.getStatus());
        } catch (RuntimeException exception) {
            status = MemoryStatus.ACTIVE;
        }
        return new MemoryItem(kind, row.getMemKey(), row.getStepIndex() == null
                ? 0 : row.getStepIndex(), status, row.getText(), row.getDetail(),
                row.getOriginalChars() == null ? 0 : row.getOriginalChars());
    }

    /** 头部裁剪。 */
    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
