package com.mychat.agent.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.action.PaperResearchActionHandler;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.ActionOutputContractRegistry;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.papertrade.agent.PaperResearchOutputContract;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 搜集员：契约 PASSED + 稳定 memoryKey，最终产出结构化事实而不是 JSON 前缀。 */
class PaperResearchMemoryIntegrationTest {

    /** 契约结果与稳定键共同把观察治理成契约事实。 */
    @Test
    void shouldProduceContractFactWithStableKey() {
        ProfileToolCapability capability = mock(ProfileToolCapability.class);
        when(capability.execute(any(), any(), any(), any(), anyInt()))
                .thenReturn(new ProfileToolCapability.WorkerReply("""
                        {"cards":[{"symbol":"600000","story":"业绩稳定",
                          "risks":[],"signalTags":["低估值"],"evidenceRefs":["a.md#1"]}]}
                        """, 10, 5, "m", 0, List.of()));
        PaperResearchActionHandler handler = new PaperResearchActionHandler(capability);
        AgentRunRequest request = request();
        AgentDecision decision = new AgentDecision("paper_research", "研究", Map.of(),
                false, "", "test");

        AgentStepResult raw = handler.handle(request, decision, 1);
        ActionOutputContractRegistry contracts = new ActionOutputContractRegistry(
                List.of(new PaperResearchOutputContract(new ObjectMapper())));
        AgentStepResult applied = contracts.apply(raw);
        ObservationDigest digest = new ObservationGovernor().govern(applied, Map.of());

        assertThat(applied.metadata().get("memoryKey")).isEqualTo("paper-research");
        assertThat(applied.metadata().get("outputContract")).isEqualTo("PASSED");
        assertThat(digest.facts().get(0).memKey()).isEqualTo("fact:paper-research");
        assertThat(digest.facts().get(0).text()).contains("PASSED").contains("1");
    }

    /** 构造 PAPER_RESEARCH 请求。 */
    private static AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext("run-research",
                AgentScenarioId.PAPER_RESEARCH, "conv", null, null, null, null, Map.of());
        return new AgentRunRequest("研究候选", context, Map.of());
    }
}
