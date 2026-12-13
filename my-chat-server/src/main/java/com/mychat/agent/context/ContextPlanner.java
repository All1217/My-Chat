package com.mychat.agent.context;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.memory.RunWorkingMemory;
import com.mychat.agent.memory.WorkingMemoryAssembler;
import com.mychat.agent.memory.WorkingMemoryStore;
import com.mychat.agent.memory.WorkingSet;
import com.mychat.agent.runtime.AgentDecisionContext;
import com.mychat.agent.runtime.LegacyStepFormatter;
import com.mychat.config.AgentMemoryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 决定本次决策 prompt 用哪份上下文：legacy 原文、工作集投影，或影子对照。
 * <p>
 * 从 {@code StructuredDecisionEngine} 拆出：决策器只消费 {@link Plan}，不再关心记忆装配、
 * token 账本与降级开关。异常一律 fail-open 回 legacy。
 */
public class ContextPlanner {

    private static final Logger log = LoggerFactory.getLogger(ContextPlanner.class);

    private final AgentMemoryProperties memoryProperties;
    private final WorkingMemoryStore memoryStore;
    private final WorkingMemoryAssembler memoryAssembler;

    /** 注入记忆配置、运行记忆存储与工作集装配器；任一为空即只走 legacy。 */
    public ContextPlanner(AgentMemoryProperties memoryProperties, WorkingMemoryStore memoryStore,
                          WorkingMemoryAssembler memoryAssembler) {
        this.memoryProperties = memoryProperties;
        this.memoryStore = memoryStore;
        this.memoryAssembler = memoryAssembler;
    }

    /** 本次发送的上下文与步骤文本，附账本；workerBrief 仅工作集模式非空。 */
    public record Plan(String context, String steps, Map<String, Object> metadata,
                       String workerBrief) {
    }

    /** 装配结果：工作集或空/降级。 */
    private record BuildResult(WorkingSet set, boolean degraded) {
    }

    /** 按配置决定本次 prompt 用 legacy、shadow 还是工作集。 */
    public Plan plan(AgentDecisionContext context) {
        String legacyContext = modelContext(context);
        String legacySteps = LegacyStepFormatter.format(context.completedSteps());
        int legacyChars = legacyContext.length() + legacySteps.length();
        if (memoryProperties == null || memoryStore == null || memoryAssembler == null) {
            return legacyView(context, legacyContext, legacySteps, legacyChars);
        }
        boolean workingSet = memoryProperties.useWorkingSet(context.profile().scenarioId())
                && (!memoryProperties.isFirstStepFull() || context.nextStepIndex() > 1);
        boolean shadow = memoryProperties.useShadow(context.profile().scenarioId());
        if (!workingSet && !shadow) {
            return legacyView(context, legacyContext, legacySteps, legacyChars);
        }
        BuildResult built = buildWorkingSet(context);
        if (built.set() == null) {
            Plan legacy = legacyView(context, legacyContext, legacySteps, legacyChars);
            Map<String, Object> metadata = new LinkedHashMap<>(legacy.metadata());
            if (!built.degraded()) {
                metadata.put("memoryEmpty", true);
            }
            return new Plan(legacyContext, legacySteps, metadata, null);
        }
        WorkingSet working = built.set();
        if (workingSet) {
            String steps = "（步骤已并入运行工作集）";
            return new Plan(working.text(), steps,
                    metadata("working-set", working.text().length() + steps.length(),
                            working.text().length(), legacyChars, false, working),
                    working.text());
        }
        return new Plan(legacyContext, legacySteps,
                metadata("shadow", legacyChars, working.text().length(), legacyChars,
                        false, working), null);
    }

    /** 装配工作集；空记忆返回空结果（非降级），装配失败返回 degraded。 */
    private BuildResult buildWorkingSet(AgentDecisionContext context) {
        try {
            String runId = context.request().context().runId();
            RunWorkingMemory memory = memoryStore.load(runId);
            if (memory.size() == 0 && memory.recent().isEmpty()) {
                return new BuildResult(null, false);
            }
            if (memory.recent().isEmpty()) {
                rebuildRecent(memory, context.completedSteps(), memoryProperties.getTailSteps());
            }
            WorkingSet set = memoryAssembler.assemble(
                    context.request().context(), context.profile(), memory,
                    context.nextStepIndex(),
                    ContextBudgetPolicy.workingMemory(
                            memoryProperties.budgetFor(context.profile().scenarioId())),
                    memoryProperties.getTailSteps(),
                    context.planLedger());
            return new BuildResult(set, false);
        } catch (RuntimeException exception) {
            log.warn("装配运行工作集失败，回落 legacy: {}", exception.getMessage());
            return new BuildResult(null, true);
        }
    }

