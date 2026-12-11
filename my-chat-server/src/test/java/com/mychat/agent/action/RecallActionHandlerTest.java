package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 回读动作：句柄可解析、命中返回完整观察、缺失失败但不抛。 */
class RecallActionHandlerTest {

    private final AgentRunStepMapper mapper = mock(AgentRunStepMapper.class);
    private final RecallActionHandler handler = new RecallActionHandler(mapper);
    private final AgentRunRequest request = new AgentRunRequest("goal",
            new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                    null, null, null, null, Map.of()), Map.of());

    /** 命中 step 后返回头部 + 完整正文，头部写明已返回全文。 */
    @Test
    void shouldRecallStepOutput() {
        AgentRunStep step = new AgentRunStep();
        step.setCheckpointIndex(3);
        step.setOutputSummary("完整观察正文");
        when(mapper.selectOne(any())).thenReturn(step);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s3#batch", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(result.observation())
                .startsWith("【回读 art:s3#batch｜共 6 字｜本次已返回全文】\n\n")
                .contains("完整观察正文");
        assertThat(result.metadata().get("recallHandle")).isEqualTo("art:s3#batch");
    }

    /** 句柄无法解析时返回失败观察，不抛异常。 */
    @Test
    void shouldFailOnMissingHandle() {
        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读一下", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("证据句柄").contains("不要重复 recall");
    }

    /** 步骤不存在时失败。 */
    @Test
    void shouldFailWhenStepMissing() {
        when(mapper.selectOne(any())).thenReturn(null);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s9", Map.of()), 4);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation()).contains("未找到");
    }

    /** 超过旧 2000 字上限的观察必须能完整读回，否则模型只能反复 recall。 */
    @Test
    void shouldReturnFullObservationBeyondLegacyCap() {
        String body = "x".repeat(4_101);
        AgentRunStep step = new AgentRunStep();
        step.setCheckpointIndex(1);
        step.setOutputSummary(body);
        when(mapper.selectOne(any())).thenReturn(step);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s1#search", Map.of()), 3);

        assertThat(result.observation())
                .startsWith("【回读 art:s1#search｜共 4101 字｜本次已返回全文】\n\n")
                .contains(body)
                .doesNotContain("已截断");
    }

    /** 超大观察按 offset 分页读取，头部写明本次区间并告知后续偏移。 */
    @Test
    void shouldPageObservationsLargerThanLimit() {
        String body = "y".repeat(RecallActionHandler.MAX_OBSERVATION_CHARS + 500);
        AgentRunStep step = new AgentRunStep();
        step.setCheckpointIndex(1);
        step.setOutputSummary(body);
        when(mapper.selectOne(any())).thenReturn(step);

        AgentStepResult firstPage = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s1#search", Map.of()), 3);

        assertThat(firstPage.observation()).startsWith(
                "【回读 art:s1#search｜字符 0-" + RecallActionHandler.MAX_OBSERVATION_CHARS
                        + " / 共 " + body.length() + "｜后续用 offset="
                        + RecallActionHandler.MAX_OBSERVATION_CHARS + "】\n\n");
        assertThat(firstPage.observation().length()).isLessThan(body.length());

        AgentStepResult secondPage = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s1#search",
                        Map.of("offset", RecallActionHandler.MAX_OBSERVATION_CHARS)), 4);

        assertThat(secondPage.status()).isEqualTo(AgentStepResult.Status.SUCCEEDED);
        assertThat(secondPage.observation())
                .startsWith("【回读 art:s1#search｜字符 "
                        + RecallActionHandler.MAX_OBSERVATION_CHARS + "-" + body.length()
                        + " / 共 " + body.length() + "｜本次已返回末段】\n\n")
                .doesNotContain("后续用 offset=");
    }

    /** offset 越界时，失败观察必须回列合法区间，方便模型改参数而不是继续猜。 */
    @Test
    void shouldReportLegalOffsetRangeWhenOffsetOverflow() {
        String body = "z".repeat(2_084);
        AgentRunStep step = new AgentRunStep();
        step.setCheckpointIndex(1);
        step.setOutputSummary(body);
        when(mapper.selectOne(any())).thenReturn(step);

        AgentStepResult result = handler.handle(request,
                AgentDecision.action("recall", "回读 art:s1#search", Map.of("offset", 2_084)), 3);

        assertThat(result.status()).isEqualTo(AgentStepResult.Status.FAILED);
        assertThat(result.observation())
                .contains("offset 超出观察长度（共 2084 字符）")
                .contains("合法 offset 范围 0-2084");
    }
}
