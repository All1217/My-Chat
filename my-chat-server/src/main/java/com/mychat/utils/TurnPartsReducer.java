package com.mychat.utils;

import com.mychat.common.ChatStreamEvent;
import com.mychat.vo.MessagePartVO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 将本轮 NDJSON {@link ChatStreamEvent} 归约为可落库的 parts / thinking / 正文。
 * <p>
 * 与前端 {@code useChatStream.applyStreamEvent} 语义对齐，但不把 text / thinking 再塞进 parts 的正文。
 * 支持 {@code route} / {@code step} / {@code tool} / {@code thinking_delta} 片段。
 * <p>
 * 思考的归属规则：{@code thinking_delta.stepId} 指向哪一步就挂哪一步；为空则记到回合级 thinking。
 * 思考可能先于 step 事件到达，所以先按 id 累积，收尾时再统一写入 part（含截断）。
 */
public final class TurnPartsReducer {

    /** 单步思考默认上限，与 app.chat.reasoning.max-chars-per-step 默认值一致。 */
    public static final int DEFAULT_MAX_THINKING_CHARS = 8_000;

    private TurnPartsReducer() {
    }

    /**
     * @param markRunningAsCancelled 流被取消或出错时，将仍为 running 的工具标为 cancelled
     */
    public static TurnSnapshot reduce(List<ChatStreamEvent> events, boolean markRunningAsCancelled) {
        return reduce(events, markRunningAsCancelled, DEFAULT_MAX_THINKING_CHARS);
    }

    /**
     * @param maxThinkingChars 单步思考落库上限；超出截断并置 thinkingTruncated
     */
    public static TurnSnapshot reduce(List<ChatStreamEvent> events, boolean markRunningAsCancelled,
                                      int maxThinkingChars) {
        List<MessagePartVO> ordered = new ArrayList<>();
        Map<String, MessagePartVO> toolsById = new LinkedHashMap<>();
        Map<String, MessagePartVO> stepsById = new LinkedHashMap<>();
        // 先按 stepId 累积思考，收尾时统一写入 part：思考常先于 step 事件到达
        Map<String, StringBuilder> thinkingByStep = new LinkedHashMap<>();
        StringBuilder turnThinking = new StringBuilder();
        StringBuilder text = new StringBuilder();

        if (events != null) {
            for (ChatStreamEvent e : events) {
                if (e == null || e.type() == null) {
                    continue;
                }
                switch (e.type()) {
                    case ChatStreamEvent.TYPE_TEXT_DELTA -> {
                        if (e.text() != null) {
                            text.append(e.text());
                        }
                    }
                    case ChatStreamEvent.TYPE_THINKING_DELTA -> applyThinking(
                            thinkingByStep, turnThinking, e);
                    case ChatStreamEvent.TYPE_ROUTE -> applyRoute(ordered, e);
                    case ChatStreamEvent.TYPE_STEP -> applyStep(ordered, stepsById, e);
                    case ChatStreamEvent.TYPE_TOOL_CALL -> applyToolCall(ordered, toolsById, e);
                    case ChatStreamEvent.TYPE_TOOL_RESULT -> applyToolResult(ordered, toolsById, e);
                    default -> {
                        // error / done：不进入 parts
                    }
                }
            }
        }

        // 收尾一：把累积的思考写回对应步骤；只有思考、没有 step 事件的（finish 决策）补一个占位步骤
        thinkingByStep.forEach((stepId, builder) -> {
            MessagePartVO part = stepsById.get(stepId);
            if (part == null) {
                part = placeholderStep(stepId, markRunningAsCancelled ? "cancelled" : "done");
                stepsById.put(stepId, part);
                ordered.add(part);
            }
            applyThinkingText(part, builder, maxThinkingChars);
        });

        // 收尾二：仍为 running 的片段统一关闭，避免刷新后永远转圈
        if (markRunningAsCancelled) {
            for (MessagePartVO part : toolsById.values()) {
                if ("running".equals(part.getStatus())) {
                    part.setStatus("cancelled");
                }
            }
            for (MessagePartVO part : stepsById.values()) {
                if ("running".equals(part.getStatus())) {
                    part.setStatus("cancelled");
                }
            }
        } else {
            for (MessagePartVO part : toolsById.values()) {
                if ("running".equals(part.getStatus())) {
                    part.setStatus("done");
                }
            }
            for (MessagePartVO part : stepsById.values()) {
                if ("running".equals(part.getStatus())) {
                    part.setStatus("done");
                }
            }
        }

        return new TurnSnapshot(ordered, joinThinking(ordered, turnThinking), text.toString());
    }

