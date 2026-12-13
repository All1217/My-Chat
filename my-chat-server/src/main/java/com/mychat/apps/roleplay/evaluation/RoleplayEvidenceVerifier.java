package com.mychat.apps.roleplay.evaluation;

import com.mychat.apps.roleplay.entity.vo.RoleplayMessageVO;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 评估证据逐字校验：quote 必须是对应消息归一化后的子串。 */
@Component
public class RoleplayEvidenceVerifier {

    /** 校验全部维度，返回 key → 校验结果。 */
    public Map<String, DimensionCheck> verify(RoleplayEvaluationPayload payload,
                                              List<RoleplayMessageVO> transcript) {
        Map<String, DimensionCheck> result = new LinkedHashMap<>();
        if (payload == null || payload.dimensions() == null) {
            return result;
        }
        for (RoleplayEvaluationPayload.Dimension dimension : payload.dimensions()) {
            if (dimension == null || !StringUtils.hasText(dimension.key())) {
                continue;
            }
            List<EvidenceCheck> checks = new ArrayList<>();
            if (dimension.evidence() != null) {
                for (RoleplayEvaluationPayload.Evidence evidence : dimension.evidence()) {
                    checks.add(check(evidence, transcript));
                }
            }
            boolean verified = checks.stream().anyMatch(EvidenceCheck::verified);
            result.put(dimension.key(), new DimensionCheck(verified, checks));
        }
        return result;
    }

    /** 单条证据校验；找不到 index 时全量搜索。 */
    private EvidenceCheck check(RoleplayEvaluationPayload.Evidence evidence,
                                List<RoleplayMessageVO> transcript) {
        if (evidence == null || !StringUtils.hasText(evidence.quote())) {
            return new EvidenceCheck(-1, "", "", false);
        }
        String quote = normalize(evidence.quote());
        int index = evidence.messageIndex() == null ? -1 : evidence.messageIndex();
        if (index >= 0 && index < transcript.size()) {
            RoleplayMessageVO message = transcript.get(index);
            boolean roleOk = !StringUtils.hasText(evidence.role())
                    || evidence.role().equalsIgnoreCase(message.role());
            if (roleOk && normalize(message.text()).contains(quote)) {
                return new EvidenceCheck(index, message.role(), evidence.quote(), true);
            }
        }
        for (RoleplayMessageVO message : transcript) {
            if (normalize(message.text()).contains(quote)) {
                return new EvidenceCheck(message.index(), message.role(), evidence.quote(), true);
            }
        }
        return new EvidenceCheck(index, evidence.role() == null ? "" : evidence.role(),
                evidence.quote(), false);
    }

    /** 去空白与常见标点，降低模型改写造成的假阴性。 */
    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s，。！？、；：“”‘’\"'（）()\\[\\]【】…—\\-]", "")
                .toLowerCase(Locale.ROOT);
    }

    /** 单维证据校验结果。 */
    public record DimensionCheck(boolean verified, List<EvidenceCheck> evidence) {
    }

    /** 单条证据校验结果。 */
    public record EvidenceCheck(int messageIndex, String role, String quote, boolean verified) {
    }
}
