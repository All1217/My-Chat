package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.ContextBudgetReport;
import com.mychat.agent.context.ContextBudgetPolicy;
import com.mychat.agent.context.DefaultContextAssembler;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 工作集装配：六分区、预算报告、预算不足先裁最旧步。 */
class WorkingMemoryAssemblerTest {

    private final WorkingMemoryAssembler assembler =
            new WorkingMemoryAssembler(new DefaultContextAssembler());

    /** 各分区都进入文本，且总字符不超预算。 */
    @Test
    void shouldAssembleAllSectionsWithinBudget() {
        RunWorkingMemory memory = memory();
        WorkingSet set = assembler.assemble(context(), profile(), memory, 4,
                ContextBudgetPolicy.workingMemory(4000));

        assertThat(set.text())
                .contains("目标与约束")
                .contains("已证实事实")
                .contains("产物引用")
                .contains("已废弃")
                .contains("最近步骤")
                .contains("art:s2#search");
        assertThat(set.text().length()).isLessThanOrEqualTo(4000);
        assertThat(set.budgetReport().entries()).isNotEmpty();
    }

    /** 预算很小时，优先级低的旧步先被裁。 */
    @Test
    void shouldDropOldestRecentStepFirst() {
        RunWorkingMemory memory = memory();
        WorkingSet set = assembler.assemble(context(), profile(), memory, 4,
                ContextBudgetPolicy.workingMemory(500));

        assertThat(set.text().length()).isLessThanOrEqualTo(1200);
        assertThat(set.text()).contains("最近一步全文");
        assertThat(set.budgetReport().entries())
                .anyMatch(entry -> entry.truncated());
    }

    /** 预算小、事实多时，保头裁剪必须保住最新事实。 */
    @Test
    void shouldKeepNewestFactsWhenTruncated() {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        for (int index = 1; index <= 10; index++) {
            memory.add(new MemoryItem(MemoryKind.FACT, "obs:s" + index, index,
                    MemoryStatus.ACTIVE, "事实" + index + "x".repeat(280), Map.of(), 300));
        }

        WorkingSet set = assembler.assemble(context(), profile(), memory, 11,
                ContextBudgetPolicy.workingMemory(900));

        assertThat(set.text()).contains("[s10]").doesNotContain("[s1]");
    }

    /** tailSteps 只保留最近窗口，旧步不进入文本。 */
    @Test
    void shouldRespectTailSteps() {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        for (int index = 1; index <= 4; index++) {
            memory.addRecent(new RunWorkingMemory.RecentStep(index, "general",
                    "SUCCEEDED", "步骤" + index));
        }

        WorkingSet set = assembler.assemble(context(), profile(), memory, 5,
                ContextBudgetPolicy.workingMemory(4_000), 2);

        assertThat(set.text()).contains("步骤4").contains("步骤3")
                .doesNotContain("步骤1").doesNotContain("步骤2");
    }

    /** 连续同动作时给出 finish 提示，抑制工作集下的重复空转。 */
    @Test
    void shouldWarnRepeatedAction() {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        for (int index = 1; index <= 3; index++) {
            memory.addRecent(new RunWorkingMemory.RecentStep(index,
                    "paper_warehouse_analyze", "SUCCEEDED", "观察" + index));
        }

        WorkingSet set = assembler.assemble(context(), profile(), memory, 4,
                ContextBudgetPolicy.workingMemory(4_000), 3);

        assertThat(set.text()).contains("同一动作已连续成功 3 次")
                .contains("finish=true");
    }

    /** 空记忆仍输出目标与约束。 */
    @Test
    void shouldKeepGoalWhenMemoryEmpty() {
        WorkingSet set = assembler.assemble(context(), profile(),
                new RunWorkingMemory("run-1"), 1, ContextBudgetPolicy.workingMemory(4000));

        assertThat(set.text()).contains("目标与约束").contains("只读审计");
    }

    /** 构造记忆。 */
    private static RunWorkingMemory memory() {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        memory.add(new MemoryItem(MemoryKind.GOAL, "goal", 0, MemoryStatus.ACTIVE,
                "整理周报", Map.of(), 10));
        memory.add(new MemoryItem(MemoryKind.FACT, "contract:s2", 2, MemoryStatus.ACTIVE,
                "输出契约 PASSED，决策 3 条", Map.of(), 2000));
        memory.add(new MemoryItem(MemoryKind.ARTIFACT, "art:s2#search", 2, MemoryStatus.ACTIVE,
                "批次摘要", Map.of("originalChars", 2000), 2000));
        memory.add(new MemoryItem(MemoryKind.DISCARDED, "dup:s3", 3, MemoryStatus.DUPLICATE,
                "与第 2 步观察相同", Map.of(), 500));
        memory.add(new MemoryItem(MemoryKind.HYPOTHESIS, "plan:s3", 3, MemoryStatus.ACTIVE,
                "补齐年度数据", Map.of(), 20));
        memory.addRecent(new RunWorkingMemory.RecentStep(1, "search", "SUCCEEDED",
                "旧观察".repeat(100)));
        memory.addRecent(new RunWorkingMemory.RecentStep(3, "file", "SUCCEEDED",
                "最近一步全文".repeat(50)));
        return memory;
    }

    /** 运行上下文。 */
    private static AgentRunContext context() {
        return new AgentRunContext("run-1", AgentScenarioId.WORKSPACE_AUDIT, "conv",
                null, null, null, null, Map.of());
    }

    /** 带约束的场景 Profile。 */
    private static AgentScenarioProfile profile() {
        return AgentScenarioProfile.builder(AgentScenarioId.WORKSPACE_AUDIT)
                .allowedActions(java.util.Set.of("general"))
                .systemConstraint("只读审计工作区")
                .build();
    }
}
