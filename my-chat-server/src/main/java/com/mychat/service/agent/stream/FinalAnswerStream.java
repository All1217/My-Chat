package com.mychat.service.agent.stream;

import com.mychat.service.agent.pipeline.ChatTurnContext;
import reactor.core.publisher.Flux;

/**
 * 最终答复流式输出扩展点：返回逐 chunk 文本流。
 * <p>实现可替换为 mock/其他模型；Stage 只依赖本接口，不直接依赖 ChatClient。</p>
 */
public interface FinalAnswerStream {

    /** 是否启用；false 时 Stage 回退为一次性 text_delta。 */
    boolean enabled();

    /**
     * 基于本轮问题与 Planner 草稿，返回最终答复的逐 chunk 文本。
     *
     * @param ctx 当前回合上下文
     * @return 文本增量流；不可为空
     */
    Flux<String> stream(ChatTurnContext ctx);
}
