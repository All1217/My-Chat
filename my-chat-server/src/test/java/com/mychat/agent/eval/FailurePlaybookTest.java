package com.mychat.agent.eval;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 失败 Playbook：根因条目完整、未知兜底、版本固定。 */
class FailurePlaybookTest {

    /** 每个已知根因都带标题、分类、解释与可复现建议。 */
    @Test
    void shouldProvideCompleteEntries() {
        assertThat(FailurePlaybook.VERSION).isEqualTo("playbook-v1");
        assertThat(FailurePlaybook.all()).isNotEmpty();
        for (FailurePlaybook.Entry entry : FailurePlaybook.all()) {
            assertThat(entry.code()).isNotBlank();
            assertThat(entry.title()).as(entry.code() + " title").isNotBlank();
            assertThat(entry.explanation()).as(entry.code() + " explanation").isNotBlank();
            assertThat(entry.suggestion()).as(entry.code() + " suggestion").isNotBlank();
            assertThat(entry.category()).as(entry.code() + " category").isNotBlank();
            assertThat(FailurePlaybook.get(entry.code())).isSameAs(entry);
            assertThat(FailurePlaybook.known(entry.code())).isTrue();
        }
    }

    /** 未登记根因回落 UNKNOWN 条目，不抛异常。 */
    @Test
    void shouldFallbackToUnknown() {
        FailurePlaybook.Entry unknown = FailurePlaybook.get("NOT-A-ROOT-CAUSE");
        assertThat(unknown.code()).isEqualTo("UNKNOWN");
        assertThat(unknown.title()).isNotBlank();
        assertThat(FailurePlaybook.get(null).code()).isEqualTo("UNKNOWN");
        assertThat(FailurePlaybook.known("NOT-A-ROOT-CAUSE")).isFalse();
    }

    /** 关键根因存在，供诊断与看板引用。 */
    @Test
    void shouldCoverDiagnosisRootCauses() {
        assertThat(FailurePlaybook.all()).extracting(FailurePlaybook.Entry::code).contains(
                "ROLEPLAY_FINISH_REJECTED", "DECISION_PARSE", "DECISION_EMPTY",
                "MODEL_TRANSPORT", "GUARD_REPEAT_ACTION", "GUARD_NO_NEW_OBSERVATION",
                "BUDGET_STEP", "BUDGET_TOOL", "BUDGET_TOKEN", "BUDGET_DURATION",
                "ACTION_NOT_ALLOWED", "PREPARE_BLOCKED", "APPROVAL_REJECTED",
                "APPROVAL_EXPIRED", "APPROVAL_PENDING", "QUALITY_LOW", "GROUNDING_LOW",
                "CONTROL_CANCELLED", "CONTROL_PAUSED", "UNKNOWN");
    }
}
