package com.mychat.service.agent.pipeline.stage;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnEmitter;
import com.mychat.service.agent.pipeline.ChatTurnStage;
import com.mychat.service.agent.stream.FinalAnswerStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * 把 Runtime AnswerPolicy 结果推送为主聊天 text_delta。
 * <p>开启最终答复流式时逐 chunk 推送并把完整正文回写结果；失败/取消按已输出程度回退。</p>
 */
@Component
public class StreamFinalAnswerStage implements ChatTurnStage {

    private static final Logger log = LoggerFactory.getLogger(StreamFinalAnswerStage.class);

    private final FinalAnswerStream finalAnswerStream;

    /** 兼容既有测试：不启用流式。 */
    public StreamFinalAnswerStage() {
        this(null);
    }

    /** 生产装配：注入最终答复流。 */
    @Autowired
    public StreamFinalAnswerStage(FinalAnswerStream finalAnswerStream) {
        this.finalAnswerStream = finalAnswerStream;
    }

    /**
     * 阶段短名。
     */
    @Override
    public String name() {
        return "stream_final";
    }

    /**
     * 把最终答复增量推给前端；编排结果为空则跳过。
     */
    @Override
    public Mono<Void> execute(ChatTurnContext ctx) {
        AgentRunResult result = ctx.getAgentRunResult();
        String draft = result == null ? "" : result.output();
        if (!StringUtils.hasText(draft)) {
            return Mono.empty();
        }
        // 开关关闭/无流式实现：保持旧行为，一次 text_delta
        if (finalAnswerStream == null || !finalAnswerStream.enabled()) {
            ChatTurnEmitter.emitTextDelta(ctx, draft);
            return Mono.empty();
        }
        StringBuilder collected = new StringBuilder();
        return finalAnswerStream.stream(ctx)
                .doOnNext(chunk -> {
                    if (!StringUtils.hasText(chunk)) {
                        return;
                    }
                    collected.append(chunk);
                    ChatTurnEmitter.emitTextDelta(ctx, chunk);
                })
                .onErrorResume(exception -> {
                    log.warn("最终答复流式失败 turnId={} 已输出 {} 字: {}",
                            ctx.getTurnId(), collected.length(), exception.getMessage());
                    // 由 doFinally 按已输出程度回退
                    return Flux.empty();
                })
                .then()
                .doFinally(signal -> finalizeAnswer(ctx, result, draft, collected, signal));
    }

    /**
     * 收尾：取消保留已输出；成功/空流/失败按已输出程度回退。
     */
    private void finalizeAnswer(ChatTurnContext ctx, AgentRunResult result, String draft,
                                StringBuilder collected, SignalType signal) {
        if (signal == SignalType.CANCEL) {
            // 用户停止：只保留已经发出去的部分，不补发草稿
            ctx.setAgentRunResult(result.withOutput(collected.toString())
                    .withMetric("finalAnswerStream", "cancelled"));
            return;
        }
        if (collected.length() > 0) {
            ctx.setAgentRunResult(result.withOutput(collected.toString())
                    .withMetric("finalAnswerStream", "streamed"));
            return;
        }
        // 空流或首个 chunk 前失败：回退为完整草稿一次推送
        ChatTurnEmitter.emitTextDelta(ctx, draft);
        ctx.setAgentRunResult(result.withOutput(draft)
                .withMetric("finalAnswerStream", "fallback"));
        log.warn("最终答复流为空，已回退完整草稿 turnId={}", ctx.getTurnId());
    }
}
