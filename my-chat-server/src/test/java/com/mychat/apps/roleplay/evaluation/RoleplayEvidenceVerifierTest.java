package com.mychat.apps.roleplay.evaluation;

import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 证据必须能在对应消息里逐字找到。 */
class RoleplayEvidenceVerifierTest {

    private final RoleplayEvidenceVerifier verifier = new RoleplayEvidenceVerifier();

    /** 原句命中则 verified=true。 */
    @Test
    void shouldVerifyExactQuote() {
        RoleplayEvaluationPayload payload = payload("（她抬头看了你一眼）你来了。");
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(payload, transcript());

        assertThat(result.get("persona_consistency").verified()).isTrue();
    }

    /** 编造的原句不能通过。 */
    @Test
    void shouldRejectFabricatedQuote() {
        RoleplayEvaluationPayload payload = payload("这句话根本没有出现过。");
        Map<String, RoleplayEvidenceVerifier.DimensionCheck> result = verifier.verify(payload, transcript());

        assertThat(result.get("persona_consistency").verified()).isFalse();
    }

    /** 构造一条评估载荷。 */
    private RoleplayEvaluationPayload payload(String quote) {
        return new RoleplayEvaluationPayload(
                List.of(new RoleplayEvaluationPayload.Dimension(
                        "persona_consistency", 4, "保持角色",
                        List.of(new RoleplayEvaluationPayload.Evidence(0, "ASSISTANT", quote)))),
                "总评", List.of(), 0.8, List.of());
    }

    /** 两条消息的 transcript。 */
    private List<RoleplayMessageVO> transcript() {
        return List.of(
                new RoleplayMessageVO(0, "ASSISTANT", "（她抬头看了你一眼）你来了。"),
                new RoleplayMessageVO(1, "USER", "嗯，今天有点晚。"));
    }
}
