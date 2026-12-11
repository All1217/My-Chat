package com.mychat.service.agent;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.runtime.AgentRuntime;
import com.mychat.agent.trace.AgentProgressHub;
import com.mychat.common.ChatStreamEvent;
import com.mychat.config.AgentBudgetProperties;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnEmitter;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 正式主聊天到通用 AgentRuntime 的适配服务。 */
@Service
public class MainChatRuntimeService {

    private final AgentRuntime runtime;
    private final AgentProgressHub progressHub;
    private final AgentBudgetProperties budget;

    /** 注入 Runtime、实时公开进度桥与预算配置。 */
    public MainChatRuntimeService(AgentRuntime runtime, AgentProgressHub progressHub,
                                  AgentBudgetProperties budget) {
        this.runtime = runtime;
        this.progressHub = progressHub;
        this.budget = budget;
    }

    /** 运行 MAIN_CHAT，并同步推送公开步骤事件。 */
    public AgentRunResult run(ChatTurnContext ctx) {
        if (ctx.getRunContext() == null || ctx.getContextBundle() == null) {
            throw new IllegalStateException("MAIN_CHAT ContextBundle 尚未装配");
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("contextText", ctx.getRenderedContext());
        parameters.put("contextFingerprint", ctx.getContextBundle().fingerprint());
        if (ctx.getContextTokens() > 0) {
            parameters.put("contextTokens", ctx.getContextTokens());
            parameters.put("contextTokenBudget", ctx.getContextTokenBudget());
        }
        parameters.put("maxDurationMs", budget.getMaxDurationMs());
        parameters.put("maxTokens", budget.getMaxTokens());
        parameters.put("enforceTokens", budget.isEnforceTokens());
        AgentRunRequest request = new AgentRunRequest(
                ctx.getOriginalPrompt(), ctx.getRunContext(), parameters);
        try (AutoCloseable ignored = progressHub.register(
                ctx.getRunContext().runId(),
                event -> ChatTurnEmitter.emit(
                        ctx, ChatStreamEvent.publicProgress(ctx.getTurnId(), ctx.getSeq(), event)))) {
            return runtime.run(request);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("关闭 Agent 进度桥失败", exception);
        }
    }

}
