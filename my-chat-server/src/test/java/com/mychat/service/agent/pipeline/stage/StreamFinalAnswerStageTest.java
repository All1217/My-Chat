package com.mychat.service.agent.pipeline.stage;

import com.mychat.agent.api.AgentRunResult;
import com.mychat.common.ChatStreamEvent;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.service.agent.stream.FinalAnswerStream;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 最终答复流式：成功、空流回退、失败回退、开关关闭。 */
class StreamFinalAnswerStageTest {

    /** 构造成功结果与回合上下文。 */
    private ChatTurnContext context() {
        ChatTurnContext ctx = ChatTurnContext.open("in", "mem", "问题", "chat-1", null, false, null);
        ctx.setAgentRunResult(new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "草稿正文", List.of(), "", Map.of()));
        return ctx;
    }

    /** 把 accumulated 里的 text_delta 拼起来。 */
    private String deltas(ChatTurnContext ctx) {
        return ctx.getAccumulated().stream()
                .filter(event -> ChatStreamEvent.TYPE_TEXT_DELTA.equals(event.type()))
                .map(ChatStreamEvent::text)
                .reduce("", String::concat);
    }

    /** 正常流：逐 chunk 推送，结果回写完整正文。 */
    @Test
    void streamsChunksAndWritesBackFullText() {
        StreamFinalAnswerStage stage = new StreamFinalAnswerStage(new FinalAnswerStream() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Flux<String> stream(ChatTurnContext ctx) {
                return Flux.just("A", "B", "C");
            }
        });
        ChatTurnContext ctx = context();

        stage.execute(ctx).block();

        assertThat(deltas(ctx)).isEqualTo("ABC");
        assertThat(ctx.getAgentRunResult().output()).isEqualTo("ABC");
        assertThat(ctx.getAgentRunResult().metrics()).containsEntry("finalAnswerStream", "streamed");
    }

    /** 空流：回退完整草稿一次推送。 */
    @Test
    void fallsBackToDraftWhenStreamEmpty() {
        StreamFinalAnswerStage stage = new StreamFinalAnswerStage(new FinalAnswerStream() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Flux<String> stream(ChatTurnContext ctx) {
                return Flux.empty();
            }
        });
        ChatTurnContext ctx = context();

        stage.execute(ctx).block();

        assertThat(deltas(ctx)).isEqualTo("草稿正文");
        assertThat(ctx.getAgentRunResult().metrics()).containsEntry("finalAnswerStream", "fallback");
    }

    /** 首个 chunk 前失败：同样回退完整草稿，不抛异常。 */
    @Test
    void fallsBackToDraftWhenStreamFailsEarly() {
        StreamFinalAnswerStage stage = new StreamFinalAnswerStage(new FinalAnswerStream() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Flux<String> stream(ChatTurnContext ctx) {
                return Flux.error(new IllegalStateException("stream down"));
            }
        });
        ChatTurnContext ctx = context();

        stage.execute(ctx).block();

        assertThat(deltas(ctx)).isEqualTo("草稿正文");
        assertThat(ctx.getAgentRunResult().output()).isEqualTo("草稿正文");
    }

    /** 中途失败：保留已输出，不补发草稿。 */
    @Test
    void keepsPartialOutputWhenStreamFailsMidway() {
        StreamFinalAnswerStage stage = new StreamFinalAnswerStage(new FinalAnswerStream() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public Flux<String> stream(ChatTurnContext ctx) {
                return Flux.concat(Flux.just("已输出"), Flux.error(new IllegalStateException("boom")));
            }
        });
        ChatTurnContext ctx = context();

        stage.execute(ctx).block();

        assertThat(deltas(ctx)).isEqualTo("已输出");
        assertThat(ctx.getAgentRunResult().output()).isEqualTo("已输出");
    }

    /** 开关关闭：保持旧行为，只发一次完整 text_delta。 */
    @Test
    void emitsDraftOnceWhenDisabled() {
        StreamFinalAnswerStage stage = new StreamFinalAnswerStage(new FinalAnswerStream() {
            @Override
            public boolean enabled() {
                return false;
            }

            @Override
            public Flux<String> stream(ChatTurnContext ctx) {
                return Flux.just("不应出现");
            }
        });
        ChatTurnContext ctx = context();

        stage.execute(ctx).block();

        assertThat(deltas(ctx)).isEqualTo("草稿正文");
        assertThat(ctx.getAccumulated().stream()
                .filter(event -> ChatStreamEvent.TYPE_TEXT_DELTA.equals(event.type())))
                .hasSize(1);
    }
}
