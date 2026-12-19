package com.mychat.apps.roleplay.creation.workspace;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import com.mychat.config.ChatModelFactory;
import com.mychat.entity.po.LlmModel;
import com.mychat.mapper.LlmModelMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * 角色生成专用结构化客户端。
 * <p>与聊天/Agent 的思考模式隔离：强制关闭思考、使用独立输出上限、不挂思考披露/大日志 Advisor；
 * 并用全局信号量限制并发 LLM 调用，避免多个导入任务同时放大请求。</p>
 */
@Slf4j
@Component
public class RoleplayWorkspaceStructuredClient {

    public static final String ROLE_MAP = "map";
    public static final String ROLE_REDUCE = "reduce";
    public static final String ROLE_REVIEW = "review";

    private final LlmModelMapper llmModelMapper;
    private final ChatModelFactory chatModelFactory;
    private final StructuredOutputRepairService repairService;
    private final RoleplayWorkspaceProperties properties;
    private final Semaphore llmSemaphore;
    private final Map<String, ChatClient> clientCache = new ConcurrentHashMap<>();

    /** 注入模型目录、模型工厂、结构化修复、配置与全局并发信号量。 */
    public RoleplayWorkspaceStructuredClient(LlmModelMapper llmModelMapper,
                                             ChatModelFactory chatModelFactory,
                                             StructuredOutputRepairService repairService,
                                             RoleplayWorkspaceProperties properties) {
        this.llmModelMapper = llmModelMapper;
        this.chatModelFactory = chatModelFactory;
        this.repairService = repairService;
        this.properties = properties;
        this.llmSemaphore = new Semaphore(Math.max(1, properties.getGlobalLlmConcurrency()), true);
    }

    /** 调用结构化抽取并解析/修复 JSON；空正文/截断抛出不可盲目重试的专用异常。 */
    public <T> T callAndParse(String role, String system, String user, Class<T> type, String schema) {
        ChatClient client = clientFor(role);
        ModelCall call = callText(client, role, system, user);
        if (!StringUtils.hasText(call.text())) {
            throw new RoleplayWorkspaceModelOutputException(
                    "模型输出为空或非文本（role=" + role + ", model=" + call.model()
                            + ", finishReason=" + call.finishReason() + ", completionTokens="
                            + call.completionTokens() + "）",
                    true, call.finishReason(), call.promptTokens(), call.completionTokens(), call.model());
        }
        try {
            return repairService.parseOrRepair(call.text(), type, schema, client);
        } catch (RoleplayWorkspaceModelOutputException exception) {
            throw exception;
        }
    }

    /** 执行一次普通（非思考）模型调用并提取正文/元数据；全局信号量限制并发。 */
    private ModelCall callText(ChatClient client, String role, String system, String user) {
        boolean acquired = false;
        try {
            llmSemaphore.acquire();
            acquired = true;
            ChatResponse response = client.prompt().system(system).user(user).call().chatResponse();
            String text = "";
            String finishReason = "";
            if (response != null && response.getResult() != null
                    && response.getResult().getOutput() != null
                    && response.getResult().getOutput().getText() != null) {
                text = response.getResult().getOutput().getText();
            }
            if (response != null && response.getResult() != null) {
                ChatGenerationMetadata metadata = response.getResult().getMetadata();
                if (metadata != null && metadata.getFinishReason() != null) {
                    finishReason = metadata.getFinishReason();
                }
            }
            int promptTokens = 0;
            int completionTokens = 0;
            String model = "";
            ChatResponseMetadata metadata = response == null ? null : response.getMetadata();
            if (metadata != null) {
                Usage usage = metadata.getUsage();
                if (usage != null) {
                    promptTokens = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
                }
                model = metadata.getModel() == null ? "" : metadata.getModel();
            }
            boolean truncated = isTruncatedFinish(finishReason);
            if (truncated) {
                throw new RoleplayWorkspaceModelOutputException(
                        "模型输出被截断（role=" + role + ", model=" + model + ", finishReason="
                                + finishReason + ", completionTokens=" + completionTokens + "）",
                        true, finishReason, promptTokens, completionTokens, model);
            }
            log.debug("结构化调用完成 role={} model={} finish={} promptTokens={} completionTokens={} textChars={}",
                    role, model, finishReason, promptTokens, completionTokens, text.length());
            return new ModelCall(text, finishReason, promptTokens, completionTokens, model);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("结构化模型调用被中断", exception);
        } finally {
            if (acquired) {
                llmSemaphore.release();
            }
        }
    }

    /** 选择角色对应的 ChatClient：按配置模型 ID 或默认目录行，关闭思考并覆盖输出上限。 */
    ChatClient clientFor(String role) {
        String modelId = switch (role) {
            case ROLE_MAP -> properties.getSummaryModelId();
            case ROLE_REVIEW -> properties.getReviewerModelId();
            default -> properties.getReduceModelId();
        };
        LlmModel model = resolveModel(modelId);
        if (model == null) {
            return clientCache.computeIfAbsent("base", key ->
                    ChatClient.builder(chatModelFactory.baseModel()).build());
        }
        String cacheKey = String.join("|", StringUtils.hasText(model.getId()) ? model.getId() : "no-id",
                String.valueOf(model.getUpdatedAt()), String.valueOf(properties.getStructuredMaxTokens()));
        return clientCache.computeIfAbsent(cacheKey, key -> {
            int maxTokens = properties.getStructuredMaxTokens() > 0
                    ? properties.getStructuredMaxTokens()
                    : (model.getMaxTokens() == null ? 8192 : model.getMaxTokens());
            return ChatClient.builder(chatModelFactory.build(model, false, maxTokens)).build();
        });
    }

    /** 解析模型目录：指定 ID（启用）优先，否则默认启用行。 */
    private LlmModel resolveModel(String modelId) {
        try {
            if (StringUtils.hasText(modelId)) {
                LlmModel row = llmModelMapper.selectById(modelId.trim());
                if (row != null && Boolean.TRUE.equals(row.getEnabled())) {
                    return row;
                }
            }
            return llmModelMapper.selectOne(new LambdaQueryWrapper<LlmModel>()
                    .eq(LlmModel::getIsDefault, true)
                    .eq(LlmModel::getEnabled, true)
                    .last("LIMIT 1"));
        } catch (Exception exception) {
            log.warn("读取结构化模型目录失败，回落 YAML 基座：{}", exception.getMessage());
            return null;
        }
    }

    /** finishReason 是否表示输出被截断/达到上限。 */
    private boolean isTruncatedFinish(String finishReason) {
        if (!StringUtils.hasText(finishReason)) {
            return false;
        }
        String normalized = finishReason.trim().toUpperCase(Locale.ROOT);
        return normalized.contains("LENGTH") || normalized.contains("MAX_TOKEN")
                || normalized.contains("TRUNCATED");
    }

    /** 单次模型返回摘要。 */
    private record ModelCall(String text, String finishReason, int promptTokens,
                             int completionTokens, String model) {
    }
}
