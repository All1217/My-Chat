package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ContextAssembler;
import com.mychat.agent.context.ContextBlock;
import com.mychat.agent.context.ContextBudgetPolicy;
import com.mychat.agent.context.ContextBundle;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 把运行工作记忆装配成 Planner 工作集文本；复用既有预算/报告/fingerprint 机制。 */
@Component
public class WorkingMemoryAssembler {

    private static final int RECENT_MAX_CHARS = 700;

    /** 最新一步预算：让编排器直接看到最近一次 worker 答复主体，减少无谓 recall。 */
    private static final int LAST_STEP_MAX_CHARS = 3_000;

    private final ContextAssembler contextAssembler;

    /** 注入默认装配器。 */
    public WorkingMemoryAssembler(ContextAssembler contextAssembler) {
        this.contextAssembler = contextAssembler;
    }

    /** 装配工作集；nextStepIndex 用于计算最近步骤的优先级。 */
    public WorkingSet assemble(AgentRunContext runContext, AgentScenarioProfile profile,
                               RunWorkingMemory memory, int nextStepIndex,
                               ContextBudgetPolicy policy) {
        return assemble(runContext, profile, memory, nextStepIndex, policy, Integer.MAX_VALUE);
    }

    /** 装配工作集，并限制最近步骤窗口。 */
    public WorkingSet assemble(AgentRunContext runContext, AgentScenarioProfile profile,
                               RunWorkingMemory memory, int nextStepIndex,
                               ContextBudgetPolicy policy, int tailSteps) {
        List<ContextBlock> blocks = new ArrayList<>();
        add(blocks, "run.goal", 100, 900, goal(profile, memory));
        add(blocks, "run.facts", 90, 1_400, join(memory.activeNewest(MemoryKind.FACT)));
        List<RunWorkingMemory.RecentStep> recent = memory.recent();
        if (tailSteps > 0 && recent.size() > tailSteps) {
            recent = recent.subList(recent.size() - tailSteps, recent.size());
        }
        add(blocks, "run.artifacts", 85, 900, artifacts(memory, lastShownChars(recent)));
        add(blocks, "run.plan", 80, 300, plan(memory));
        add(blocks, "run.progress", 78, 260, progress(memory));
        add(blocks, "run.discarded", 70, 300,
                join(memory.itemsNewest(MemoryKind.DISCARDED)));
        for (int offset = 0; offset < recent.size(); offset++) {
            RunWorkingMemory.RecentStep step = recent.get(offset);
            int maxChars = offset == recent.size() - 1 ? LAST_STEP_MAX_CHARS : RECENT_MAX_CHARS;
            int age = Math.max(0, nextStepIndex - step.index());
            int priority = Math.max(1, 75 - age);
            add(blocks, "run.recent." + step.index(), priority, maxChars,
                    recentText(step, maxChars));
        }
        ContextBundle bundle = contextAssembler.assemble(runContext, blocks, policy);
        return new WorkingSet(render(bundle, policy), bundle.budgetReport(),
                bundle.fingerprint(), 0);
    }

    /** 目标 + 场景硬约束。 */
    private static String goal(AgentScenarioProfile profile, RunWorkingMemory memory) {
        String goal = memory.active(MemoryKind.GOAL).stream()
                .map(MemoryItem::text)
                .collect(Collectors.joining("\n"));
        String constraint = profile.systemConstraint() == null ? "" : profile.systemConstraint();
        return (goal + (constraint.isBlank() ? "" : "\n【系统约束】" + constraint)).strip();
    }

    /** 事实/废弃区：每条一行，带来源步号。 */
    private static String join(List<MemoryItem> items) {
        return items.stream()
                .map(item -> "[s" + item.stepIndex() + "] " + item.text())
                .collect(Collectors.joining("\n"));
    }

