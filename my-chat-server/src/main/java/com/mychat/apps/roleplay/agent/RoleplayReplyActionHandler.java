package com.mychat.apps.roleplay.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.safety.GuardVerdict;
import com.mychat.apps.roleplay.safety.RoleplayOutputGuard;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ROLEPLAY 的无工具角色对话动作；历史由上下文装配器注入，写库统一交给 Finalizer。
 * <p>step metadata 记录本轮 Worker token 与接地事实（检索/世界书/引用/guard），供评估与诊断使用。
 */
@Component
public class RoleplayReplyActionHandler implements AgentActionHandler {

    private final ChatClient chatClient;
    private final RoleplayOutputGuard outputGuard;
    private final RoleplayEventService eventService;
    private final ObjectMapper objectMapper;

    /** 注入无工具客户端、输出 guard、事件账本与 JSON 编解码。 */
    public RoleplayReplyActionHandler(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            RoleplayOutputGuard outputGuard,
            RoleplayEventService eventService,
            ObjectMapper objectMapper) {
        this.chatClient = chatClient;
        this.outputGuard = outputGuard;
        this.eventService = eventService;
        this.objectMapper = objectMapper;
    }

    /** 返回无副作用角色扮演动作。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "roleplay",
                "按指定角色设定进行对话",
                "{\"message\":\"string\"}",
                "text",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 用装配好的角色上下文生成回复，再过输出 guard。 */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String system = String.valueOf(request.parameters().getOrDefault(
                "contextText",
                "你正在进行角色扮演。始终保持角色设定，不调用任何工具，不跳出角色。"));
        String user = StringUtils.hasText(request.input())
                ? request.input() : decision.instruction();
        ChatResponse response = chatClient.prompt()
                .system(system)
                .user(user)
                .call()
                .chatResponse();
        String content = response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                ? "" : response.getResult().getOutput().getText();
        String modelName = response == null || response.getMetadata() == null
                || response.getMetadata().getModel() == null
                ? "" : response.getMetadata().getModel();
        Usage usage = response == null || response.getMetadata() == null
                ? null : response.getMetadata().getUsage();
        int promptTokens = usage == null || usage.getPromptTokens() == null
                ? 0 : usage.getPromptTokens();
        int completionTokens = usage == null || usage.getCompletionTokens() == null
                ? 0 : usage.getCompletionTokens();

        RoleplayOutputGuard.GuardedText guarded = outputGuard.sanitize(content);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("toolCalls", 0);
        metadata.put("memoryScope", "isolated");
        // 修复 Worker 漏计：Planner 以外的角色回复模型调用也计入本轮 token 账本
        metadata.put("promptTokens", promptTokens);
        metadata.put("completionTokens", completionTokens);
        metadata.put("tokenUsage", promptTokens + completionTokens);
        metadata.put("modelName", modelName);
        appendGrounding(request, metadata);
        if (guarded.verdict() != null) {
            GuardVerdict verdict = guarded.verdict();
            metadata.put("guardrailRule", verdict.rule());
            metadata.put("guardrailStage", verdict.stage());
            recordGuard(request, verdict);
        }
        return new AgentStepResult(
                stepIndex, "roleplay", AgentStepResult.Status.SUCCEEDED,
                guarded.text(), null, metadata);
    }

    /** 把上下文装配器带来的本轮接地事实并入 step metadata；解析失败不影响回复。 */
    @SuppressWarnings("unchecked")
    private void appendGrounding(AgentRunRequest request, Map<String, Object> metadata) {
        String raw = request.context() == null || request.context().metadata() == null
                ? null : request.context().metadata().get("roleplayGrounding");
        if (!StringUtils.hasText(raw)) {
            return;
        }
        try {
            Map<String, Object> grounding = objectMapper.readValue(raw, Map.class);
            int knowledgeHits = grounding.get("knowledgeHits") instanceof Number number
                    ? number.intValue() : 0;
            int loreHits = grounding.get("loreHits") instanceof Number number
                    ? number.intValue() : 0;
            int filteredCount = grounding.get("filteredCount") instanceof Number number
                    ? number.intValue() : 0;
            Object citations = grounding.get("citations");
            int citationCount = citations instanceof List<?> list ? list.size() : 0;
            metadata.put("groundingKnowledgeHits", knowledgeHits);
            metadata.put("groundingLoreHits", loreHits);
            metadata.put("groundingFilteredCount", filteredCount);
            metadata.put("groundingCitationsCount", citationCount);
            if (citations instanceof List<?> list && !list.isEmpty()) {
                metadata.put("citations", citations);
            }
        } catch (Exception exception) {
            // 接地事实解析失败只影响展示，不影响角色回复
        }
    }

    /** 输出 guard 命中写入事件账本；失败不影响回复。 */
    private void recordGuard(AgentRunRequest request, GuardVerdict verdict) {
        try {
            String sessionId = request.context().businessRef();
            if (StringUtils.hasText(sessionId)) {
                eventService.record(sessionId, RoleplayEventService.GUARDRAIL_OUTPUT, null,
                        Map.of("rule", verdict.rule(), "matched", verdict.matched(),
                                "message", verdict.message()));
            }
        } catch (Exception ignored) {
            // 账本失败不影响已安全化的回复
        }
    }
}
