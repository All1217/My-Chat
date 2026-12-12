package com.mychat.service.agent.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.AgentContextProperties;
import com.mychat.entity.po.ChatSessions;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.chat.ChatSessionsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 上下文用量快照：回合结束时用供应商 usage 校准，并落 chat_sessions.context_usage。 */
@Service
public class ChatContextUsageService {

    private static final Logger log = LoggerFactory.getLogger(ChatContextUsageService.class);

    private final AgentContextProperties properties;
    private final ChatSessionsService sessionsService;
    private final ObjectMapper objectMapper;

    /** 注入上下文配置、会话服务与 JSON 序列化。 */
    public ChatContextUsageService(AgentContextProperties properties,
                                   ChatSessionsService sessionsService,
                                   ObjectMapper objectMapper) {
        this.properties = properties;
        this.sessionsService = sessionsService;
        this.objectMapper = objectMapper;
    }

    /** 回合完成：校准总量、写库并返回快照；失败返回原估算，不阻断 done。 */
    public ChatContextUsage finalizeUsage(ChatTurnContext ctx) {
        ChatContextUsage usage = ctx.getContextUsage();
        if (usage == null) {
            return null;
        }
        int providerPromptTokens = number(ctx.getAgentRunResult() == null
                ? null : ctx.getAgentRunResult().metrics().get("promptTokens"));
        usage = usage.withProviderTotal(providerPromptTokens);
        save(ctx.getChatId(), usage);
        return usage;
    }

    /** 读取最近一次快照；无记录/解析失败返回 null。 */
    public ChatContextUsage latest(String chatId) {
        if (chatId == null || chatId.isBlank()) {
            return null;
        }
        try {
            ChatSessions session = sessionsService.getById(chatId);
            if (session == null || session.getContextUsage() == null
                    || session.getContextUsage().isBlank()) {
                return null;
            }
            return objectMapper.readValue(session.getContextUsage(), ChatContextUsage.class)
                    .normalized();
        } catch (Exception exception) {
            log.warn("读取上下文用量失败 chatId={}: {}", chatId, exception.getMessage());
            return null;
        }
    }

    /** 压缩/撤销后更新快照中的总量、节省量与撤销状态。 */
    public ChatContextUsage applyCompaction(String chatId, int newTotal, int saved, boolean undoable) {
        ChatContextUsage current = latest(chatId);
        if (current == null) {
            return null;
        }
        ChatContextUsage updated = current.withCompaction(newTotal, saved, undoable);
        save(chatId, updated);
        return updated;
    }

    /** 写回 chat_sessions；失败只告警。 */
    private void save(String chatId, ChatContextUsage usage) {
        try {
            sessionsService.lambdaUpdate()
                    .eq(ChatSessions::getConversationId, chatId)
                    .set(ChatSessions::getContextUsage,
                            objectMapper.writeValueAsString(usage))
                    .update();
        } catch (Exception exception) {
            log.warn("写入上下文用量失败 chatId={}: {}", chatId, exception.getMessage());
        }
    }

    /** 安全取整数。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
