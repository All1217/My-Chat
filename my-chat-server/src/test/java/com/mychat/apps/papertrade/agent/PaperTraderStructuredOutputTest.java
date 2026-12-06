package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.runtime.ScenarioAgentService;
import com.mychat.agent.runtime.StructuredOutputRepairService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 交易员空批次与类型化失败映射。 */
@ExtendWith(MockitoExtension.class)
class PaperTraderStructuredOutputTest {

    @Mock
    private ScenarioAgentService scenarioAgentService;
    @Mock
    private StructuredOutputRepairService repairService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private PaperAgentRuntimeAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new PaperAgentRuntimeAdapter(
                scenarioAgentService, repairService, objectMapper,
                new PaperTradeDecisionCodec(objectMapper));
    }

    @Test
    void emptyDecisionBatchIsValidTypedOutput() {
        when(scenarioAgentService.run(any())).thenReturn(new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED,
                "{\"decisions\":[]}",
                List.of(),
                null,
                Map.of("runId", "run-1")));

        PaperAgentRuntimeAdapter.Outcome outcome = adapter.trader("上下文", "run-1", "job-1");

        assertThat(outcome.answer()).contains("\"decisions\":[]");
        assertThat(outcome.traceJson()).contains("SUCCEEDED");
    }

    @Test
    void decisionErrorIsRetryableTypedFailure() {
        when(scenarioAgentService.run(any())).thenReturn(new AgentRunResult(
                AgentRunResult.Status.FAILED,
                "",
                List.of(),
                "决策输出两次校验失败",
                Map.of("runId", "run-1", "terminationReason", "DECISION_ERROR")));

        assertThatThrownBy(() -> adapter.trader("上下文", "run-1", "job-1"))
                .isInstanceOf(PaperAgentRunException.class)
                .satisfies(exception -> {
                    PaperAgentRunException failure = (PaperAgentRunException) exception;
                    assertThat(failure.failureType())
                            .isEqualTo(PaperAgentRunException.FailureType.DECISION_INVALID);
                    assertThat(failure.retryable()).isTrue();
                });
    }
}
