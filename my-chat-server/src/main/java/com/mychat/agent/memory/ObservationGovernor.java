package com.mychat.agent.memory;

import com.mychat.agent.api.AgentStepResult;
import com.mychat.common.ChatCitation;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 确定性观察治理：不调模型，只做契约/引用/首屏抽取、去重与失败折叠。 */
@Component
public class ObservationGovernor {

    private static final int FACT_CHARS = 300;
    private static final int ARTIFACT_CHARS = 200;

    /** 把一步观察治理成事实、产物与废弃项；seen 是从去重键到步骤号的映射。 */
    public ObservationDigest govern(AgentStepResult step, Map<String, Integer> seen) {
        if (step == null) {
            return new ObservationDigest(List.of(), List.of(), List.of(), "", 0);
        }
        String observation = normalize(step.observation());
        String dedupeKey = sha(observation);
        int originalChars = observation.length();
        if (!observation.isBlank() && seen != null && seen.containsKey(dedupeKey)) {
            MemoryItem duplicate = new MemoryItem(MemoryKind.DISCARDED,
                    "dup:s" + step.index(), step.index(), MemoryStatus.DUPLICATE,
                    "与第 " + seen.get(dedupeKey) + " 步观察相同（sha "
                            + dedupeKey.substring(0, 8) + "）",
                    Map.of("dupOf", seen.get(dedupeKey), "dedupeKey", dedupeKey),
                    originalChars);
            return new ObservationDigest(List.of(), List.of(), List.of(duplicate),
                    dedupeKey, originalChars);
        }
        if (step.status() == AgentStepResult.Status.FAILED) {
            String reason = step.errorMessage() == null || step.errorMessage().isBlank()
                    ? clip(observation, FACT_CHARS) : step.errorMessage();
            MemoryItem failed = new MemoryItem(MemoryKind.DISCARDED,
                    "failed:s" + step.index(), step.index(), MemoryStatus.REFUTED,
                    "动作失败：" + clip(reason, FACT_CHARS),
                    Map.of("actionId", step.actionId(), "dedupeKey", dedupeKey),
                    originalChars);
            return new ObservationDigest(List.of(), List.of(), List.of(failed),
                    dedupeKey, originalChars);
        }

        List<MemoryItem> facts = new ArrayList<>();
        List<MemoryItem> artifacts = new ArrayList<>();
        String stableKey = text(step.metadata().get("memoryKey"));
        String factKey = stableKey.isBlank()
                ? null : "fact:" + stableKey;
        String contract = text(step.metadata().get("outputContract"));
        if (!contract.isBlank()) {
            facts.add(new MemoryItem(MemoryKind.FACT,
                    factKey == null ? "contract:s" + step.index() : factKey,
                    step.index(), MemoryStatus.ACTIVE,
                    "输出契约 " + contract + "，决策 " + text(step.metadata().get("decisionCount"))
                            + " 条",
                    Map.of("outputContract", contract), originalChars));
        } else {
            List<?> citations = citations(step.metadata().get("citations"));
            if (!citations.isEmpty()) {
                String factText = clip("检索命中 " + citations.size() + " 条："
                        + citations.stream().limit(3)
                        .map(ObservationGovernor::citationText)
                        .collect(Collectors.joining("；")), FACT_CHARS);
                facts.add(new MemoryItem(MemoryKind.FACT,
                        factKey == null ? "citations:s" + step.index() : factKey,
                        step.index(), MemoryStatus.ACTIVE,
                        factText,
                        Map.of("citationCount", citations.size()), originalChars));
            } else {
                facts.add(new MemoryItem(MemoryKind.FACT,
                        factKey == null ? "obs:s" + step.index() : factKey,
                        step.index(), MemoryStatus.ACTIVE,
                        observation.isBlank() ? "（空观察）" : clip(observation, FACT_CHARS),
                        Map.of("actionId", step.actionId()), originalChars));
            }
        }
        if (!observation.isBlank()) {
            artifacts.add(new MemoryItem(MemoryKind.ARTIFACT,
                    stableKey.isBlank()
                            ? "art:s" + step.index() + "#" + step.actionId()
                            : "art:" + stableKey,
                    step.index(), MemoryStatus.ACTIVE, clip(observation, ARTIFACT_CHARS),
                    detail(step, dedupeKey, originalChars), originalChars));
        }
        return new ObservationDigest(facts, artifacts, List.of(), dedupeKey, originalChars);
    }

    /** 只保留来源与统计，不把全文塞进 detail。 */
    private static Map<String, Object> detail(AgentStepResult step, String dedupeKey,
                                              int originalChars) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("actionId", step.actionId());
        detail.put("dedupeKey", dedupeKey);
        detail.put("originalChars", originalChars);
        detail.put("toolCalls", step.metadata().getOrDefault("toolCalls", 0));
        return detail;
    }

    /** citations 可能是 List 或单值；非集合按空处理。 */
    private static List<?> citations(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    /** 引用转稳定摘要文本：ChatCitation 只取来源标识，避免 DTO toString 随字段扩张。 */
    private static String citationText(Object citation) {
        if (citation instanceof ChatCitation c) {
            String filename = c.getFilename() == null ? "" : c.getFilename().trim();
            String documentId = c.getDocumentId() == null ? "" : c.getDocumentId().trim();
            String kind = c.getKind() == null ? "" : c.getKind().trim();
            StringBuilder sb = new StringBuilder();
            if (!filename.isEmpty()) {
                sb.append(filename);
            }
            if (!documentId.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append('#');
                }
                sb.append(documentId);
            }
            if (!kind.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append('(').append(kind).append(')');
                } else {
                    sb.append(kind);
                }
            }
            return sb.length() == 0 ? "（无来源）" : sb.toString();
        }
        return String.valueOf(citation);
    }

    /** 安全文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 统一换行并去首尾空白。 */
    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r\n", "\n").replace('\r', '\n').strip();
    }

    /** 头部裁剪；不追加标记，保证长度上限。 */
    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 去重键：SHA-256 前 16 位。 */
    static String sha(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (Exception exception) {
            throw new IllegalStateException("生成观察去重键失败", exception);
        }
    }
}
