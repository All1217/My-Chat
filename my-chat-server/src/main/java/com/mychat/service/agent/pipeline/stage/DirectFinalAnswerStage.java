package com.mychat.service.agent.pipeline.stage;

import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.pipeline.ChatTurnEmitter;
import com.mychat.service.agent.pipeline.ChatTurnStage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** 场景直出最终答复：不再调「主聊天润色」模型，按块回放已生成正文。 */
@Component
public class DirectFinalAnswerStage implements ChatTurnStage {

    /** 每块字符数；兼顾打字机观感与事件数量。 */
    private static final int CHUNK_CHARS = 24;

    /** 阶段短名。 */
    @Override
    public String name() {
        return "direct_final";
    }

    /** 把 AgentRunResult.output() 按块推为 text_delta。 */
    @Override
    public Mono<Void> execute(ChatTurnContext ctx) {
        if (ctx.getAgentRunResult() == null
                || !StringUtils.hasText(ctx.getAgentRunResult().output())) {
            return Mono.empty();
        }
        String output = ctx.getAgentRunResult().output();
        List<String> chunks = split(output);
        return Flux.fromIterable(chunks)
                .delayElements(Duration.ofMillis(15))
                .doOnNext(chunk -> ChatTurnEmitter.emitTextDelta(ctx, chunk))
                .then();
    }

    /** 按固定字符数切块，避免切断代理对。 */
    private List<String> split(String text) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + CHUNK_CHARS);
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            chunks.add(text.substring(start, end));
            start = end;
        }
        return chunks;
    }
}
