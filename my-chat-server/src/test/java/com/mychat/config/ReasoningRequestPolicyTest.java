package com.mychat.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求侧思考参数：按 provider 选开关字段，关闭时不能残留 enabled。
 */
class ReasoningRequestPolicyTest {

    /** DeepSeek 风格：开启写 thinking.type=enabled。 */
    @Test
    void deepseekEnabledWritesThinkingEnabled() {
        Map<String, Object> body = ReasoningRequestPolicy.extraBody(
                "deepseek", Map.of("thinking", Map.of("type", "disabled")), true);

        assertThat(body).containsKey("thinking");
        assertThat(asMap(body.get("thinking"))).containsEntry("type", "enabled");
    }

    /** 关闭时退回 disabled，行为与改造前一致。 */
    @Test
    void deepseekDisabledWritesThinkingDisabled() {
        Map<String, Object> body = ReasoningRequestPolicy.extraBody(
                "DeepSeek", Map.of("thinking", Map.of("type", "enabled")), false);

        assertThat(asMap(body.get("thinking"))).containsEntry("type", "disabled");
    }

    /** Qwen 风格：开启写 enable_thinking，且清掉不被识别的 thinking 键。 */
    @Test
    void qwenEnabledUsesEnableThinking() {
        Map<String, Object> body = ReasoningRequestPolicy.extraBody(
                "qwen", Map.of("thinking", Map.of("type", "disabled")), true);

        assertThat(body).doesNotContainKey("thinking");
        assertThat(body).containsEntry("enable_thinking", Boolean.TRUE);
    }

    /** 关闭时不发 enable_thinking，交给服务端默认。 */
    @Test
    void qwenDisabledOmitsEnableThinking() {
        Map<String, Object> body = ReasoningRequestPolicy.extraBody("qwen", Map.of(), false);

        assertThat(body).doesNotContainKey("enable_thinking");
        assertThat(body).doesNotContainKey("thinking");
    }

    /** 自定义供应商保持 base 原样，避免误删用户自配字段。 */
    @Test
    void customKeepsBaseUntouched() {
        Map<String, Object> base = Map.of("thinking", Map.of("type", "disabled"), "foo", "bar");

        assertThat(ReasoningRequestPolicy.extraBody("my-gateway", base, true))
                .isEqualTo(base);
    }

    /** OpenAI 只在 o 系列 / gpt-5 上用 reasoningEffort。 */
    @Test
    void reasoningEffortOnlyForOpenAiReasoningModels() {
        assertThat(ReasoningRequestPolicy.reasoningEffort("openai", "o3-mini", true))
                .isEqualTo("medium");
        assertThat(ReasoningRequestPolicy.reasoningEffort("openai", "gpt-5.1", true))
                .isEqualTo("medium");
        assertThat(ReasoningRequestPolicy.reasoningEffort("openai", "gpt-4o", true)).isNull();
        assertThat(ReasoningRequestPolicy.reasoningEffort("openai", "o3-mini", false)).isNull();
        assertThat(ReasoningRequestPolicy.reasoningEffort("deepseek", "o3-mini", true)).isNull();
    }

    /** 单测内安全转 Map。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }
}
