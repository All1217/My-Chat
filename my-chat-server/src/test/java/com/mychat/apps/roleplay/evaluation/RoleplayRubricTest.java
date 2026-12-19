package com.mychat.apps.roleplay.evaluation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** rubric v2：四维、知识接地锚点与快照。 */
class RoleplayRubricTest {

    /** v2 固定四维，顺序与前端展示一致。 */
    @Test
    void shouldExposeFourDimensions() {
        assertThat(RoleplayRubric.VERSION).isEqualTo("rp-eval-v2");
        assertThat(RoleplayRubric.keys()).containsExactly(
                "persona_consistency", "communication_effect",
                "boundary_compliance", "knowledge_grounding");
        assertThat(RoleplayRubric.nameOf("knowledge_grounding")).isEqualTo("知识接地");
    }

    /** 快照包含版本、四维与知识接地锚点。 */
    @Test
    void snapshotShouldContainVersionAndGroundingAnchors() {
        String snapshot = RoleplayRubric.snapshotJson();
        assertThat(snapshot).contains("\"version\":\"rp-eval-v2\"")
                .contains("knowledge_grounding")
                .contains("编造")
                .contains("越界");
        assertThat(RoleplayRubric.schemaRules())
                .contains("knowledge_grounding")
                .contains("chunkId")
                .contains("四个维度必须齐全");
    }
}
