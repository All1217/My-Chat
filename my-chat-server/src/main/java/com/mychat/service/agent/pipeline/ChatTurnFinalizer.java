package com.mychat.service.agent.pipeline;

import com.mychat.common.ChatStreamEvent;
import com.mychat.service.chat.ChatAssistantTurnService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * 回合收尾：按 Reactor 信号写 Memory / 发 done / 异步落 turns。
 * <p>
 * 怎么读：由 {@link ChatTurnPipeline} 在 {@code doFinally} 调用，不是 {@link ChatTurnStage}。
 * Memory 与 done 仅 {@code ON_COMPLETE}；{@code chat_assistant_turns} 在 complete/cancel/error 都写。
 */
@Slf4j
@Component
public class ChatTurnFinalizer {

    private final OrchestrateTurnPersistence persistence;
    private final ChatAssistantTurnService chatAssistantTurnService;
    private final com.mychat.service.agent.context.ChatContextUsageService usageService;

    /** 兼容既有测试装配：不注入用量服务。 */
    public ChatTurnFinalizer(
            OrchestrateTurnPersistence persistence,
            ChatAssistantTurnService chatAssistantTurnService) {
        this(persistence, chatAssistantTurnService,
                (com.mychat.service.agent.context.ChatContextUsageService) null);
    }

    /** 生产装配：额外注入上下文用量服务。 */
    @org.springframework.beans.factory.annotation.Autowired
    public ChatTurnFinalizer(
            OrchestrateTurnPersistence persistence,
            ChatAssistantTurnService chatAssistantTurnService,
            com.mychat.service.agent.context.ChatContextUsageService usageService) {
        this.persistence = persistence;
        this.chatAssistantTurnService = chatAssistantTurnService;
        this.usageService = usageService;
    }

    /**
     * 按信号收尾本回合。
     *
     * @param ctx    本回合状态
     * @param signal 管道终止信号
     */
    public void finalizeTurn(ChatTurnContext ctx, SignalType signal) {
        // 读路径：dialogueHistory 注入 ContextBundle；动作 Memory 为 ephemeral，不写 chatId。
        // 写路径：回合结束显式落库短 USER+ASSISTANT（不含附件正文）。
        // 流式停止（CANCEL）且已有部分正文时也落库，保证刷新后能看到已输出内容。
        boolean cancelledWithPartial = signal == SignalType.CANCEL
                && ctx.getAgentRunResult() != null
                && StringUtils.hasText(ctx.getAgentRunResult().output());
        if (signal == SignalType.ON_COMPLETE || cancelledWithPartial) {
            persistence.persist(ctx);
        }
        completeSink(ctx, signal);
    }

    /**
     * 成功则发 done、关闭 sink，并异步保存 UI 轨迹。
     */
    private void completeSink(ChatTurnContext ctx, SignalType signal) {
        if (signal == SignalType.ON_COMPLETE) {
            if (usageService != null) {
                try {
                    ChatTurnEmitter.emitUsage(ctx, usageService.finalizeUsage(ctx));
                } catch (Exception exception) {
                    log.warn("上下文用量收尾失败 turnId={}", ctx.getTurnId(), exception);
                }
            }
            ChatTurnEmitter.emitDone(ctx);
        }
        ctx.getSink().tryEmitComplete();

        boolean cancelledOrError = signal == SignalType.CANCEL || signal == SignalType.ON_ERROR;
        List<ChatStreamEvent> snapshot = List.copyOf(ctx.getAccumulated());
        String turnId = ctx.getTurnId();
        Mono.fromRunnable(() -> chatAssistantTurnService.saveTurnFromEvents(
                        ctx.getChatId(), turnId, snapshot, cancelledOrError))
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        null,
                        err -> log.error("异步保存助手回合失败 turnId={}", turnId, err)
                );
    }
}
