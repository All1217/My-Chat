package com.mychat.utils;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.PublicProgressEvent;
import com.mychat.common.ChatStreamEvent;
import com.mychat.vo.MessagePartVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 思考落库归约：先于 step 到达、按步归属、截断、不污染正文。
 */
class TurnPartsReducerThinkingTest {

    /** 思考先于 step 事件到达时仍挂到该步，且只产生一个 step 片段。 */
    @Test
    void thinkingBeforeStepMergesIntoStep() {
        AtomicInteger seq = new AtomicInteger();
        List<ChatStreamEvent> events = List.of(
                ChatStreamEvent.thinkingDelta("t", seq, "run-step-1", "先看声明，"),
                ChatStreamEvent.thinkingDelta("t", seq, "run-step-1", "再看循环。"),
                step(seq, "run-step-1", "file"));

        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(events, false);

        assertThat(snapshot.parts()).hasSize(1);
        MessagePartVO part = snapshot.parts().get(0);
        assertThat(part.getType()).isEqualTo("step");
        assertThat(part.getThinking()).isEqualTo("先看声明，再看循环。");
        assertThat(part.getName()).isEqualTo("file");
        assertThat(snapshot.thinking()).isEqualTo("先看声明，再看循环。");
    }

    /** 只有思考、没有 step 事件（finish 决策）时补一个收尾占位步骤。 */
    @Test
    void thinkingWithoutStepCreatesClosedPlaceholder() {
        AtomicInteger seq = new AtomicInteger();
        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(
                List.of(ChatStreamEvent.thinkingDelta("t", seq, "run-step-3", "证据够了，直接作答。")),
                false);

        assertThat(snapshot.parts()).hasSize(1);
        MessagePartVO part = snapshot.parts().get(0);
        assertThat(part.getId()).isEqualTo("run-step-3");
        assertThat(part.getName()).isEqualTo("planner");
        assertThat(part.getStatus()).isEqualTo("done");
        assertThat(part.getThinking()).isEqualTo("证据够了，直接作答。");
    }

    /** 超过上限截断并置 thinkingTruncated。 */
    @Test
    void thinkingTruncatedAtLimit() {
        AtomicInteger seq = new AtomicInteger();
        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(
                List.of(ChatStreamEvent.thinkingDelta("t", seq, "run-step-1", "x".repeat(50))),
                false, 10);

        MessagePartVO part = snapshot.parts().get(0);
        assertThat(part.getThinking()).hasSize(10);
        assertThat(part.getThinkingTruncated()).isTrue();
    }

    /** 思考不进入正文，避免污染 Memory 与聊天气泡。 */
    @Test
    void assistantTextExcludesThinking() {
        AtomicInteger seq = new AtomicInteger();
        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(List.of(
                ChatStreamEvent.thinkingDelta("t", seq, "run-step-1", "内部推理"),
                ChatStreamEvent.textDelta("t", seq, "## 结论\n正文")), false);

        assertThat(snapshot.assistantText()).isEqualTo("## 结论\n正文");
        assertThat(snapshot.assistantText()).doesNotContain("内部推理");
    }

    /** 无 stepId 的思考记到回合级 thinking，不挂到某一步。 */
    @Test
    void turnLevelThinkingWhenNoStepId() {
        AtomicInteger seq = new AtomicInteger();
        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(
                List.of(ChatStreamEvent.thinkingDelta("t", seq, "回合级推理")), false);

        assertThat(snapshot.parts()).isEmpty();
        assertThat(snapshot.thinking()).isEqualTo("回合级推理");
        assertThat(snapshot.hasTrajectory()).isTrue();
    }

    /** 回合正常完成时残留 running 步骤应收成 done，避免刷新后一直转圈。 */
    @Test
    void runningStepClosedOnSuccess() {
        AtomicInteger seq = new AtomicInteger();
        PublicProgressEvent running = new PublicProgressEvent(
                "run", "run-step-1", null, PublicProgressEvent.Type.STEP,
                AgentStepResult.Status.RUNNING, "文件处理", "", 0, Map.of("actionId", "file"));

        TurnPartsReducer.TurnSnapshot snapshot = TurnPartsReducer.reduce(
                List.of(ChatStreamEvent.publicProgress("t", seq, running),
                        ChatStreamEvent.thinkingDelta("t", seq, "run-step-1", "看一下")), false);

        assertThat(snapshot.parts()).hasSize(1);
        assertThat(snapshot.parts().get(0).getStatus()).isEqualTo("done");
    }

    /** 构造一条 step 事件。 */
    private static ChatStreamEvent step(AtomicInteger seq, String stepId, String action) {
        return new ChatStreamEvent(
                ChatStreamEvent.VERSION, ChatStreamEvent.TYPE_STEP, "t", seq.incrementAndGet(),
                null, stepId, action, Map.of("stepIndex", 1, "instruction", ""),
                null, "观察", false, null,
                null, stepId, null, "SUCCEEDED", action, "public", null, 12L);
    }
}