    /** 累积思考增量：按 stepId 归并，无 stepId 记回合级。 */
    private static void applyThinking(Map<String, StringBuilder> thinkingByStep,
                                      StringBuilder turnThinking,
                                      ChatStreamEvent e) {
        if (e.text() == null || e.text().isEmpty()) {
            return;
        }
        String stepId = e.stepId() != null ? e.stepId() : e.id();
        if (stepId == null || stepId.isBlank()) {
            turnThinking.append(e.text());
            return;
        }
        thinkingByStep.computeIfAbsent(stepId, ignored -> new StringBuilder()).append(e.text());
    }

    /** 写入 part 的 thinking 字段，超限截断。 */
    private static void applyThinkingText(MessagePartVO part, StringBuilder builder, int maxChars) {
        String full = builder.toString();
        if (full.isBlank()) {
            return;
        }
        int limit = maxChars > 0 ? maxChars : DEFAULT_MAX_THINKING_CHARS;
        if (full.length() > limit) {
            part.setThinking(full.substring(0, limit));
            part.setThinkingTruncated(true);
            return;
        }
        part.setThinking(full);
    }

    /** 只有思考、没有 step 事件时补的占位步骤（如 finish 决策）。 */
    private static MessagePartVO placeholderStep(String stepId, String status) {
        MessagePartVO part = new MessagePartVO();
        part.setType("step");
        part.setId(stepId);
        part.setName("planner");
        part.setDisplayName("思考与决策");
        part.setStatus(status);
        return part;
    }

    /** 回合级 thinking 字段：各步思考按序拼接，保留旧字段语义。 */
    private static String joinThinking(List<MessagePartVO> ordered, StringBuilder turnThinking) {
        StringBuilder joined = new StringBuilder();
        for (MessagePartVO part : ordered) {
            if (part.getThinking() == null || part.getThinking().isBlank()) {
                continue;
            }
            if (!joined.isEmpty()) {
                joined.append("\n\n");
            }
            joined.append(part.getThinking());
        }
        if (!turnThinking.isEmpty()) {
            if (!joined.isEmpty()) {
                joined.append("\n\n");
            }
            joined.append(turnThinking);
        }
        return joined.isEmpty() ? null : joined.toString();
    }

    private static void applyRoute(List<MessagePartVO> ordered, ChatStreamEvent e) {
        MessagePartVO part = new MessagePartVO();
        part.setType("route");
        part.setId(e.stepId() != null ? e.stepId() : "route-" + UUID.randomUUID());
        part.setName(e.name() != null ? e.name() : "general");
        part.setStatus("done");
        part.setResultPreview(e.text());
        ordered.add(part);
    }

