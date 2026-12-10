package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.runtime.AgentDecision;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Worker 提示拼装：摘要优先，且三条分支都带同一段【输出契约】。 */
class ActionPromptSupportTest {

    /** 摘要优先，上下文不重复下发。 */
    @Test
    void shouldPreferWorkerBriefOverContextText() {
        AgentRunRequest request = request(Map.of("contextText", "很长的原始上下文"));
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

    /** 工作集摘要分支：任务与输出契约同时下发。 */
    @Test
    void shouldAppendContractToWorkerBriefBranch() {
        AgentDecision decision = new AgentDecision("search", "查指数行情",
                Map.of("workerBrief", "【目标】查指数"), false, "", "");

        String message = ActionPromptSupport.message(request(Map.of()), decision);

        assertThat(message).contains("【运行工作集摘要】").contains("查指数行情");
        assertContract(message);
    }

    /** 运行上下分支：任务与输出契约同时下发。 */
    @Test
    void shouldAppendContractToContextTextBranch() {
        AgentDecision decision = new AgentDecision("search", "查指数行情", Map.of(),
                false, "", "");

        String message = ActionPromptSupport.message(request(Map.of("contextText", "原始上下文")), decision);

        assertThat(message).contains("【本次运行上下文】").contains("原始上下文");
        assertContract(message);
    }

    /** 裸 instruction 分支：直接下达的任务同样带输出契约。 */
    @Test
    void shouldAppendContractToBareInstructionBranch() {
        AgentDecision decision = new AgentDecision("general", "整理搜索结果", Map.of(),
                false, "", "");

        String message = ActionPromptSupport.message(request(Map.of()), decision);

        assertThat(message).startsWith("整理搜索结果");
        assertContract(message);
    }

    /** 无 instruction 回落 input 时也不能丢契约。 */
    @Test
    void shouldAppendContractToFallbackInput() {
        AgentRunRequest request = new AgentRunRequest("直接给的问题",
                new AgentRunContext("run-2", AgentScenarioId.MAIN_CHAT, "conv",
                        null, null, null, null, Map.of()),
                Map.of());
        AgentDecision decision = new AgentDecision("general", "", Map.of(), false, "", "");

        String message = ActionPromptSupport.message(request, decision);

        assertThat(message).startsWith("直接给的问题");
        assertContract(message);
    }

    /** 只断言契约关键短语，避免脆弱的整段文本比对。 */
    private static void assertContract(String message) {
        assertThat(message)
                .contains("【输出契约】")
                .contains("不是最终答复者")
                .contains("结论要点")
                .contains("关键数据")
                .contains("来源")
                .contains("未覆盖");
    }

    /** 构造一次运行请求，parameters 用于注入 contextText 等分支参数。 */
    private static AgentRunRequest request(Map<String, Object> parameters) {
        return new AgentRunRequest("目标",
                new AgentRunContext("run-1", AgentScenarioId.MAIN_CHAT, "conv",
                        null, null, null, null, Map.of()),
                parameters);
    }
}