    /** 恢复/驱逐后用 completedSteps 重建最近窗口，避免 resume 后少一截。 */
    private static void rebuildRecent(RunWorkingMemory memory, List<AgentStepResult> completedSteps,
                                      int tailSteps) {
        if (completedSteps == null || completedSteps.isEmpty()) {
            return;
        }
        int limit = Math.max(1, tailSteps);
        int from = Math.max(0, completedSteps.size() - limit);
        for (int index = from; index < completedSteps.size(); index++) {
            AgentStepResult step = completedSteps.get(index);
            memory.addRecent(new RunWorkingMemory.RecentStep(step.index(), step.actionId(),
                    step.status().name(), step.observation()));
        }
    }

    /** legacy 视图 + 主聊天首步 token 账本（由 Assembly 通过 request.parameters 传入）。 */
    private Plan legacyView(AgentDecisionContext context, String ctx, String steps, int chars) {
        Map<String, Object> metadata = new LinkedHashMap<>(
                metadata("legacy", chars, 0, chars, false));
        Object tokens = context.request().parameters().get("contextTokens");
        Object budget = context.request().parameters().get("contextTokenBudget");
        if (tokens instanceof Number number) {
            metadata.put("plannerTokens", number.intValue());
        }
        if (budget instanceof Number number) {
            metadata.put("plannerTokenBudget", number.intValue());
        }
        return new Plan(ctx, steps, metadata, null);
    }

    /** 账本只记长度、裁剪原因与指纹，不记正文。 */
    private static Map<String, Object> metadata(String mode, int plannerChars, int workingChars,
                                                int legacyChars, boolean degraded) {
        return metadata(mode, plannerChars, workingChars, legacyChars, degraded, null);
    }

    /** 带工作集诊断的账本。 */
    private static Map<String, Object> metadata(String mode, int plannerChars, int workingChars,
                                                int legacyChars, boolean degraded,
                                                WorkingSet working) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("memoryMode", mode);
        metadata.put("plannerChars", plannerChars);
        metadata.put("plannerWorkingChars", workingChars);
        metadata.put("plannerLegacyChars", legacyChars);
        if (working != null) {
            metadata.put("memoryFingerprint", working.fingerprint());
            metadata.put("memoryOriginalChars", working.budgetReport().originalChars());
            metadata.put("memoryRetainedChars", working.budgetReport().retainedChars());
            String truncated = working.budgetReport().entries().stream()
                    .filter(entry -> entry.truncated())
                    .map(entry -> entry.slot())
                    .distinct()
                    .collect(java.util.stream.Collectors.joining(","));
            if (!truncated.isBlank()) {
                metadata.put("memoryTruncatedSlots", truncated);
            }
            if (working.budgetReport().originalChars() > 0) {
                metadata.put("compressionRatio", Math.round(
                        (double) working.budgetReport().retainedChars()
                                / working.budgetReport().originalChars() * 1000.0) / 1000.0);
                metadata.put("compressionStrategy", "tail-aware");
            }
            // token 口径：字符字段保留兼容，新增 token 预算/占用便于监测
            if (working.tokens() > 0) {
                metadata.put("plannerTokens", working.tokens());
                metadata.put("plannerTokenBudget", working.tokenBudget());
            }
        }
        if (degraded) {
            metadata.put("memoryDegraded", true);
        }
        return metadata;
    }

    /** 优先使用 ContextBundle 渲染文本，Demo 请求回退原始 input。 */
    private static String modelContext(AgentDecisionContext context) {
        Object rendered = context.request().parameters().get("contextText");
        return rendered != null && !String.valueOf(rendered).isBlank()
                ? String.valueOf(rendered)
                : context.request().input();
    }
}
