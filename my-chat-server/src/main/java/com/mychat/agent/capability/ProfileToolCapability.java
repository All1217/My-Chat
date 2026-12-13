package com.mychat.agent.capability;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.runtime.ScenarioProfileRegistry;
import com.mychat.agent.tool.ChatClientProfileFactory;
import com.mychat.agent.tool.ToolInvocationContext;
import com.mychat.apps.papertrade.audit.AgentToolAuditContext;
import org.springframework.ai.chat.client.advisor.api.MemoryAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 使用 Profile 与动作工具交集执行受限模型调用。 */
@Component
public class ProfileToolCapability {

    /**
     * worker 答复上限：必须落在编排器「最新一步」预算（3000 字）内，
     * 否则编排器只能靠 recall 反复回读，实测会耗光步预算。
     */
    static final int MAX_WORKER_REPLY_CHARS = 3_000;

    private final ChatClientProfileFactory clientFactory;
    private final ScenarioProfileRegistry profileRegistry;

    /** 注入 Profile 客户端工厂和注册表。 */
    public ProfileToolCapability(
            ChatClientProfileFactory clientFactory,
            ScenarioProfileRegistry profileRegistry) {
        this.clientFactory = clientFactory;
        this.profileRegistry = profileRegistry;
    }

    /** 在独立临时 Memory 中执行受限工具任务，并回传正文与 usage。 */
    public WorkerReply execute(
            AgentScenarioId scenarioId,
            AgentRunRequest request,
            String message,
            Set<String> actionTools,
            int stepIndex) {
        return execute(scenarioId, request, message, actionTools, stepIndex, "");
    }

    /**
     * 同上，但允许指定模型 id。
     * <p>
     * 用于需要与主 Agent 不同模型的独立角色（如审单员），空值表示沿用默认模型。
     */
    public WorkerReply execute(
            AgentScenarioId scenarioId,
            AgentRunRequest request,
            String message,
            Set<String> actionTools,
            int stepIndex,
            String modelId) {
        // 标记 Agent 工具链，供写库 AOP 审计与工具计数
        AgentToolAuditContext.enter(scenarioId, request.context().runId());
        ToolInvocationContext.enter(request.context().runId(), stepIndex);
        try {
            ChatClient.ChatClientRequestSpec prompt = clientFactory.create(
                            profileRegistry.require(scenarioId), actionTools, modelId)
                    .prompt()
                    .user(message)
                    .advisors(advisor -> advisor.param(
                            MemoryAdvisor.CONVERSATION_ID,
                            "agent:" + request.context().runId()));
            if (StringUtils.hasText(request.context().workDir())) {
                prompt.toolContext(Map.of("workDir", request.context().workDir()));
            }
            ChatResponse response = prompt.call().chatResponse();
            String content = response == null || response.getResult() == null
                    || response.getResult().getOutput() == null
                    ? "" : response.getResult().getOutput().getText();
            Usage usage = response == null || response.getMetadata() == null
                    ? null : response.getMetadata().getUsage();
            int promptTokens = usage == null || usage.getPromptTokens() == null
                    ? 0 : usage.getPromptTokens();
            int completionTokens = usage == null || usage.getCompletionTokens() == null
                    ? 0 : usage.getCompletionTokens();
            String modelName = response == null || response.getMetadata() == null
                    || response.getMetadata().getModel() == null
                    ? "" : response.getMetadata().getModel();
            // 仅主聊天编排受工作集预算约束；paper 链路的 worker 答复可能被结构化解析，不能截断
            String reply = scenarioId == AgentScenarioId.MAIN_CHAT ? capReply(content) : content;
            return new WorkerReply(reply,
                    promptTokens, completionTokens, modelName,
                    ToolInvocationContext.count(), ToolInvocationContext.names());
        } finally {
            ToolInvocationContext.clear();
            AgentToolAuditContext.clear();
        }
    }

    /**
     * 截断超长 worker 答复，让观察能完整进编排器工作集。
     * 标记里明确「可再发起一次更聚焦检索」，避免模型把截断误当成数据不存在。
     */
    static String capReply(String content) {
        if (content == null) {
            return "";
        }
        if (content.length() <= MAX_WORKER_REPLY_CHARS) {
            return content;
        }
        String marker = "\n…（答复超过 " + MAX_WORKER_REPLY_CHARS
                + " 字已截断；如需更多细节，请发起一次更聚焦的检索）";
        int keep = Math.max(0, MAX_WORKER_REPLY_CHARS - marker.length());
        return content.substring(0, keep) + marker;
    }

    /** Worker 调用结果：正文 + usage + 工具调用摘要。 */
    public record WorkerReply(
            String content,
            int promptTokens,
            int completionTokens,
            String modelName,
            int toolCalls,
            List<String> toolNames) {

        /** 固化可空字段。 */
        public WorkerReply {
            content = content == null ? "" : content;
            modelName = modelName == null ? "" : modelName;
            toolNames = toolNames == null ? List.of() : List.copyOf(toolNames);
        }

        /** 生成动作步骤的统一元数据。 */
        public Map<String, Object> metadata(String toolName) {
            return Map.of(
                    "toolCalls", toolCalls,
                    "toolName", toolName,
                    "toolNames", toolNames,
                    "promptTokens", promptTokens,
                    "completionTokens", completionTokens,
                    "tokenUsage", promptTokens + completionTokens,
                    "modelName", modelName);
        }
    }
}
