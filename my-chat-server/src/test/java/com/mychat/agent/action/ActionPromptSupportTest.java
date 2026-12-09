package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.runtime.AgentDecision;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Worker 提示：有工作集摘要时不再发完整回合上下文。 */
class ActionPromptSupportTest {

    /** 摘要优先，上下文不重复下发。 */
    @Test
    void shouldPreferWorkerBriefOverContextText() {
        AgentRunRequest request = new AgentRunRequest("目标",
                new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                        null, null, null, null, Map.of()),
                Map.of("contextText", "很长的原始上下文"));
        AgentDecision decision = new AgentDecision("general", "查资料", Map.of(),
                false, "", "");

        String legacy = ActionPromptSupport.message(request, decision);
        assertThat(legacy).contains("很长的原始上下文");

        AgentDecision brief = new AgentDecision("general", "查资料",
                Map.of("workerBrief", "【目标】目标\n【事实】已确认"), false, "", "");
        String message = ActionPromptSupport.message(request, brief);

        assertThat(message).contains("运行工作集摘要").contains("已确认")
                .doesNotContain("很长的原始上下文");
    }
}
