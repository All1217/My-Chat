package com.mychat.service.agent.pipeline;

import com.mychat.common.ChatStreamEvent;
import com.mychat.utils.NdjsonStreamSupport;

/**
 * 回合内 NDJSON 推送助手：统一走 accumulated + sink。
 * <p>
 * 怎么读：各 Stage / Finalizer 不要直接操作 sink，经本类保证时间线与落库共用同一序。
 */
public final class ChatTurnEmitter {

    private ChatTurnEmitter() {
    }

    /**
     * 将事件写入时间线快照并推入 sink。
     */
    public static void emit(ChatTurnContext ctx, ChatStreamEvent event) {
        NdjsonStreamSupport.emitTracked(ctx.getSink(), ctx.getAccumulated(), event);
    }

    /**
     * 推首包 route：主聊天 orchestrate，角色扮演 roleplay。
     */
    public static void emitRoute(ChatTurnContext ctx) {
        boolean roleplay = ctx.getScenarioId() == com.mychat.agent.api.AgentScenarioId.ROLEPLAY;
        String route = roleplay ? "roleplay" : ChatTurnContext.AGENT_MODE_ORCHESTRATE;
        String reason = roleplay
                ? "角色扮演单角色对话，保持人设并走动作观察"
                : "主聊天默认多步编排（Orchestrator-Workers），跨能力 Worker 接力";
        emit(ctx, ChatStreamEvent.route(ctx.getTurnId(), ctx.getSeq(), route, reason));
    }

    /**
     * 推最终答复（或质量环摘要）文本增量。
     */
    public static void emitTextDelta(ChatTurnContext ctx, String delta) {
        emit(ctx, ChatStreamEvent.textDelta(ctx.getTurnId(), ctx.getSeq(), delta));
    }

    /**
     * 推用户可见 error 事件。
     */
    public static void emitError(ChatTurnContext ctx, Throwable e) {
        NdjsonStreamSupport.emitError(ctx.getSink(), ctx.getTurnId(), ctx.getSeq(), e, ctx.getAccumulated());
    }

    /** 推角色主动结束对话事件。 */
    public static void emitRoleplayEnd(ChatTurnContext ctx, String endType,
                                       String reason, String summary) {
        emit(ctx, ChatStreamEvent.roleplayEnd(ctx.getTurnId(), ctx.getSeq(),
                endType, reason, summary));
    }

    /**
     * 推成功结束的 done（仅 Finalizer 在 ON_COMPLETE 时调用）。
     */
    public static void emitDone(ChatTurnContext ctx) {
        emit(ctx, ChatStreamEvent.done(ctx.getTurnId(), ctx.getSeq()));
    }

    /** 推本轮上下文用量快照（done 之前）。 */
    public static void emitUsage(ChatTurnContext ctx, Object usage) {
        if (usage != null) {
            emit(ctx, ChatStreamEvent.usage(ctx.getTurnId(), ctx.getSeq(), usage));
        }
    }
}
