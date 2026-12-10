package com.mychat.agent.capability;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** worker 答复上限：必须落在编排器「最新一步」预算内，避免靠 recall 反复回读。 */
class ProfileToolCapabilityTest {

    /** 未超限时原样返回。 */
    @Test
    void shouldKeepShortReplyUntouched() {
        String reply = "1. 结论要点\n- 一条";
        assertThat(ProfileToolCapability.capReply(reply)).isEqualTo(reply);
    }

    /** 超限时截断，且总长不超过上限、保留可读的截断提示。 */
    @Test
    void shouldCapLongReplyWithinBudget() {
        String reply = "x".repeat(ProfileToolCapability.MAX_WORKER_REPLY_CHARS + 500);

        String capped = ProfileToolCapability.capReply(reply);

        assertThat(capped.length()).isLessThanOrEqualTo(ProfileToolCapability.MAX_WORKER_REPLY_CHARS);
        assertThat(capped).contains("已截断").contains("更聚焦的检索");
    }

    /** null 安全。 */
    @Test
    void shouldTreatNullAsEmpty() {
        assertThat(ProfileToolCapability.capReply(null)).isEmpty();
    }
}
