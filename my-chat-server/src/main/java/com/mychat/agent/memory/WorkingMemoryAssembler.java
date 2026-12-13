package com.mychat.agent.memory;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.context.ContextAllocator;
import com.mychat.agent.context.ContextAssembler;
import com.mychat.agent.context.ContextBlock;
import com.mychat.agent.context.ContextBudgetPolicy;
import com.mychat.agent.context.ContextBudgetReport;
import com.mychat.agent.context.ContextBundle;
import com.mychat.agent.context.ContextItem;
import com.mychat.agent.context.ContextRenderer;
import com.mychat.agent.context.TokenBudget;
import com.mychat.agent.context.TokenEstimator;
import com.mychat.config.AgentContextProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 把运行工作记忆装配成 Planner 工作集文本；legacy 用字符预算，token 模式用上下文分配器。 */
@Component
public class WorkingMemoryAssembler {

    private static final int RECENT_MAX_CHARS = 700;

    /** 最新一步预算：让编排器直接看到最近一次 worker 答复主体，减少无谓 recall。 */
    private static final int LAST_STEP_MAX_CHARS = 3_000;

    private final ContextAssembler contextAssembler;
    private final AgentContextProperties contextProperties;
    private final TokenEstimator tokenEstimator;
    private final ContextAllocator contextAllocator;
    private final ContextRenderer contextRenderer;

    /** legacy 测试装配：只依赖字符装配器。 */
    public WorkingMemoryAssembler(ContextAssembler contextAssembler) {
        this(contextAssembler, (AgentContextProperties) null, null, null, null);
    }

    /** 生产装配：额外注入 token 预算与渲染组件；切片测试缺 bean 时自动回落 legacy。 */
    @Autowired
    public WorkingMemoryAssembler(ContextAssembler contextAssembler,
                                  org.springframework.beans.factory.ObjectProvider<AgentContextProperties> contextProperties,
                                  org.springframework.beans.factory.ObjectProvider<TokenEstimator> tokenEstimator,
                                  org.springframework.beans.factory.ObjectProvider<ContextAllocator> contextAllocator,
                                  org.springframework.beans.factory.ObjectProvider<ContextRenderer> contextRenderer) {
        this(contextAssembler, contextProperties.getIfAvailable(), tokenEstimator.getIfAvailable(),
                contextAllocator.getIfAvailable(), contextRenderer.getIfAvailable());
    }

    /** 内部装配：显式依赖，测试可直连。 */
    WorkingMemoryAssembler(ContextAssembler contextAssembler,
                                   AgentContextProperties contextProperties,
                                   TokenEstimator tokenEstimator,
                                   ContextAllocator contextAllocator,
                                   ContextRenderer contextRenderer) {
        this.contextAssembler = contextAssembler;
        this.contextProperties = contextProperties;
        this.tokenEstimator = tokenEstimator;
        this.contextAllocator = contextAllocator;
        this.contextRenderer = contextRenderer;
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
        return assemble(runContext, profile, memory, nextStepIndex, policy, tailSteps, "");
    }