    /** Orchestrator / 质量环步骤 → parts.type=step */
    private static void applyStep(List<MessagePartVO> ordered,
                                  Map<String, MessagePartVO> stepsById,
                                  ChatStreamEvent e) {
        String id = e.stepId() != null ? e.stepId()
                : e.id() != null ? e.id() : "step-" + UUID.randomUUID();
        boolean isNew = !stepsById.containsKey(id);
        MessagePartVO part = stepsById.computeIfAbsent(id, ignored -> new MessagePartVO());
        part.setType("step");
        part.setId(id);
        part.setName(e.name() != null ? e.name() : "unknown");
        part.setStatus(publicStatus(e.status(), "done"));
        part.setArgs(e.args());
        part.setParentStepId(e.parentStepId());
        part.setDisplayName(e.displayName());
        part.setElapsedMs(e.elapsedMs());
        StringBuilder preview = new StringBuilder();
        if (e.preview() != null && !e.preview().isBlank()) {
            preview.append(e.preview());
        }
        if (!preview.isEmpty()) {
            part.setResultPreview(preview.toString());
        }
        if (e.truncated() != null) {
            part.setTruncated(e.truncated());
        }
        if (isNew) {
            ordered.add(part);
        }
    }

    private static void applyToolCall(
            List<MessagePartVO> ordered,
            Map<String, MessagePartVO> toolsById,
            ChatStreamEvent e) {
        String id = e.stepId() != null ? e.stepId() : e.id();
        if (id == null || id.isBlank()) {
            return;
        }
        boolean isNew = !toolsById.containsKey(id);
        MessagePartVO part = toolsById.computeIfAbsent(id, ignored -> {
            MessagePartVO p = new MessagePartVO();
            p.setType("tool");
            p.setId(id);
            p.setStatus("running");
            return p;
        });
        if (e.name() != null) {
            part.setName(e.name());
        }
        if (e.args() != null) {
            part.setArgs(e.args());
        }
        part.setParentStepId(e.parentStepId());
        part.setDisplayName(e.displayName());
        part.setElapsedMs(e.elapsedMs());
        if (!"done".equals(part.getStatus()) && !"error".equals(part.getStatus())) {
            part.setStatus("running");
        }
        if (isNew) {
            ordered.add(part);
        }
    }

    private static void applyToolResult(
            List<MessagePartVO> ordered,
            Map<String, MessagePartVO> toolsById,
            ChatStreamEvent e) {
        String id = e.stepId() != null ? e.stepId() : e.id();
        if (id == null || id.isBlank()) {
            return;
        }
        boolean isNew = !toolsById.containsKey(id);
        MessagePartVO part = toolsById.computeIfAbsent(id, ignored -> {
            MessagePartVO p = new MessagePartVO();
            p.setType("tool");
            p.setId(id);
            return p;
        });
        if (e.name() != null) {
            part.setName(e.name());
        }
        boolean ok = Boolean.TRUE.equals(e.ok());
        part.setOk(ok);
        part.setStatus(publicStatus(e.status(), ok ? "done" : "error"));
        part.setResultPreview(unwrapToolPreview(e.preview()));
        part.setParentStepId(e.parentStepId());
        part.setDisplayName(e.displayName());
        part.setElapsedMs(e.elapsedMs());
        if (e.truncated() != null) {
            part.setTruncated(e.truncated());
        }
        if (isNew) {
            ordered.add(part);
        }
    }

    /**
     * 与前端 unwrapToolPreview 一致：剥掉一层多余的 JSON 字符串包装。
     */
    public static String unwrapToolPreview(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String s = raw.trim();
        if (s.length() >= 2 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper =
                        new com.fasterxml.jackson.databind.ObjectMapper();
                Object once = mapper.readValue(s, Object.class);
                if (once instanceof String str) {
                    return str;
                }
            } catch (Exception ignored) {
                // 非合法 JSON 则原样返回
            }
        }
        return raw;
    }

    /** 将扩展状态映射为旧前端可识别状态。 */
    private static String publicStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        return switch (status) {
            case "PENDING", "RUNNING" -> "running";
            case "SUCCEEDED", "SKIPPED" -> "done";
            case "FAILED" -> "error";
            case "CANCELLED" -> "cancelled";
            default -> fallback;
        };
    }

    public record TurnSnapshot(List<MessagePartVO> parts, String thinking, String assistantText) {
        public boolean hasTrajectory() {
            return (parts != null && !parts.isEmpty())
                    || (thinking != null && !thinking.isBlank());
        }
    }
}
