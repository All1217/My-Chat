package com.mychat.agent.memory;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.entity.po.AgentRunMemory;
import com.mychat.mapper.AgentRunMemoryMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 持久化工作记忆：缓存 + DB 回读 + 每步 upsert。 */
class PersistentWorkingMemoryStoreTest {

    private final AgentRunMemoryMapper mapper = mock(AgentRunMemoryMapper.class);
    private final PersistentWorkingMemoryStore store = new PersistentWorkingMemoryStore(mapper);

    /** 目标与计划写入后可读。 */
    @Test
    void shouldRecordGoalAndPlan() {
        store.recordGoal("run-1", "整理周报");
        store.recordPlan("run-1", 1, "补齐数据", "缺少年度对比");

        RunWorkingMemory memory = store.load("run-1");
        assertThat(memory.active(MemoryKind.GOAL)).hasSize(1);
        assertThat(memory.active(MemoryKind.HYPOTHESIS).get(0).text())
                .contains("补齐数据")
                .contains("缺少年度对比");
        verify(mapper, times(2)).upsert(any());
    }

    /** 一步治理结果写入事实/产物/最近步骤，并 upsert。 */
    @Test
    void shouldRecordDigestAndRecentStep() {
        AgentStepResult step = new AgentStepResult(2, "search",
                AgentStepResult.Status.SUCCEEDED, "观察正文", null, Map.of());
        ObservationDigest digest = new ObservationDigest(
                List.of(new MemoryItem(MemoryKind.FACT, "obs:s2", 2, MemoryStatus.ACTIVE,
                        "事实", Map.of(), 4)),
                List.of(new MemoryItem(MemoryKind.ARTIFACT, "art:s2#search", 2,
                        MemoryStatus.ACTIVE, "摘录", Map.of(), 4)),
                List.of(), "abc", 4);

        store.record("run-1", step, digest);

        RunWorkingMemory memory = store.load("run-1");
        assertThat(memory.active(MemoryKind.FACT)).hasSize(1);
        assertThat(memory.active(MemoryKind.ARTIFACT)).hasSize(1);
        assertThat(memory.recent()).hasSize(1);
        assertThat(memory.recent().get(0).actionId()).isEqualTo("search");
        verify(mapper, times(2)).upsert(any());
    }

    /** 稳定键冲突时旧条目标 SUPERSEDED，活跃事实只剩最新。 */
    @Test
    void shouldSupersedeStableKey() {
        AgentStepResult first = new AgentStepResult(1, "quote",
                AgentStepResult.Status.SUCCEEDED, "旧价格", null, Map.of());
        AgentStepResult second = new AgentStepResult(2, "quote",
                AgentStepResult.Status.SUCCEEDED, "新价格", null, Map.of());
        MemoryItem oldFact = new MemoryItem(MemoryKind.FACT, "fact:price", 1,
                MemoryStatus.ACTIVE, "旧价格 10", Map.of(), 4);
        MemoryItem newFact = new MemoryItem(MemoryKind.FACT, "fact:price", 2,
                MemoryStatus.ACTIVE, "新价格 12", Map.of(), 4);

        store.record("run-1", first, new ObservationDigest(
                List.of(oldFact), List.of(), List.of(), "k1", 4));
        store.record("run-1", second, new ObservationDigest(
                List.of(newFact), List.of(), List.of(), "k2", 4));

        RunWorkingMemory memory = store.load("run-1");
        assertThat(memory.active(MemoryKind.FACT)).hasSize(1);
        assertThat(memory.active(MemoryKind.FACT).get(0).stepIndex()).isEqualTo(2);
        assertThat(memory.items(MemoryKind.FACT))
                .anyMatch(item -> item.status() == MemoryStatus.SUPERSEDED);
        verify(mapper, times(3)).upsert(any());
    }

    /** 同一步重放幂等：同 key 覆盖，不产生重复事实。 */
    @Test
    void shouldBeIdempotentOnReplay() {
        AgentStepResult step = new AgentStepResult(2, "search",
                AgentStepResult.Status.SUCCEEDED, "观察正文", null, Map.of());
        ObservationDigest digest = new ObservationDigest(
                List.of(new MemoryItem(MemoryKind.FACT, "obs:s2", 2, MemoryStatus.ACTIVE,
                        "事实", Map.of(), 4)),
                List.of(), List.of(), "abc", 4);

        store.record("run-1", step, digest);
        store.record("run-1", step, digest);

        assertThat(store.load("run-1").active(MemoryKind.FACT)).hasSize(1);
        verify(mapper, times(2)).upsert(any());
    }

    /** 缓存没有时从 DB 行重建。 */
    @Test
    void shouldLoadFromDatabaseWhenCacheMiss() {
        when(mapper.selectList(any())).thenReturn(List.of(row("FACT", "obs:s3", 3,
                MemoryStatus.ACTIVE.name(), "来自数据库")));

        RunWorkingMemory memory = store.load("run-db");

        assertThat(memory.active(MemoryKind.FACT).get(0).text()).isEqualTo("来自数据库");
    }

    /** 驱逐后再次 load 会重新查库。 */
    @Test
    void shouldReloadAfterEvict() {
        when(mapper.selectList(any())).thenReturn(List.of());
        store.load("run-1");
        store.evict("run-1");
        store.load("run-1");

        verify(mapper, times(2)).selectList(any());
    }

    /** 构造 DB 行。 */
    private static AgentRunMemory row(String kind, String key, int stepIndex,
                                      String status, String text) {
        AgentRunMemory row = new AgentRunMemory();
        row.setRunId("run-db");
        row.setKind(kind);
        row.setMemKey(key);
        row.setStepIndex(stepIndex);
        row.setStatus(status);
        row.setText(text);
        row.setDetail(Map.of());
        row.setOriginalChars(text.length());
        return row;
    }
}
