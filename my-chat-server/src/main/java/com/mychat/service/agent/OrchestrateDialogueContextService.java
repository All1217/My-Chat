package com.mychat.service.agent;

import com.mychat.entity.po.ChatSessionSummary;
import com.mychat.service.chat.ChatSessionSummaryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 编排读路径对话上下文：滚动摘要 + 近期原文窗口。
 * <p>
 * 怎么读：由 {@link com.mychat.service.agent.pipeline.stage.LoadDialogueContextStage} 调用。
 * 数据源是 2.1 的 Session Memory 事件日志（活动视图、只取 USER/ASSISTANT 消息事件）；
 * 写 Memory 仍由 {@link com.mychat.service.agent.pipeline.ChatTurnFinalizer} 在回合末 persist。
 * 摘要在本方法构建时惰性更新，避免与 Worker 临时 conversationId 双写。
 */
@Slf4j
@Service
public class OrchestrateDialogueContextService {

    /** 注入编排器的近期原文条数 */
    public static final int RECENT_MAX_MESSAGES = 10;
    /** 单条原文截断 */
    public static final int PER_MESSAGE_MAX_CHARS = 800;
    /** 近期原文总预算 */
    public static final int RECENT_TOTAL_MAX_CHARS = 4000;
    /** 未摘要旧消息达到该条数则触发滚动摘要 */
    public static final int SUMMARY_TRIGGER_MESSAGES = 6;
    /** 摘要正文上限 */
    public static final int SUMMARY_MAX_CHARS = 1800;

    /** 只读参与对话的两种消息事件 */
    private static final Set<MessageType> DIALOGUE_TYPES = Set.of(MessageType.USER, MessageType.ASSISTANT);

    private final SessionService sessionService;
    private final ChatSessionSummaryService chatSessionSummaryService;
    private final ChatClient agentWorkflowChatClient;

    public OrchestrateDialogueContextService(
            SessionService sessionService,
            ChatSessionSummaryService chatSessionSummaryService,
            @Qualifier("agentWorkflowChatClient") ChatClient agentWorkflowChatClient) {
        this.sessionService = sessionService;
        this.chatSessionSummaryService = chatSessionSummaryService;
        this.agentWorkflowChatClient = agentWorkflowChatClient;
    }

    /**
     * 构建注入 decideNext / Worker / streamFinal 的对话上下文字符串。
     *
     * @param chatId 会话 ID（与 AI_SESSION.id 一致）
     * @return 可空；无历史时返回 null
     */
    public String buildForOrchestrate(String chatId) {
        if (!StringUtils.hasText(chatId)) {
            return null;
        }
        String conversationId = chatId.trim();
        List<Line> all = loadDialogueLines(conversationId);
        if (all.isEmpty()) {
            return null;
        }

        // 按条数切分：尾部近期原文，头部为候选摘要区
        int recentCount = Math.min(RECENT_MAX_MESSAGES, all.size());
        int split = all.size() - recentCount;
        List<Line> older = split > 0 ? all.subList(0, split) : List.of();
        List<Line> recent = all.subList(split, all.size());
        // 获取摘要与覆盖边界（事件 id）
        ChatSessionSummary existing = chatSessionSummaryService.getById(conversationId);
        String coveredId = existing != null ? existing.getCoveredUntilEventId() : null;

        String summaryText = existing != null && StringUtils.hasText(existing.getSummaryText())
                ? existing.getSummaryText().trim()
                : "";

        List<Line> toFold = olderAfter(older, coveredId, StringUtils.hasText(summaryText));

        if (toFold.size() >= SUMMARY_TRIGGER_MESSAGES) {
            try {
                String updated = summarize(summaryText, toFold);
                saveSummary(conversationId, updated, toFold.get(toFold.size() - 1).eventId());
                summaryText = updated;
            } catch (Exception e) {
                log.warn("滚动摘要失败 conversationId={}: {}", conversationId, e.getMessage());
                // 失败则仍用旧摘要 + 近期原文
            }
        }

        return formatContext(summaryText, recent);
    }

    /**
     * 纯拼接（不调 LLM），便于单测。包可见。
     */
    static String formatContext(String summaryText, List<Line> recent) {
        StringBuilder sb = new StringBuilder();
        sb.append("【会话摘要｜较早轮次压缩，可能有损】\n");
        if (StringUtils.hasText(summaryText)) {
            sb.append(summaryText.trim());
        } else {
            sb.append("（无）");
        }
        sb.append("\n\n【近期对话原文】\n");
        String recentBlock = formatRecent(recent);
        if (!StringUtils.hasText(recentBlock)) {
            sb.append("（无）");
        } else {
            sb.append(recentBlock);
        }
        return sb.toString().trim();
    }

