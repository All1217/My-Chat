package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.ContractVerdict;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 搜集员输出契约：卡片 JSON 可解析、字段受约束、散文前缀可容忍。 */
class PaperResearchOutputContractTest {

    private final PaperResearchOutputContract contract =
            new PaperResearchOutputContract(new ObjectMapper());

    /** 合法批次通过并计卡片数。 */
    @Test
    void shouldPassValidBatch() {
        ContractVerdict verdict = contract.verify(step("""
                {"cards":[
                  {"symbol":"600000","story":"业绩稳定","risks":[],"signalTags":["低估值"],
                   "evidenceRefs":["a.md#1"]}
                ]}
                """));

        assertThat(verdict.passed()).isTrue();
        assertThat(verdict.decisionCount()).isEqualTo(1);
    }

    /** 模型前后带说明时，仍能截取 JSON。 */
    @Test
    void shouldTolerateProseAroundJson() {
        ContractVerdict verdict = contract.verify(step(
                "已完成落库。\n{\"cards\":[]}\n以上。"));

        assertThat(verdict.passed()).isTrue();
        assertThat(verdict.decisionCount()).isZero();
    }

    /** 缺少 cards 失败。 */
    @Test
    void shouldRejectMissingCards() {
        ContractVerdict verdict = contract.verify(step("{\"items\":[]}"));

        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.reason()).contains("ResearchCardBatch");
    }

    /** story 超长失败。 */
    @Test
    void shouldRejectLongStory() {
        ContractVerdict verdict = contract.verify(step("""
                {"cards":[{"symbol":"600000","story":"%s"}]}
                """.formatted("x".repeat(81))));

        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.reason()).contains("80");
    }

    /** evidenceRefs 含对象失败（Prompt 明确禁止）。 */
    @Test
    void shouldRejectObjectEvidenceRefs() {
        ContractVerdict verdict = contract.verify(step("""
                {"cards":[{"symbol":"600000","story":"ok",
                  "evidenceRefs":[{"title":"a"}]}]}
                """));

        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.reason()).contains("evidenceRefs");
    }

    /** 构造步骤。 */
    private static AgentStepResult step(String observation) {
        return new AgentStepResult(1, "paper_research",
                AgentStepResult.Status.SUCCEEDED, observation, null, Map.of());
    }
}
