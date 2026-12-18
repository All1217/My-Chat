package com.mychat.agent.memory;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.common.ChatCitation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 观察治理：契约 / 引用 / 通用文本三类，确定性、不改原文。 */
class ObservationGovernorTest {

    private final ObservationGovernor governor = new ObservationGovernor();

    /** 通用长观察压成事实 + 产物句柄，原文不被修改。 */
    @Test
    void shouldDigestGenericObservation() {
        String observation = "x".repeat(3000);
        AgentStepResult step = step(2, "search", observation, Map.of("toolCalls", 1));

        ObservationDigest digest = governor.govern(step, Map.of());

        assertThat(digest.facts()).hasSize(1);
        assertThat(digest.facts().get(0).text().length()).isLessThanOrEqualTo(300);
        assertThat(digest.artifacts()).hasSize(1);
        assertThat(digest.artifacts().get(0).originalChars()).isEqualTo(3000);
        assertThat(digest.dedupeKey()).isNotBlank();
        assertThat(step.observation()).hasSize(3000);
    }

    /** 有输出契约时，事实直接写契约结论与决策数。 */
    @Test
    void shouldPreferOutputContractFact() {
        AgentStepResult step = step(1, "paper_research", "{}" .repeat(100),
                Map.of("outputContract", "PASSED", "decisionCount", 3));

        ObservationDigest digest = governor.govern(step, Map.of());

        assertThat(digest.facts().get(0).text())
                .contains("PASSED")
                .contains("3");
        assertThat(digest.facts().get(0).memKey()).isEqualTo("contract:s1");
    }

    /** 有 citations 时，事实写命中条数，而不是整段正文。 */
    @Test
    void shouldSummarizeCitations() {
        AgentStepResult step = step(3, "retrieve_kb", "正文",
                Map.of("citations", java.util.List.of("a.md#1", "b.md#2")));

        ObservationDigest digest = governor.govern(step, Map.of());

        assertThat(digest.facts().get(0).text()).contains("2");
        assertThat(digest.facts().get(0).memKey()).isEqualTo("citations:s3");
    }

    /** 重复观察折叠为 discarded，不再进事实区。 */
    @Test
    void shouldFoldDuplicateObservation() {
        AgentStepResult step = step(4, "general", "same-observation", Map.of());
        String key = governor.govern(step, Map.of()).dedupeKey();

        ObservationDigest digest = governor.govern(step, Map.of(key, 2));

        assertThat(digest.facts()).isEmpty();
        assertThat(digest.discarded()).hasSize(1);
        assertThat(digest.discarded().get(0).text()).contains("第 2 步");
    }

    /** 声明 memoryKey 时使用稳定键，供跨步 SUPERSEDE。 */
    @Test
    void shouldUseStableMemoryKey() {
        AgentStepResult step = step(1, "quote", "价格 10 元", Map.of("memoryKey", "price"));

        ObservationDigest digest = governor.govern(step, Map.of());

        assertThat(digest.facts().get(0).memKey()).isEqualTo("fact:price");
        assertThat(digest.artifacts().get(0).memKey()).isEqualTo("art:price");
    }

    /** 失败步骤只留短原因，不进事实区。 */
    @Test
    void shouldDiscardFailedStep() {
        AgentStepResult step = new AgentStepResult(5, "file", AgentStepResult.Status.FAILED,
                "", "文件不存在", Map.of());

        ObservationDigest digest = governor.govern(step, Map.of());

        assertThat(digest.facts()).isEmpty();
        assertThat(digest.discarded().get(0).text()).contains("文件不存在");
    }

    /** 引用事实不得依赖 DTO toString，且长度受 FACT_CHARS 约束，避免撑爆落库上限。 */
    @Test
    void shouldBoundCitationFactTextAndIgnoreExtendedFields() {
        ChatCitation citation = new ChatCitation();
        citation.setFilename("long.md");
        citation.setDocumentId("doc-1");
        citation.setKbId("kb-1");
        citation.setChunkId("chunk-1");
        citation.setKind(ChatCitation.KIND_CHUNK);
        citation.setText("甲".repeat(200));
        citation.setSummary("乙".repeat(200));
        AgentStepResult step = step(3, "retrieve_kb", "正文",
                Map.of("citations", List.of(citation, citation, citation)));

        ObservationDigest digest = governor.govern(step, Map.of());

        String fact = digest.facts().get(0).text();
        assertThat(fact.length()).isLessThanOrEqualTo(300);
        assertThat(fact).doesNotContain("ChatCitation(");
        assertThat(fact).doesNotContain("chunkId=");
    }

    /** 构造步骤。 */
    private static AgentStepResult step(int index, String actionId, String observation,
                                        Map<String, Object> metadata) {
        return new AgentStepResult(index, actionId, AgentStepResult.Status.SUCCEEDED,
                observation, null, metadata);
    }
}