    /** 产物区：只给句柄与原始长度，并说明最近一步已展示的前缀长度。 */
    private static String artifacts(RunWorkingMemory memory, int lastShownChars) {
        String hint = lastShownChars > 0
                ? "；最近一步已展示前 " + lastShownChars + " 字，剩余正文见 agent_run_step，"
                        + "也可用 recall 动作按句柄回读"
                : "，正文见 agent_run_step；可用 recall 动作按句柄回读";
        return memory.activeNewest(MemoryKind.ARTIFACT).stream()
                .map(item -> "[s" + item.stepIndex() + "] " + item.memKey()
                        + "（原 " + item.originalChars() + " 字" + hint + "）")
                .collect(Collectors.joining("\n"));
    }

    /** 最近一步实际可展示的观察前缀长度；无步骤时为 0。 */
    private static int lastShownChars(List<RunWorkingMemory.RecentStep> recent) {
        if (recent.isEmpty()) {
            return 0;
        }
        RunWorkingMemory.RecentStep last = recent.get(recent.size() - 1);
        int budget = Math.max(0, LAST_STEP_MAX_CHARS - prefix(last).length());
        return Math.min(last.observation().length(), budget);
    }

    /** 单步观察块文本：步骤前缀 + 头部裁剪。 */
    private static String recentText(RunWorkingMemory.RecentStep step, int maxChars) {
        return prefix(step) + clip(step.observation(), maxChars);
    }

    /** 步骤行前缀，保持既有格式。 */
    private static String prefix(RunWorkingMemory.RecentStep step) {
        return "s" + step.index() + " [" + step.actionId() + "/" + step.status() + "] ";
    }

    /** 上一步意图：取最新一条假设。 */
    private static String plan(RunWorkingMemory memory) {
        List<MemoryItem> plans = memory.active(MemoryKind.HYPOTHESIS);
        return plans.isEmpty() ? "" : plans.get(plans.size() - 1).text();
    }

    /** 进度与重复动作提示，降低工作集下“看不到全量步骤”导致的空转。 */
    private static String progress(RunWorkingMemory memory) {
        List<RunWorkingMemory.RecentStep> recent = memory.recent();
        if (recent.isEmpty()) {
            return "";
        }
        RunWorkingMemory.RecentStep last = recent.get(recent.size() - 1);
        int same = 0;
        for (int index = recent.size() - 1; index >= 0; index--) {
            if (!recent.get(index).actionId().equals(last.actionId())) {
                break;
            }
            same++;
        }
        StringBuilder text = new StringBuilder()
                .append("已完成 ").append(last.index()).append(" 步；最近动作 ")
                .append(last.actionId()).append(" ×").append(same).append("。");
        if (same >= 2) {
            text.append("\n注意：同一动作已连续成功 ").append(same)
                    .append(" 次；若终态已满足请直接 finish=true，不要重复调用。");
        }
        return text.toString();
    }

    /** 只添加非空块。 */
    private static void add(List<ContextBlock> blocks, String slot, int priority,
                            int maxChars, String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        blocks.add(new ContextBlock(slot, ContextBlock.Role.USER,
                ContextBlock.Source.DERIVED, priority, maxChars, content));
    }

    /** 渲染成带分区标题的文本。 */
    private static String render(ContextBundle bundle, ContextBudgetPolicy policy) {
        StringBuilder text = new StringBuilder("【运行工作集｜预算 ")
                .append(policy.maxTotalChars()).append(" 字符】\n");
        String lastTitle = "";
        for (ContextBlock block : bundle.blocks()) {
            String title = title(block.slot());
            if (!title.equals(lastTitle)) {
                text.append("── ").append(title).append('\n');
                lastTitle = title;
            }
            text.append(block.content()).append('\n');
        }
        return text.toString();
    }

    /** 槽位到分区标题。 */
    private static String title(String slot) {
        return switch (slot) {
            case "run.goal" -> "目标与约束";
            case "run.facts" -> "已证实事实";
            case "run.artifacts" -> "产物引用";
            case "run.discarded" -> "已废弃";
            case "run.plan" -> "上一步意图";
            default -> "最近步骤";
        };
    }

    /** 头部裁剪。 */
    private static String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
