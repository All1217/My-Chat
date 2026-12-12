package com.mychat.config;

import com.mychat.entity.po.LlmModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * 按目录行构建 OpenAiChatModel（Spring AI 2.0：options 上设 baseUrl / apiKey / model）。
 * <p>
 * 思考（reasoning）的请求参数由 {@link ReasoningRequestPolicy} 按 provider 决定，
 * 不再在代码里写死 {@code thinking: disabled}。
 */
@Component
public class ChatModelFactory {

    private final OpenAiChatModel baseChatModel;
    private final OpenAiApiKeyResolver apiKeyResolver;
    private final AgentReasoningProperties reasoning;

    /** YAML 自动配置的基座，用于兜底和复用 extra-body / 超时。 */
    public ChatModelFactory(OpenAiChatModel baseChatModel, OpenAiApiKeyResolver apiKeyResolver,
                            AgentReasoningProperties reasoning) {
        this.baseChatModel = baseChatModel;
        this.apiKeyResolver = apiKeyResolver;
        this.reasoning = reasoning;
    }

    /** 返回 YAML 基座模型，表空或种子未就绪时兜底。 */
    public OpenAiChatModel baseModel() {
        return baseChatModel;
    }

    /** 用目录行的 url / key / model 新建一个 ChatModel；key 留空则解析环境变量 / YAML。 */
    public OpenAiChatModel build(LlmModel model) {
        return OpenAiChatModel.builder()
                .options(buildOptions(model))
                .build();
    }

    /** 写入连接参数、生成上限与思考开关，并尽量保留 YAML 的 extra-body。 */
    private OpenAiChatOptions buildOptions(LlmModel model) {
        OpenAiChatOptions base = baseChatModel.getOptions();
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder()
                .baseUrl(model.getBaseUrl())
                .apiKey(apiKeyResolver.resolve(model.getApiKey()))
                .model(model.getModelId())
                .maxTokens(model.getMaxTokens());
        if (base != null && base.getTimeout() != null) {
            builder.timeout(base.getTimeout());
        } else {
            builder.timeout(Duration.ofMinutes(10));
        }
        Map<String, Object> baseExtraBody = base != null ? base.getExtraBody() : null;
        builder.extraBody(ReasoningRequestPolicy.extraBody(
                model.getProvider(), baseExtraBody, reasoning.isEnabled()));
        String effort = ReasoningRequestPolicy.reasoningEffort(
                model.getProvider(), model.getModelId(), reasoning.isEnabled());
        if (effort != null) {
            builder.reasoningEffort(effort);
        }
        return builder.build();
    }
}
