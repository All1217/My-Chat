package com.mychat.apps.roleplay.arc;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 篇章标识归一、校验与匹配规则。 */
class RoleplayArcRulesTest {

    /** 空值/ALL 大小写/空白归一。 */
    @Test
    void shouldNormalizeArc() {
        assertThat(RoleplayArcRules.normalize(null)).isEqualTo("ALL");
        assertThat(RoleplayArcRules.normalize("  ")).isEqualTo("ALL");
        assertThat(RoleplayArcRules.normalize("all")).isEqualTo("ALL");
        assertThat(RoleplayArcRules.normalize(" ALL ")).isEqualTo("ALL");
        assertThat(RoleplayArcRules.normalize(" chapter010 ")).isEqualTo("chapter010");
    }

    /** 合法标识通过；非法字符/超长/中文拒绝。 */
    @Test
    void shouldValidateArc() {
        assertThat(RoleplayArcRules.validate("chapter010")).isEqualTo("chapter010");
        assertThat(RoleplayArcRules.validate("a_b-1")).isEqualTo("a_b-1");
        assertThat(RoleplayArcRules.validate("all")).isEqualTo("ALL");
        assertThat(RoleplayArcRules.validate(null)).isEqualTo("ALL");
        assertThatThrownBy(() -> RoleplayArcRules.validate("bad arc!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("篇章标识");
        assertThatThrownBy(() -> RoleplayArcRules.validate("a".repeat(33)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoleplayArcRules.validate("第一章"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** 匹配规则：ALL 恒匹配；具体篇章需相等；空值按 ALL。 */
    @Test
    void shouldMatchArc() {
        assertThat(RoleplayArcRules.matches("ALL", "chapter010")).isTrue();
        assertThat(RoleplayArcRules.matches(null, "chapter010")).isTrue();
        assertThat(RoleplayArcRules.matches("chapter010", "chapter010")).isTrue();
        assertThat(RoleplayArcRules.matches("chapter020", "chapter010")).isFalse();
        assertThat(RoleplayArcRules.matches("chapter010", "ALL")).isFalse();
        assertThat(RoleplayArcRules.matches("ALL", "ALL")).isTrue();
        assertThat(RoleplayArcRules.matches("chapter010", null)).isFalse();
    }
}
