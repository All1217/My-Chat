package com.mychat.service.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.context.TokenEstimator;
import com.mychat.service.agent.context.ChatContextUsage;
import com.mychat.service.agent.context.ChatContextUsageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.ChatModelSummarizer;
import org.springframework.ai.session.compaction.CompactionBoundary;
import org.springframework.ai.session.compaction.CompactionResult;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 手动压缩会话上下文：复用 Spring AI Session Memory 的 compaction，
 * 压缩前写快照，撤销时删除压缩边界与摘要事件恢复原视图。
 */
@Service
public class ChatCompactionService {

    private static final Logger log = LoggerFactory.getLogger(ChatCompactionService.class);
    private static final int DEFAULT_KEEP_EVENTS = 20;

    private final SessionService sessionService;
    private final ObjectProvider<ChatModel> chatModelProvider;
    private final TokenEstimator tokenEstimator;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ChatContextUsageService usageService;

    /** 注入会话、模型、估算器与快照依赖。 */
    public ChatCompactionService(SessionService sessionService,
                                 ObjectProvider<ChatModel> chatModelProvider,
                                 TokenEstimator tokenEstimator,
                                 JdbcTemplate jdbcTemplate,
                                 ObjectMapper objectMapper,
                                 ChatContextUsageService usageService) {
        this.sessionService = sessionService;
        this.chatModelProvider = chatModelProvider;
        this.tokenEstimator = tokenEstimator;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.usageService = usageService;
    }

    /** 压缩指定会话；返回前后 token、节省量、摘要与撤销 id。 */
    @Transactional
    public CompactionResponse compress(String chatId, int keepRecentEvents) {
        requireSession(chatId);
        ChatModel model = chatModelProvider.getIfAvailable();
        if (model == null) {
            throw new IllegalStateException("未配置可用模型，无法生成摘要");
        }
        int keep = keepRecentEvents > 0 ? keepRecentEvents : DEFAULT_KEEP_EVENTS;
        int before = estimateCurrentTokens(chatId);
        CompactionResult result;
        try {
            WindowCompactionStrategy strategy = WindowCompactionStrategy.builder()
                    .lastEvents(keep)
                    .summarizer(ChatModelSummarizer.builder(model).build())
                    .build();
            result = sessionService.compact(chatId, request -> true, strategy);
        } catch (RuntimeException exception) {
            log.warn("手动压缩失败 chatId={}: {}", chatId, exception.getMessage());
            throw new IllegalStateException("压缩失败：" + exception.getMessage(), exception);
        }
        if (result.isUnchanged()) {
            return new CompactionResponse(before, before, 0, "unchanged", "", "", false);
        }
        List<SessionEvent> events = sessionService.getEvents(chatId);
        CompactionBoundary boundary = CompactionBoundary.newest(events);
        List<String> covered = result.coveredEvents().stream()
                .map(SessionEvent::getId)
                .toList();
        List<String> summaries = boundary == null ? List.of() : boundary.summaryEventIds();
        String compactionId = boundary == null
                ? UUID.randomUUID().toString() : boundary.id();
        int after = estimateCurrentTokens(chatId);
        int saved = Math.max(0, before - after);
        saveSnapshot(chatId, compactionId, covered, summaries, saved);
        usageService.applyCompaction(chatId, after, saved, true);
        return new CompactionResponse(before, after, saved, result.strategy(),
                summaryText(result), compactionId, true);
    }

    /** 撤销最近一次压缩；compactionId 为空时撤销最新未撤销快照。 */
    @Transactional
    public boolean undo(String chatId, String compactionId) {
        List<java.util.Map<String, Object>> rows;
        if (compactionId == null || compactionId.isBlank()) {
            rows = jdbcTemplate.queryForList(
                    "select compaction_id, summary_event_ids from chat_compaction_snapshot"
                            + " where conversation_id = ? and undone = false"
                            + " order by created_at desc limit 1",
                    chatId);
        } else {
            rows = jdbcTemplate.queryForList(
                    "select compaction_id, summary_event_ids from chat_compaction_snapshot"
                            + " where conversation_id = ? and compaction_id = ? and undone = false"
                            + " order by created_at desc limit 1",
                    chatId, compactionId);
        }
        if (rows.isEmpty()) {
            return false;
        }
        String boundaryId = String.valueOf(rows.get(0).get("compaction_id"));
        List<String> ids = new java.util.ArrayList<>();
        ids.add(boundaryId);
        ids.addAll(parseIds(String.valueOf(rows.get(0).get("summary_event_ids"))));
        for (String id : ids) {
            jdbcTemplate.update(
                    "delete from ai_session_event where session_id = ? and id = ?", chatId, id);
        }
        jdbcTemplate.update(
                "update chat_compaction_snapshot set undone = true"
                        + " where conversation_id = ? and compaction_id = ?",
                chatId, boundaryId);
        usageService.applyCompaction(chatId, estimateCurrentTokens(chatId), 0, false);
        return true;
    }

    /** 读取快照表状态，供接口返回 canUndo。 */
    public boolean hasSnapshot(String chatId, String compactionId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from chat_compaction_snapshot"
                        + " where conversation_id = ? and compaction_id = ? and undone = false",
                Integer.class, chatId, compactionId);
        return count != null && count > 0;
    }

    /** 压缩后 active messages 的估算 token。 */
    private int estimateCurrentTokens(String chatId) {
        try {
            List<Message> messages = sessionService.getActiveMessages(chatId);
            int total = 0;
            for (Message message : messages) {
                total += Math.max(0, tokenEstimator.estimate(message.getText()));
            }
            return total;
        } catch (RuntimeException exception) {
            log.warn("估算会话 token 失败 chatId={}: {}", chatId, exception.getMessage());
            return 0;
        }
    }

    /** 校验会话存在。 */
    private void requireSession(String chatId) {
        if (chatId == null || chatId.isBlank() || sessionService.findById(chatId) == null) {
            throw new IllegalArgumentException("会话不存在: " + chatId);
        }
    }

    /** 写压缩快照。 */
    private void saveSnapshot(String chatId, String compactionId, List<String> covered,
                              List<String> summaries, int saved) {
        try {
            jdbcTemplate.update(
                    "insert into chat_compaction_snapshot"
                            + " (id, conversation_id, compaction_id, covered_event_ids,"
                            + " summary_event_ids, tokens_saved, created_at, undone)"
                            + " values (?, ?, ?, ?, ?, ?, now(), false)",
                    UUID.randomUUID().toString(), chatId, compactionId,
                    objectMapper.writeValueAsString(covered),
                    objectMapper.writeValueAsString(summaries), saved);
        } catch (Exception exception) {
            log.warn("写压缩快照失败 chatId={}: {}", chatId, exception.getMessage());
        }
    }

    /** 摘要文本。 */
    private static String summaryText(CompactionResult result) {
        return result.summary().stream()
                .map(Message::getText)
                .filter(text -> text != null && !text.isBlank())
                .collect(Collectors.joining("\n"));
    }

    /** 解析 JSON 字符串数组。 */
    private List<String> parseIds(String json) {
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (Exception exception) {
            return List.of();
        }
    }

    /** 压缩响应。 */
    public record CompactionResponse(int tokensBefore, int tokensAfter, int tokensSaved,
                                     String strategy, String summary, String compactionId,
                                     boolean canUndo) {
    }
}
