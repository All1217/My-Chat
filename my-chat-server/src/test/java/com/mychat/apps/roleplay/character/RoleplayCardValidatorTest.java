package com.mychat.apps.roleplay.character;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 角色卡必填、长度与占位符校验。 */
class RoleplayCardValidatorTest {

    private final RoleplayCardValidator validator = new RoleplayCardValidator();

    /** 合法卡片不抛异常。 */
    @Test
    void shouldAcceptValidCard() {
        assertThatCode(() -> validator.validate(card("{{char}}：你来了。")))
                .doesNotThrowAnyException();
    }

    /** 缺开场白拒绝。 */
    @Test
    void shouldRejectMissingFirstMessage() {
        assertThatThrownBy(() -> validator.validate(card("")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("开场白");
    }

    /** 未知占位符拒绝。 */
    @Test
    void shouldRejectUnknownPlaceholder() {
        assertThatThrownBy(() -> validator.validate(card("{{system}}：你来了。")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不支持的占位符");
    }

    /** 头像支持裁剪后的图片 data URL 或 http(s) 地址；危险协议/非法格式拒绝。 */
    @Test
    void shouldValidateAvatarFormatAndSize() {
        assertThatCode(() -> validator.validate(card("你好", "data:image/webp;base64,AAAA")))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(card("你好", "https://example.com/a.png")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> validator.validate(card("你好", "javascript:alert(1)")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("头像仅支持");
        assertThatThrownBy(() -> validator.validate(card("你好", "data:image/svg+xml;base64,AAAA")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("头像仅支持");
        assertThatThrownBy(() -> validator.validate(card("你好", "data:image/png;base64," + "A".repeat(200_001))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("头像图片过大");
    }

    /** 构造最小卡片。 */
    private RoleplayCardRequest card(String firstMessage) {
        return card(firstMessage, null);
    }

    /** 带指定头像的最小卡片。 */
    private RoleplayCardRequest card(String firstMessage, String avatarUrl) {
        return new RoleplayCardRequest(
                "林小满", "同学", "17 岁，高二学生。", "安静",
                "晚自习前的教室。", firstMessage, "", "",
                List.of("校园"), avatarUrl, Map.of());
    }
}