    /**
     * 装配工作集，并用计划账本替换「上一步意图」区。
     * <p>
     * 账本为空时与旧行为完全一致；只有元认知产出了账本才改变 run.plan 的内容与预算。
     */
    public WorkingSet assemble(AgentRunContext runContext, AgentScenarioProfile profile,
                               RunWorkingMemory memory, int nextStepIndex,
                               ContextBudgetPolicy policy, int tailSteps, String planText) {
        if (tokenMode(profile)) {
            return assembleTokens(profile, memory, nextStepIndex, tailSteps, planText);
        }
        List<ContextBlock> blocks = new ArrayList<>();
        add(blocks, "run.goal", 100, 900, goal(profile, memory));
        add(blocks, "run.facts", 90, 1_400, join(memory.activeNewest(MemoryKind.FACT)));
        List<RunWorkingMemory.RecentStep> recent = memory.recent();
        if (tailSteps > 0 && recent.size() > tailSteps) {
            recent = recent.subList(recent.size() - tailSteps, recent.size());
        }
        add(blocks, "run.artifacts", 85, 900, artifacts(memory, lastShownChars(recent)));
        boolean hasLedger = planText != null && !planText.isBlank();
        add(blocks, "run.plan", 80, hasLedger ? 600 : 300,
                hasLedger ? planText : plan(memory));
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

    /** token 模式是否启用（按 mode + 场景白名单）。 */
    private boolean tokenMode(AgentScenarioProfile profile) {
        if (contextProperties == null || tokenEstimator == null
                || contextAllocator == null || contextRenderer == null
                || "legacy".equalsIgnoreCase(contextProperties.getMode())) {
            return false;
        }
        java.util.Set<String> scenarios = contextProperties.getScenarios();
        return scenarios == null || scenarios.isEmpty()
                || (profile != null && profile.scenarioId() != null
                && scenarios.contains(profile.scenarioId().name()));
    }

    /** 用 token 预算装配：目标/事实/产物/计划/最近步骤全部变成 ContextItem，由分配器压缩取舍。 */
    private WorkingSet assembleTokens(AgentScenarioProfile profile, RunWorkingMemory memory,
                                      int nextStepIndex, int tailSteps, String planText) {
        List<ContextItem> items = new ArrayList<>();
        java.util.Set<String> seenText = new java.util.HashSet<>();
        items.add(ContextItem.of("run.goal", ContextItem.Kind.GOAL, 100, goal(profile, memory)));
        for (MemoryItem fact : memory.activeNewest(MemoryKind.FACT)) {
            if (!seenText.add(fact.text())) {
                continue;
            }
            items.add(new ContextItem(fact.memKey(), ContextItem.Kind.CLAIM,
                    ContextBlock.Role.USER, "memory", 90, 0, fact.text(), null,
                    ContextItem.Trust.DIRECT, fact.stepIndex()));
        }
        List<RunWorkingMemory.RecentStep> recent = memory.recent();
        if (tailSteps > 0 && recent.size() > tailSteps) {
            recent = recent.subList(recent.size() - tailSteps, recent.size());
        }
        // 最近步骤有全文观察，优先于产物区的摘要；同一步骤不再重复注入产物摘要
        java.util.Set<Integer> recentSteps = recent.stream()
                .map(RunWorkingMemory.RecentStep::index)
                .collect(java.util.stream.Collectors.toSet());
        for (MemoryItem artifact : memory.activeNewest(MemoryKind.ARTIFACT)) {
            if (recentSteps.contains(artifact.stepIndex())
                    || !seenText.add(artifact.text())) {
                continue;
            }
            items.add(new ContextItem(artifact.memKey(), ContextItem.Kind.EVIDENCE,
                    ContextBlock.Role.USER, "artifact", 85, 0, artifact.text(),
                    artifact.memKey(), ContextItem.Trust.DIRECT, artifact.stepIndex()));
        }
        if (StringUtils.hasText(planText)) {
            items.add(ContextItem.of("run.plan", ContextItem.Kind.TODO, 80, planText));
        } else if (StringUtils.hasText(plan(memory))) {
            items.add(ContextItem.of("run.plan", ContextItem.Kind.TODO, 80, plan(memory)));
        }
        if (StringUtils.hasText(progress(memory))) {
            items.add(ContextItem.of("run.progress", ContextItem.Kind.TODO, 78, progress(memory)));
        }
        String discarded = join(memory.itemsNewest(MemoryKind.DISCARDED));
        if (StringUtils.hasText(discarded)) {
            items.add(ContextItem.of("run.discarded", ContextItem.Kind.ERROR, 70, discarded));
        }
        for (RunWorkingMemory.RecentStep step : recent) {
            if (!seenText.add(step.observation())) {
                continue;
            }
            int age = Math.max(0, nextStepIndex - step.index());
            int priority = Math.max(1, 75 - age);
            items.add(new ContextItem("run.recent." + step.index(), ContextItem.Kind.EVIDENCE,
                    ContextBlock.Role.USER, step.actionId(), priority, 0,
                    prefix(step) + step.observation(), "art:s" + step.index(),
                    ContextItem.Trust.DIRECT, step.index()));
        }
        ContextAllocator.Allocation allocation =
                contextAllocator.allocate(items, budgetFor(profile), tokenEstimator);
        String text = contextRenderer.render(allocation.retained());
        TokenBudget budget = budgetFor(profile);
        return new WorkingSet(text, report(items, allocation), fingerprint(text),
                text.length(), allocation.usedTokens(), budget.inputBudget());
    }

    /** 场景预算：显式 input budget 覆盖时换算回 window。 */
    private TokenBudget budgetFor(AgentScenarioProfile profile) {
        TokenBudget base = contextProperties.toTokenBudget();
        String scenario = profile == null || profile.scenarioId() == null
                ? "" : profile.scenarioId().name();
        Integer override = contextProperties.getScenarioBudgets().get(scenario);
        if (override == null) {
            return base;
        }
        return new TokenBudget(override + base.outputReserve() + base.safetyMargin(),
                base.outputReserve(), base.safetyMargin(), base.tierRatios());
    }

    /** 把分配结果换算成字符口径的预算报告，保持既有诊断字段可用。 */
    private static ContextBudgetReport report(List<ContextItem> items,
                                              ContextAllocator.Allocation allocation) {
        Map<String, Integer> retainedChars = new LinkedHashMap<>();
        for (ContextItem item : allocation.retained()) {
            retainedChars.put(item.id(), item.content().length());
        }
        List<ContextBudgetReport.Entry> entries = new ArrayList<>();
        int original = 0;
        int retained = 0;
        for (ContextItem item : items) {
            if (item.content().isBlank()) {
                continue;
            }
            int orig = item.content().length();
            int keep = retainedChars.getOrDefault(item.id(), 0);
            original += orig;
            retained += keep;
            entries.add(new ContextBudgetReport.Entry(item.id(), orig, keep, keep < orig,
                    keep == 0 ? "DROPPED" : keep < orig ? "COMPRESSED" : ""));
        }
        return new ContextBudgetReport(original, retained, entries);
    }

    /** 渲染文本指纹。 */
    private static String fingerprint(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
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
