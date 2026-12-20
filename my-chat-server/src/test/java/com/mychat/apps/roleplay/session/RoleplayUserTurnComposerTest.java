package com.mychat.apps.roleplay.session;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 用户气泡文案：一行一气泡、话语/动作背景分类、补充在前/后、标记不污染正文。 */
class RoleplayUserTurnComposerTest {

    @Test
    void shouldComposeSupplementBeforeSpeechByDefault() {
        String text = RoleplayUserTurnComposer.compose(
                "你怎么会知道那个名字？\n还有，你是谁？",
                "我下意识退了半步，攥紧衣角", true);

        assertThat(text).isEqualTo("""
                【动作/背景】我下意识退了半步，攥紧衣角
                【话语】你怎么会知道那个名字？
                【话语】还有，你是谁？""");
    }

    @Test
    void shouldComposeSpeechFirstWhenRequested() {
        String text = RoleplayUserTurnComposer.compose("你好", "推门进来\n环顾四周", false);

        assertThat(text).isEqualTo("""
                【话语】你好
                【动作/背景】推门进来
                【动作/背景】环顾四周""");
    }

    @Test
    void shouldAllowSupplementOnlyAndRejectEmpty() {
        assertThat(RoleplayUserTurnComposer.compose("  ", "站在门口", true))
                .isEqualTo("【动作/背景】站在门口");
        assertThat(RoleplayUserTurnComposer.compose(null, "站在门口", false))
                .isEqualTo("【动作/背景】站在门口");
        assertThatThrownBy(() -> RoleplayUserTurnComposer.compose(" \n ", " ", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("请输入话语或动作/背景");
    }

    @Test
    void shouldPrefixUserSuppliedMarkerLikeLineAsSpeech() {
        String text = RoleplayUserTurnComposer.compose("【动作/背景】不是标记", null, true);

        assertThat(text).isEqualTo("【话语】【动作/背景】不是标记");
    }
}
