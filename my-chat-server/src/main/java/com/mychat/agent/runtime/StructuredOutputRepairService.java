package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 结构化输出解析与单次 Schema 修复服务。 */
@Component
public class StructuredOutputRepairService {

    private final ObjectMapper objectMapper;
    private final ChatClient chatClient;

    /** 注入 JSON 编解码器和无工具修复客户端。 */
    public StructuredOutputRepairService(
            ObjectMapper objectMapper,
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient) {
        this.objectMapper = objectMapper;
        this.chatClient = chatClient;
    }

    /** 优先直接解析，失败后让模型按目标类型修复一次。 */
    public <T> T parseOrRepair(String raw, Class<T> outputType, String schemaRules) {
        return parseOrRepair(raw, outputType, schemaRules, chatClient);
    }

    /** 指定修复用 ChatClient 的版本：结构化抽取可使用禁思考客户端，避免修复也被截断/空正文。 */
    public <T> T parseOrRepair(String raw, Class<T> outputType, String schemaRules, ChatClient repairClient) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("结构化输出为空");
        }
        try {
            return objectMapper.readValue(raw, outputType);
        } catch (Exception firstFailure) {
            ChatClient client = repairClient == null ? chatClient : repairClient;
            T repaired = client.prompt()
                    .system("""
                            你是 JSON Schema 修复器。只修复结构和字段类型，不新增事实。
                            证据引用、代码、价格、数量和评分不得凭空生成。
                            """)
                    .user("Schema 规则：\n" + schemaRules + "\n\n待修复 JSON：\n" + raw)
                    .call()
                    .entity(outputType);
            if (repaired == null) {
                throw new IllegalStateException(
                        "结构化输出修复失败: " + firstFailure.getMessage(), firstFailure);
            }
            return repaired;
        }
    }

    /**
     * 把一段自由文本/工具对话归纳成目标类型，并回传本次 usage。
     * <p>
     * 供 action 内部做「观察收成批次」；放在 runtime 是为了统一客户端与计量口径。
     */
    public <T> Distilled<T> distill(String transcript, Class<T> outputType, String schemaRules) {
        if (!StringUtils.hasText(transcript)) {
            throw new IllegalArgumentException("待归纳文本为空");
        }
        ResponseEntity<ChatResponse, T> response = chatClient.prompt()
                .system("""
                        你是结构化归纳器。只把给定对话里已经出现的结论收成目标 Schema，
                        不新增标的、价格、数量、评分或证据引用；没有可归纳内容时返回空集合。
                        """)
                .user("Schema 规则：\n" + schemaRules + "\n\n待归纳对话：\n" + transcript)
                .call()
                .responseEntity(outputType);
        T value = response.getEntity();
        if (value == null) {
            throw new IllegalStateException("结构化归纳失败：模型返回空载荷");
        }
        Usage usage = response.getResponse() == null || response.getResponse().getMetadata() == null
                ? null : response.getResponse().getMetadata().getUsage();
        String modelName = response.getResponse() == null
                || response.getResponse().getMetadata() == null
                || response.getResponse().getMetadata().getModel() == null
                ? "" : response.getResponse().getMetadata().getModel();
        return new Distilled<>(value,
                usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens(),
                usage == null || usage.getCompletionTokens() == null
                        ? 0 : usage.getCompletionTokens(),
                modelName);
    }

    /** 归纳结果与本次 usage。 */
    public record Distilled<T>(T value, int promptTokens, int completionTokens,
                               String modelName) {
    }
}
