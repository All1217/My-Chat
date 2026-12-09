package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.ActionOutputContract;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.ContractVerdict;
import org.springframework.stereotype.Component;

/** 搜集员动作输出硬契约：observation 必须含可解析的 ResearchCardBatch。 */
@Component
public class PaperResearchOutputContract implements ActionOutputContract {

    private static final int STORY_MAX = 80;

    private final ObjectMapper objectMapper;

    /** 注入 JSON 解析器。 */
    public PaperResearchOutputContract(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 只约束搜集员动作。 */
    @Override
    public String actionId() {
        return "paper_research";
    }

    /** 解析 observation 并校验卡片字段。 */
    @Override
    public ContractVerdict verify(AgentStepResult step) {
        if (step == null) {
            return ContractVerdict.violated("动作步骤为空");
        }
        JsonNode root = parse(step.observation());
        if (root == null || !root.has("cards") || !root.get("cards").isArray()) {
            return ContractVerdict.violated("observation 不是合法 ResearchCardBatch");
        }
        JsonNode cards = root.get("cards");
        for (int index = 0; index < cards.size(); index++) {
            JsonNode card = cards.get(index);
            String symbol = card.path("symbol").asText("");
            if (symbol.isBlank()) {
                return ContractVerdict.violated("第 " + (index + 1) + " 张卡片缺少 symbol");
            }
            if (card.path("story").asText("").length() > STORY_MAX) {
                return ContractVerdict.violated("第 " + (index + 1) + " 张卡片 story 超过 80 字");
            }
            String arrayError = requireStringArray(card, index);
            if (arrayError != null) {
                return ContractVerdict.violated(arrayError);
            }
        }
        return ContractVerdict.passed(cards.size());
    }

    /** risks/signalTags/evidenceRefs 必须是字符串数组（缺省按空）。 */
    private String requireStringArray(JsonNode card, int index) {
        for (String field : new String[]{"risks", "signalTags", "evidenceRefs"}) {
            JsonNode node = card.get(field);
            if (node == null || node.isNull()) {
                continue;
            }
            if (!node.isArray()) {
                return "第 " + (index + 1) + " 张卡片 " + field + " 不是数组";
            }
            for (JsonNode item : node) {
                if (!item.isTextual()) {
                    return "第 " + (index + 1) + " 张卡片 " + field + " 含非字符串项";
                }
            }
        }
        return null;
    }

    /** 优先整体解析，失败时从 observation 中截取含 cards 的 JSON 对象。 */
    private JsonNode parse(String observation) {
        if (observation == null || observation.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(observation);
        } catch (Exception ignored) {
            // 模型常在 JSON 前后带说明，尝试截取
        }
        int cards = observation.indexOf("\"cards\"");
        if (cards < 0) {
            return null;
        }
        int start = observation.lastIndexOf('{', cards);
        int end = observation.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return objectMapper.readTree(observation.substring(start, end + 1));
        } catch (Exception exception) {
            return null;
        }
    }
}
