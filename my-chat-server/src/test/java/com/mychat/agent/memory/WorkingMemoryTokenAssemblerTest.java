package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ContextAllocator;
import com.mychat.agent.context.ContextBudgetPolicy;
import com.mychat.agent.context.ContextCompressor;
import com.mychat.agent.context.ContextRenderer;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.context.TokenBudget;
import com.mychat.agent.context.TokenEstimator;
import com.mychat.config.AgentContextProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** token 预算工作集：按 token 分配、保留尾部结论、按场景白名单生效。 */
class WorkingMemoryTokenAssemblerTest {

    /** 4 字符≈1 token 的稳定估算器，避免测试依赖真实 tokenizer。 */
    private static final TokenEstimator ESTIMATOR = text ->
            text == null || text.isEmpty() ? 0 : Math.max(1, text.length() / 4);

    private final ContextCompressor compressor = new ContextCompressor();

    /** 构造 token 模式装配器。 */
    private WorkingMemoryAssembler assembler(Set<String> scenarios) {
        AgentContextProperties properties = new AgentContextProperties();
        properties.setMode("working-set");
        properties.setScenarios(scenarios);
        properties.setWindowTokens(2_000);
        properties.setOutputReserve(200);
        properties.setSafetyMargin(100);
        return new WorkingMemoryAssembler(new DefaultContextAssembler(), properties,
                ESTIMATOR, new ContextAllocator(compressor), new ContextRenderer());
    }

    /** 超长最近步骤进入 token 分配后仍保留尾部结论。 */
    @Test
    void shouldKeepTailConclusionWithinTokenBudget() {
        String longObservation = "过程说明".repeat(400) + "最终结论：选方案 B。";
        RunWorkingMemory memory = memory(longObservation);

        WorkingSet set = assembler(Set.of("MAIN_CHAT")).assemble(
                context(), profile(AgentScenarioId.MAIN_CHAT), memory, 2,
                ContextBudgetPolicy.workingMemory(4_000));

        assertThat(set.tokens()).isPositive();
        assertThat(set.tokens()).isLessThanOrEqualTo(1_700);
        assertThat(set.tokenBudget()).isEqualTo(1_700);
        assertThat(set.text()).contains("最终结论");
        assertThat(set.budgetReport().entries()).isNotEmpty();
        assertThat(set.budgetReport().entries()).anyMatch(e -> e.truncated() || e.reason() != null);
    }

    /** 未列入 scenarios 的场景仍走字符预算，token 字段为 0。 */
    @Test
    void shouldKeepLegacyPathForOtherScenarios() {
        WorkingSet set = assembler(Set.of("MAIN_CHAT")).assemble(
                context(), profile(AgentScenarioId.PAPER_RESEARCH), memory("短观察"), 2,
                ContextBudgetPolicy.workingMemory(4_000));

        assertThat(set.tokens()).isZero();
        assertThat(set.text()).isNotBlank();
    }

    /** 目标与最近证据都在文本中，且渲染器带类型标头。 */
    @Test
    void shouldRenderTypedHeaders() {
        WorkingSet set = assembler(Set.of("MAIN_CHAT")).assemble(
                context(), profile(AgentScenarioId.MAIN_CHAT), memory("搜索证据"), 2,
                ContextBudgetPolicy.workingMemory(4_000));

        assertThat(set.text()).contains("GOAL").contains("EVIDENCE");
    }

    /** 同一观察既在产物区又在最近步骤时，上下文只出现一次。 */
    @Test
    void shouldDedupeArtifactAndRecentStep() {
        String observation = "同一条观察正文";
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        memory.add(new MemoryItem(MemoryKind.ARTIFACT, "a1", 1, MemoryStatus.ACTIVE,
                observation, Map.of(), 10));
        memory.addRecent(new RunWorkingMemory.RecentStep(1, "general", "SUCCEEDED", observation));

        WorkingSet set = assembler(Set.of("MAIN_CHAT")).assemble(
                context(), profile(AgentScenarioId.MAIN_CHAT), memory, 2,
                ContextBudgetPolicy.workingMemory(4_000));

        assertThat(count(set.text(), observation)).isEqualTo(1);
    }

    /** 两条内容相同的产物只保留一份。 */
    @Test
    void shouldDedupeDuplicateArtifacts() {
        String observation = "重复的产物正文";
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        memory.add(new MemoryItem(MemoryKind.ARTIFACT, "a1", 1, MemoryStatus.ACTIVE,
                observation, Map.of(), 10));
        memory.add(new MemoryItem(MemoryKind.ARTIFACT, "a2", 2, MemoryStatus.ACTIVE,
                observation, Map.of(), 9));

        WorkingSet set = assembler(Set.of("MAIN_CHAT")).assemble(
                context(), profile(AgentScenarioId.MAIN_CHAT), memory, 3,
                ContextBudgetPolicy.workingMemory(4_000));

        assertThat(count(set.text(), observation)).isEqualTo(1);
    }

    /** 子串出现次数。 */
    private static int count(String text, String needle) {
        int total = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            total++;
            index = text.indexOf(needle, index + needle.length());
        }
        return total;
    }

    /** 含目标与一条最近步骤的工作记忆。 */
    private static RunWorkingMemory memory(String observation) {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        memory.add(new MemoryItem(MemoryKind.GOAL, "goal", 0, MemoryStatus.ACTIVE,
                "帮我完成长任务", Map.of(), 10));
        memory.addRecent(new RunWorkingMemory.RecentStep(1, "search", "SUCCEEDED", observation));
        return memory;
    }

    /** 运行上下文。 */
    private static AgentRunContext context() {
        return new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv", null,
                null, null, null, Map.of());
    }

    /** 场景 Profile。 */
    private static AgentScenarioProfile profile(AgentScenarioId scenario) {
        return AgentScenarioProfile.builder(scenario)
                .version("test")
                .allowedActions(Set.of("search"))
                .allowedTools(Set.of())
                .maxSteps(6)
                .maxToolCalls(8)
                .outputType("text")
                .answerPolicy("direct")
                .build();
    }
}
