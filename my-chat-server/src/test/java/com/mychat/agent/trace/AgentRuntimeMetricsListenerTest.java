package com.mychat.agent.trace;

import com.mychat.agent.api.AgentStepResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 工作集指标：prompt 字符与节省量。 */
class AgentRuntimeMetricsListenerTest {

    /** MODEL span 的账本写入 DistributionSummary 与节省 Counter。 */
    @Test
    void shouldRecordMemoryCharsAndSaved() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AgentRuntimeMetricsListener listener = new AgentRuntimeMetricsListener(registry);

        listener.onTrace(new AgentTraceEvent("run-1", "step-1", null,
                AgentTraceEvent.Type.MODEL, AgentStepResult.Status.SUCCEEDED,
                "planner", "", "finish", List.of(), 10, "",
                Map.of("scenario", "PAPER_RESEARCH", "memoryMode", "working-set",
                        "plannerChars", 1200, "plannerLegacyChars", 5000,
                        "plannerWorkingChars", 1200)));

        assertThat(registry.get("agent.runtime.context.chars")
                .tag("mode", "working-set").summary().count()).isEqualTo(1);
        assertThat(registry.get("agent.runtime.context.saved")
                .tag("mode", "working-set").counter().count()).isEqualTo(3800);
    }
}
