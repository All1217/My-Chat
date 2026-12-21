package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.vo.EvaluateOptimizeResultVO;
import com.mychat.vo.EvaluateOptimizeRoundVO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 主聊天质量环落账：通过/未通过/跳过原因写入 run.quality.main-chat-loop@1。 */
class AgentEvalQualityLoopRecorderTest {

    private final AgentEvalAssessmentService assessments = mock(AgentEvalAssessmentService.class);
    private final AgentEvalQualityLoopRecorder recorder = new AgentEvalQualityLoopRecorder(
            assessments, new AgentEvalProperties());

    /** 质量环通过：PASS，维度按轮次落账，不进人工复核。 */
    @Test
    void shouldRecordPassedQualityLoop() {
        when(assessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        EvaluateOptimizeResultVO result = new EvaluateOptimizeResultVO();
        result.setPassed(true);
        result.setFinishedReason("passed");
        result.setRounds(List.of(new EvaluateOptimizeRoundVO(1, "gen", "snap", true, true,
                "ok", "")));
        ChatTurnContext ctx = ChatTurnContext.open("编写 README.md", "编写 README.md",
                "编写 README.md", "chat-1", null, true, "criteria");
        ctx.setRunContext(new AgentRunContext("run-loop", AgentScenarioId.MAIN_CHAT,
                "chat-1", "user", null, null, null, Map.of("mode", "main-chat")));

        recorder.recordResult(ctx, result);

        AgentEvalAssessment row = captured();
        assertThat(row.getDefinitionId()).isEqualTo(EvalDefinitions.QUALITY_MAIN_LOOP);
        assertThat(row.getScenario()).isEqualTo("MAIN_CHAT");
        assertThat(row.getRunId()).isEqualTo("run-loop");
        assertThat(row.getSubjectId()).isEqualTo("run-loop");
        assertThat(row.getEvalKind()).isEqualTo("QUALITY");
        assertThat(row.getTriggerType()).isEqualTo("ONLINE");
        assertThat(row.getEvaluatorType()).isEqualTo("RULE");
        assertThat(row.getVerdict()).isEqualTo("PASS");
        assertThat(row.getDimensions()).hasSize(1);
        assertThat(row.getAttributes()).containsEntry("finishedReason", "passed")
                .containsEntry("rounds", 1);
        assertThat(row.getManualReviewRequired()).isFalse();
        assertThat(row.getReviewStatus()).isEqualTo("NONE");
        assertThat(row.getTokens()).isZero();
    }

    /** 质量环未通过：FAIL 并进待复核；未触发时写 SKIPPED + 原因。 */
    @Test
    void shouldRecordFailedAndSkippedQualityLoop() {
        when(assessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ChatTurnContext ctx = ChatTurnContext.open("编写 README.md", "编写 README.md",
                "编写 README.md", "chat-1", null, true, "criteria");
        EvaluateOptimizeResultVO failed = new EvaluateOptimizeResultVO();
        failed.setPassed(false);
        failed.setFinishedReason("max_iterations");
        failed.setRounds(List.of(new EvaluateOptimizeRoundVO(1, "gen", "snap", false, false,
                "fix it", "rule failed")));

        recorder.recordResult(ctx, failed);
        recorder.recordSkipped(ctx, "未解析到 write 路径");

        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(assessments, org.mockito.Mockito.times(2)).record(captor.capture());
        AgentEvalAssessment failRow = captor.getAllValues().get(0);
        AgentEvalAssessment skipRow = captor.getAllValues().get(1);
        assertThat(failRow.getVerdict()).isEqualTo("FAIL");
        assertThat(failRow.getManualReviewRequired()).isTrue();
        assertThat(failRow.getReviewStatus()).isEqualTo("PENDING");
        assertThat(failRow.getRunId()).startsWith("chat-1-");
        assertThat(skipRow.getVerdict()).isEqualTo("SKIPPED");
        assertThat(skipRow.getSkipReason()).isEqualTo("未解析到 write 路径");
        assertThat(skipRow.getReviewStatus()).isEqualTo("NONE");
    }

    /** 捕获写入行。 */
    private AgentEvalAssessment captured() {
        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(assessments).record(captor.capture());
        return captor.getValue();
    }
}