    static String formatRecent(List<Line> recent) {
        if (recent == null || recent.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Line m : recent) {
            if (m == null || !StringUtils.hasText(m.text())) {
                continue;
            }
            String role = roleLabel(m.type());
            String text = m.text().trim();
            if (text.length() > PER_MESSAGE_MAX_CHARS) {
                text = text.substring(0, PER_MESSAGE_MAX_CHARS) + "…";
            }
            sb.append(role).append("：").append(text).append('\n');
            if (sb.length() >= RECENT_TOTAL_MAX_CHARS) {
                sb.setLength(RECENT_TOTAL_MAX_CHARS);
                sb.append("\n…（近期原文已截断）");
                break;
            }
        }
        return sb.toString().trim();
    }

    /**
     * 读会话活动视图里的 USER / ASSISTANT 消息事件，按事件日志顺序返回。
     */
    private List<Line> loadDialogueLines(String conversationId) {
        if (sessionService.findById(conversationId) == null) {
            return List.of();
        }
        EventFilter filter = EventFilter.builder()
                .activeView(true)
                .excludeSynthetic(true)
                .messageTypes(DIALOGUE_TYPES)
                .build();
        List<SessionEvent> events = sessionService.getEvents(conversationId, filter);
        if (events == null || events.isEmpty()) {
            return new ArrayList<>();
        }
        List<Line> lines = new ArrayList<>(events.size());
        for (SessionEvent e : events) {
            if (e == null || !e.hasMessage()) {
                continue;
            }
            Message m = e.getMessage();
            if (m == null || m.getMessageType() == null || !DIALOGUE_TYPES.contains(m.getMessageType())) {
                continue;
            }
            lines.add(new Line(e.getId(), m.getMessageType(), m.getText()));
        }
        return lines;
    }

    /**
     * 计算本次需要折叠进摘要的旧消息。
     * <p>
     * 边界是「上次摘要覆盖到的最后一条事件 id」：找不到该 id 时，
     * 有摘要说明视图已变化（不再重复摘要），无摘要则从头折叠。
     */
    private static List<Line> olderAfter(List<Line> older, String coveredEventId, boolean hasSummary) {
        if (older.isEmpty()) {
            return List.of();
        }
        if (!StringUtils.hasText(coveredEventId)) {
            return older;
        }
        for (int i = 0; i < older.size(); i++) {
            if (coveredEventId.equals(older.get(i).eventId())) {
                return older.subList(i + 1, older.size());
            }
        }
        return hasSummary ? List.of() : older;
    }

    private String summarize(String previousSummary, List<Line> newOlder) {
        StringBuilder batch = new StringBuilder();
        for (Line m : newOlder) {
            batch.append(roleLabel(m.type())).append("：")
                    .append(trimForSummary(m.text())).append('\n');
        }
        String userPrompt = """
                你是会话摘要器。把「已有摘要」与「新增较早对话」合并为一段简洁中文摘要，供后续编排消解指代。
                要求：保留文件路径、关键结论、用户明确约定；不要复述寒暄；不超过 %d 字；只输出摘要正文。
                
                【已有摘要】
                %s
                
                【新增较早对话】
                %s
                """.formatted(
                SUMMARY_MAX_CHARS,
                StringUtils.hasText(previousSummary) ? previousSummary : "（无）",
                batch.toString().trim());

        String content = agentWorkflowChatClient.prompt()
                .system("你只输出会话摘要正文，不要标题、不要解释。")
                .user(userPrompt)
                .call()
                .content();
        String out = content != null ? content.trim() : "";
        if (out.length() > SUMMARY_MAX_CHARS) {
            out = out.substring(0, SUMMARY_MAX_CHARS) + "…";
        }
        return out;
    }

    private void saveSummary(String conversationId, String summaryText, String coveredEventId) {
        ChatSessionSummary row = new ChatSessionSummary();
        row.setConversationId(conversationId);
        row.setSummaryText(summaryText != null ? summaryText : "");
        row.setCoveredUntilEventId(coveredEventId);
        row.setUpdatedAt(OffsetDateTime.now());
        chatSessionSummaryService.saveOrUpdate(row);
        log.info("已更新会话滚动摘要 conversationId={} coveredUntilEvent={}", conversationId, coveredEventId);
    }

    private static String roleLabel(MessageType type) {
        if (type == null) {
            return "未知";
        }
        return switch (type) {
            case USER -> "用户";
            case ASSISTANT -> "助手";
            default -> type.name();
        };
    }

    private static String trimForSummary(String content) {
        if (!StringUtils.hasText(content)) {
            return "";
        }
        String t = content.trim();
        return t.length() > 500 ? t.substring(0, 500) + "…" : t;
    }

    /**
     * 读路径使用的一行对话：事件 id（摘要覆盖边界）+ 角色 + 正文。
     */
    record Line(String eventId, MessageType type, String text) {
    }
}
