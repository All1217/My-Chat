package com.mychat.config;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 按供应商决定「让模型输出思考」的请求参数。
 * <p>
 * 为什么集中在请求侧：Spring AI 2.1 已经把读取侧统一成
 * {@code AssistantMessage.getReasoning()}，多厂商差异只剩「怎么开口要」。
 * 因此新增一家供应商时，只在本类加一行，不改读取与前端。
 * <p>
 * 各家的开关字段名不统一，规则如下（未实测支持的保持「不传」，宁可无思考也不让请求 400）：
 * <table>
 *   <tr><th>provider</th><th>开启</th><th>关闭</th></tr>
 *   <tr><td>deepseek</td><td>{@code thinking.type=enabled}</td><td>{@code thinking.type=disabled}</td></tr>
 *   <tr><td>qwen / siliconflow</td><td>{@code enable_thinking=true}</td><td>不传</td></tr>
 *   <tr><td>openai</td><td>走 options 的 {@code reasoningEffort}</td><td>不设</td></tr>
 *   <tr><td>ollama</td><td>不传</td><td>不传</td></tr>
 *   <tr><td>custom / 未知</td><td>保留 base 原样</td><td>保留 base 原样</td></tr>
 * </table>
 */
public final class ReasoningRequestPolicy {

    /** 火山 / DeepSeek 代理风格：thinking.type。 */
    private static final String MODE_THINKING = "thinking";

    /** DashScope / 硅基流动风格：enable_thinking。 */
    private static final String MODE_ENABLE_THINKING = "enable_thinking";

    /** 需要 OpenAI reasoningEffort 的模型名（o 系列 / gpt-5 及以上）。 */
    private static final Pattern OPENAI_REASONING_MODEL =
            Pattern.compile("^(o\\d|gpt-5)", Pattern.CASE_INSENSITIVE);

    private ReasoningRequestPolicy() {
    }

    /**
     * 合并出最终的 extra-body。
     *
     * @param provider 目录行的 provider（大小写不敏感，可空）
     * @param base     来自 YAML 的原始 extra-body（可空）
     * @param enabled  全局开关
     */
    public static Map<String, Object> extraBody(String provider, Map<String, Object> base,
                                                boolean enabled) {
        Map<String, Object> merged = base == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(base);
        String key = normalize(provider);
        if (key == null) {
            return merged;
        }
        switch (key) {
            case LlmProviderPresets.DEEPSEEK -> applyThinkingMode(merged, enabled);
            case LlmProviderPresets.QWEN, LlmProviderPresets.SILICONFLOW ->
                    applyEnableThinkingMode(merged, enabled);
            case LlmProviderPresets.OPENAI -> applyOpenAiMode(merged);
            case LlmProviderPresets.OLLAMA -> applyNoneMode(merged);
            default -> {
                // 自定义供应商：不动 base，尊重 YAML 里已写的字段
            }
        }
        return merged;
    }

    /**
     * 该模型是否需要用 OpenAI 的 reasoningEffort 表达「要思考」；不需要时返回 {@code null}。
     */
    public static String reasoningEffort(String provider, String modelId, boolean enabled) {
        if (!enabled || !LlmProviderPresets.OPENAI.equals(normalize(provider)) || modelId == null) {
            return null;
        }
        return OPENAI_REASONING_MODEL.matcher(modelId.trim()).find() ? "medium" : null;
    }

    /** thinking.type 风格：两个方向都显式给。 */
    private static void applyThinkingMode(Map<String, Object> body, boolean enabled) {
        body.remove(MODE_ENABLE_THINKING);
        // 保留用户自配的其它 thinking 子字段（如 budget），只改 type
        Object current = body.get(MODE_THINKING);
        Map<String, Object> thinking = new LinkedHashMap<>();
        if (current instanceof Map<?, ?> map) {
            map.forEach((k, v) -> thinking.put(String.valueOf(k), v));
        }
        thinking.put("type", enabled ? "enabled" : "disabled");
        body.put(MODE_THINKING, thinking);
    }

    /** enable_thinking 风格：只在开启时给，关闭时删掉以免默认值被改写。 */
    private static void applyEnableThinkingMode(Map<String, Object> body, boolean enabled) {
        body.remove(MODE_THINKING);
        if (enabled) {
            body.put(MODE_ENABLE_THINKING, Boolean.TRUE);
        } else {
            body.remove(MODE_ENABLE_THINKING);
        }
    }

    /** OpenAI 官方：思考由 reasoningEffort 表达，extra-body 里不能出现这些键。 */
    private static void applyOpenAiMode(Map<String, Object> body) {
        body.remove(MODE_THINKING);
        body.remove(MODE_ENABLE_THINKING);
    }

    /** Ollama：没有思考开关，清掉不认识的字段更安全。 */
    private static void applyNoneMode(Map<String, Object> body) {
        body.remove(MODE_THINKING);
        body.remove(MODE_ENABLE_THINKING);
    }

    /** provider 规范化：空白 / null → null，其余转小写去空格。 */
    private static String normalize(String provider) {
        if (provider == null || provider.isBlank()) {
            return null;
        }
        return provider.trim().toLowerCase(Locale.ROOT);
    }
}
