package com.mychat.apps.roleplay.agent;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.safety.GuardVerdict;
import com.mychat.apps.roleplay.safety.RoleplayOutputGuard;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/** ROLEPLAY 的无工具角色对话动作；历史由上下文装配器注入，写库统一交给 Finalizer。 */
@Component
public class RoleplayReplyActionHandler implements AgentActionHandler {

    private final ChatClient chatClient;
    private final RoleplayOutputGuard outputGuard;
    private final RoleplayEventService eventService;

    /** 注入无工具客户端、输出 guard 与事件账本。 */
    public RoleplayReplyActionHandler(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            RoleplayOutputGuard outputGuard,
            RoleplayEventService eventService) {
        this.chatClient = chatClient;
        this.outputGuard = outputGuard;
        this.eventService = eventService;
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
        String content = chatClient.prompt()
                .system(system)
                .user(user)
                .call()
                .content();

        RoleplayOutputGuard.GuardedText guarded = outputGuard.sanitize(content);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("toolCalls", 0);
        metadata.put("memoryScope", "isolated");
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
