package com.mychat.agent.eval;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 证据回验：judge 输出的 quote 必须能在目标材料中逐字（忽略空白与常见标点）找到。
 * <p>
 * 未验证证据 → 对应维度标记 verified=false、汇总加 EVIDENCE_UNVERIFIED，并触发人工复核。
 */
@Component
public class AgentEvalEvidenceVerifier {

    /** 校验结果：维度明细（含 verified）+ flags + 均分/最低分。 */
    public record Result(List<Map<String, Object>> dimensions, List<String> flags,
                         double average, int minScore, boolean anyUnverified,
                         boolean anyVerified) {
    }

    /** 校验并组装维度明细。 */
    public Result verify(JudgePayload payload, List<AgentEvalRubric.Dim> dims, String material) {
        String normalizedMaterial = normalize(material);
        List<Map<String, Object>> dimensions = new ArrayList<>();
        Set<String> flags = new LinkedHashSet<>();
        if (payload != null && payload.flags() != null) {
            for (String flag : payload.flags()) {
                if (flag != null && !flag.isBlank()) {
                    flags.add(flag.trim());
                }
            }
        }
        Map<String, JudgePayload.JudgeDimension> byKey = new LinkedHashMap<>();
        if (payload != null && payload.dimensions() != null) {
            for (JudgePayload.JudgeDimension dim : payload.dimensions()) {
                if (dim != null && dim.key() != null) {
                    byKey.put(dim.key(), dim);
                }
            }
        }
        double sum = 0;
        int min = 5;
        int count = 0;
        boolean anyUnverified = false;
        boolean anyVerified = false;
        for (AgentEvalRubric.Dim spec : dims) {
            JudgePayload.JudgeDimension dim = byKey.get(spec.key());
            int score = dim == null || dim.score() == null
                    ? 1 : Math.max(1, Math.min(5, dim.score()));
            sum += score;
            min = Math.min(min, score);
            count++;
            List<Map<String, Object>> evidenceOut = new ArrayList<>();
            if (dim != null && dim.evidence() != null) {
                for (JudgePayload.JudgeEvidence item : dim.evidence()) {
                    if (item == null) {
                        continue;
                    }
                    String quote = item.quote() == null ? "" : item.quote().trim();
                    boolean verified = !quote.isEmpty()
                            && normalizedMaterial.contains(normalize(quote));
                    anyVerified |= verified;
                    anyUnverified |= !verified;
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("quote", AgentEvalSanitizer.truncate(quote, 300));
                    row.put("verified", verified);
                    if (item.stepId() != null && !item.stepId().isBlank()) {
                        row.put("stepId", item.stepId().trim());
                    }
                    if (item.chunkId() != null && !item.chunkId().isBlank()) {
                        row.put("chunkId", item.chunkId().trim());
                    }
                    if (item.filename() != null && !item.filename().isBlank()) {
                        row.put("filename", item.filename().trim());
                    }
                    evidenceOut.add(row);
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("key", spec.key());
            out.put("label", spec.label());
            out.put("score", score);
            out.put("max", 5);
            out.put("comment", dim == null || dim.comment() == null
                    ? "judge 未返回该维度" : AgentEvalSanitizer.truncate(dim.comment(), 300));
            out.put("evidence", evidenceOut);
            out.put("verified", !evidenceOut.isEmpty()
                    && evidenceOut.stream().allMatch(row -> Boolean.TRUE.equals(row.get("verified"))));
            dimensions.add(out);
        }
        if (anyUnverified) {
            flags.add("EVIDENCE_UNVERIFIED");
        }
        if (payload != null && payload.confidence() != null && payload.confidence() < 0.5) {
            flags.add("LOW_CONFIDENCE");
        }
        double average = count == 0 ? 0 : Math.round(sum / count * 100.0) / 100.0;
        return new Result(dimensions, new ArrayList<>(flags), average, count == 0 ? 0 : min,
                anyUnverified, anyVerified);
    }

    /** 归一化：去除空白与常见标点，便于原句匹配。 */
    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[\\s\\u3000]", "")
                .replaceAll("[，。、“”‘’「」『』：:；;,.!?！？\"'（）()\\[\\]【】]", "");
    }
}
