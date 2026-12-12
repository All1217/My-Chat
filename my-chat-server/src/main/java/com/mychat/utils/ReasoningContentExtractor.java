package com.mychat.utils;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 多厂商 reasoning / thinking 内容统一提取（Spring AI 2.1 口径）。
 * <p>
 * 主路径：{@link AssistantMessage#getReasoning()} 返回的 {@link ReasoningPart}，按序取
 * {@code text()}，为空再取 {@code summary()}；OpenAI 兼容客户端把 {@code reasoning_content}
 * 与 {@code reasoning} 都映射为该类型，故 DeepSeek / OpenAI / Qwen / 硅基流动共用一套。
 * <p>
 * 兜底：{@code AssistantMessage.getMetadata()} 的 {@code reasoningContent} / {@code reasoning}
 * 字符串键（2.1 仍写一个版本，供旧数据回放）。
 * <p>
 * 注意：2.1.0 不再有 {@code getReasoningContent()} 方法，该键写在 message metadata 而非
 * generation metadata，所以旧实现的两条路径都取不到值，已删除。
 */
public final class ReasoningContentExtractor {

    /** Spring AI 过渡期写在 assistant message metadata 的总文本键。 */
    private static final String META_REASONING_CONTENT = "reasoningContent";

    /** 部分兼容服务返回的简写键。 */
    private static final String META_REASONING = "reasoning";

    private ReasoningContentExtractor() {
    }

    /**
     * 从一次完整响应里取推理全文；无则返回 {@code null}。
     */
    public static String extract(ChatResponse response) {
        if (response == null || response.getResult() == null) {
            return null;
        }
        return extract(response.getResult());
    }

    /**
     * 从单个 Generation 取推理全文。
     */
    public static String extract(Generation generation) {
        if (generation == null || generation.getOutput() == null) {
            return null;
        }
        return extract(generation.getOutput());
    }

    /**
     * 从助手消息取推理全文：优先 ordered parts，其次沉淀的 metadata 字符串。
     */
    public static String extract(AssistantMessage message) {
        if (message == null) {
            return null;
        }
        String fromParts = joinReasoningParts(message.getReasoning());
        if (StringUtils.hasText(fromParts)) {
            return fromParts;
        }
        String fallback = asNonBlankString(message.getMetadata().get(META_REASONING_CONTENT));
        return fallback != null ? fallback : asNonBlankString(message.getMetadata().get(META_REASONING));
    }

    /**
     * 拼接 reasoning parts：text 优先，空则 summary。
     * <p>
     * 流式分片同样是 {@link ReasoningPart}（{@code StreamingParts} 标 partial），
     * 因此流场景下本方法返回的是该分片的增量。
     */
    public static String joinReasoningParts(List<ReasoningPart> parts) {
        if (parts == null || parts.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        for (ReasoningPart part : parts) {
            if (part == null) {
                continue;
            }
            String piece = StringUtils.hasText(part.text()) ? part.text() : part.summary();
            if (piece != null && !piece.isEmpty()) {
                text.append(piece);
            }
        }
        return text.isEmpty() ? null : text.toString();
    }

    /**
     * 累计全文 → 只发后缀；纯增量 / 新段落 → 原样发；完全相同 → 不发。
     * <p>
     * 既能处理「每次给累计值」的供应商，也能处理「每次给增量」的供应商。
     */
    public static String nextDelta(AtomicReference<String> lastSeen, String candidate) {
        // 流式里单个空白 / 换行 token 也要保留，只有真空才算无内容
        if (candidate == null || candidate.isEmpty()) {
            return null;
        }
        String prev = lastSeen != null ? lastSeen.get() : null;
        if (prev == null || prev.isEmpty()) {
            if (lastSeen != null) {
                lastSeen.set(candidate);
            }
            return candidate;
        }
        if (candidate.equals(prev)) {
            return null;
        }
        if (candidate.startsWith(prev)) {
            String suffix = candidate.substring(prev.length());
            if (lastSeen != null) {
                lastSeen.set(candidate);
            }
            return suffix.isEmpty() ? null : suffix;
        }
        if (lastSeen != null) {
            lastSeen.set(candidate);
        }
        return candidate;
    }

    /** 非空字符串化；空白与 null 都返回 null。 */
    private static String asNonBlankString(Object value) {
        if (value == null) {
            return null;
        }
        String s = value instanceof String str ? str : String.valueOf(value);
        return StringUtils.hasText(s) ? s : null;
    }
}
