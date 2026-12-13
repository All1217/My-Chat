package com.mychat.service.agent.pipeline;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.context.ContextBundle;
import com.mychat.common.ChatStreamEvent;
import com.mychat.config.WorkspaceContext;
import lombok.Getter;
import lombok.Setter;
import reactor.core.publisher.Sinks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 主聊天单回合共享状态：请求入参不可变，流会话与阶段产物可变。
 * <p>
 * 怎么读：{@link ChatTurnPipeline} 开回合时 {@link #open}，各 {@link ChatTurnStage} 读写本对象，
 * {@link ChatTurnFinalizer} 在 {@code doFinally} 里按 signal 落库。
 */
@Getter
public class ChatTurnContext {

    /** 主聊天固定 route 名（与旧 NDJSON 一致）。 */
    public static final String AGENT_MODE_ORCHESTRATE = "orchestrate";

    /**
     * -- GETTER --
     * 含附件正文的编排输入。
     */
    private final String agentInput;
    /**
     * -- GETTER --
     * 写入 Memory 的短 USER（文件名+原问）。
     */
    private final String memoryUserText;
    /**
     * -- GETTER --
     * 用户原问（质量环 goal、最终答复 userGoal）。
     */
    private final String originalPrompt;
    /**
     * -- GETTER --
     * 会话 ID。
     */
    private final String chatId;
    /**
     * -- GETTER --
     * 本回合场景；角色扮演走 ROLEPLAY，主聊天走 MAIN_CHAT。
     */
    private final AgentScenarioId scenarioId;
    /**
     * -- GETTER --
     * 本回合知识库；可空。
     */
    private final String kbId;
    /**
     * -- GETTER --
     * 是否尝试写盘质量环。
     */
    private final boolean qualityLoop;
    /**
     * -- GETTER --
     * 质量环评价标准；可空则用服务端默认文案。
     */
    private final String criteria;

    /**
     * -- GETTER --
     * 本回合流式 ID（chatId-UUID）。
     */
    private final String turnId;
    /**
     * -- GETTER --
     * NDJSON 序号生成器。
     */
    private final AtomicInteger seq;
    /**
     * -- GETTER --
     * 边生成边推前端的直播通道。
     */
    private final Sinks.Many<ChatStreamEvent> sink;
    /**
     * -- GETTER --
     * 本回合事件清单，结束后用来落库/回放。
     */
    private final List<ChatStreamEvent> accumulated;

    /** 开回合时在调用线程捕获，避免后续 Stage 换线程后读不到 ThreadLocal。
     * -- GETTER --
     * 开回合时捕获的工作目录；可空。
     */
    private final String workDir;

    /**
     * -- GETTER --
     * 滚动摘要 + 近期原文；无历史时为 null。
     * -- SETTER --
     * 由读上下文阶段写入。

     */
    @Setter
    private volatile String dialogueHistory;

    /** 正式 Runtime 显式上下文。 */
    @Setter
    private volatile AgentRunContext runContext;

    /** 正式模型上下文快照。 */
    @Setter
    private volatile ContextBundle contextBundle;

    /** ContextBundle 的稳定模型输入文本。 */
    @Setter
    private volatile String renderedContext;

    /** 主聊天上下文 token 估算；0 表示未启用 token 模式。 */
    @Setter
    private volatile int contextTokens;

    /** 上下文 token 输入预算；0 表示未启用 token 模式。 */
    @Setter
    private volatile int contextTokenBudget;

    /** 本轮上下文用量快照（装配时估算，回合结束时按供应商 usage 校准）。 */
    @Setter
    private volatile com.mychat.service.agent.context.ChatContextUsage contextUsage;

    /** 本回合 Runtime 结果。 */
    @Setter
    private volatile AgentRunResult agentRunResult;

    private ChatTurnContext(
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId,
            String kbId,
            boolean qualityLoop,
            String criteria,
            AgentScenarioId scenarioId) {
        this.agentInput = agentInput;
        this.memoryUserText = memoryUserText;
        this.originalPrompt = originalPrompt;
        this.chatId = chatId;
        this.scenarioId = scenarioId == null ? AgentScenarioId.MAIN_CHAT : scenarioId;
        this.kbId = kbId;
        this.qualityLoop = qualityLoop;
        this.criteria = criteria;
        this.turnId = chatId + "-" + UUID.randomUUID();
        this.seq = new AtomicInteger(0);
        this.sink = Sinks.many().replay().limit(1024);
        this.accumulated = Collections.synchronizedList(new ArrayList<>());
        this.workDir = WorkspaceContext.get();
    }

    /**
     * 开启一回合：分配 turnId / replay sink / accumulated，并捕获当前工作区。
     */
    public static ChatTurnContext open(
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId,
            String kbId,
            boolean qualityLoop,
            String criteria) {
        return openFor(AgentScenarioId.MAIN_CHAT, agentInput, memoryUserText, originalPrompt,
                chatId, kbId, qualityLoop, criteria);
    }

    /** 按场景开启一回合；主聊天与角色扮演共用同一管道状态。 */
    public static ChatTurnContext openFor(
            AgentScenarioId scenarioId,
            String agentInput,
            String memoryUserText,
            String originalPrompt,
            String chatId,
            String kbId,
            boolean qualityLoop,
            String criteria) {
        return new ChatTurnContext(agentInput, memoryUserText, originalPrompt, chatId, kbId,
                qualityLoop, criteria, scenarioId);
    }
}
