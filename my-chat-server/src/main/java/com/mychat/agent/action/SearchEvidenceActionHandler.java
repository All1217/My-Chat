package com.mychat.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.artifact.ArtifactStore;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只读证据检索动作：在本次 Run 的证据库里按关键词检索，返回 id/snippet/tokens。 */
@Component
public class SearchEvidenceActionHandler implements AgentActionHandler {

    private static final int DEFAULT_LIMIT = 5;

    private final ArtifactStore store;

    /** 注入证据存储。 */
    public SearchEvidenceActionHandler(ArtifactStore store) {
        this.store = store;
    }

    /** 动作声明：只读、无额外工具组。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "search_evidence",
                "在本次 Run 的证据库中按关键词检索",
                "{\"query\":\"...\",\"limit\":5}",
                "artifact",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    /**
     * 从 parameters 取 query/limit，返回命中列表文本；无命中明确提示而不是静默空串。
     */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String query = text(decision.parameters().get("query"));
        if (query.isBlank()) {
            String message = "缺少检索关键词（参数 query）";
            return new AgentStepResult(stepIndex, action().id(),
                    AgentStepResult.Status.FAILED, message, message, Map.of());
        }
        int limit = nonNegativeInt(decision.parameters().get("limit"), DEFAULT_LIMIT);
        if (limit <= 0) {
            limit = DEFAULT_LIMIT;
        }
        List<ArtifactStore.Hit> hits = store.search(request.context().runId(), query, limit);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("searchQuery", query);
        metadata.put("searchHitCount", hits.size());
        List<String> ids = new ArrayList<>(hits.size());
        for (ArtifactStore.Hit hit : hits) {
            ids.add(hit.id());
        }
        metadata.put("searchHitIds", ids);
        return new AgentStepResult(stepIndex, action().id(),
                AgentStepResult.Status.SUCCEEDED, render(query, hits), null, metadata);
    }

    /** 命中列表文本；无命中给出一条可执行的下一步提示。 */
    private static String render(String query, List<ArtifactStore.Hit> hits) {
        if (hits.isEmpty()) {
            return "【证据检索 \"" + query + "\"｜无命中】\n"
                    + "本次 Run 暂无包含该关键词的证据；不要用同一关键词重复检索，"
                    + "请直接说明无结果，或换关键词/先执行 search、retrieve_kb 产生证据。";
        }
        StringBuilder text = new StringBuilder("【证据检索 \"")
                .append(query).append("\"｜命中 ").append(hits.size()).append(" 条】");
        for (ArtifactStore.Hit hit : hits) {
            text.append("\n- id=").append(hit.id())
                    .append("｜tokens=").append(hit.tokens())
                    .append("｜").append(hit.snippet());
        }
        text.append("\n用 read_artifact 按 id 读取全文。");
        return text.toString();
    }

    /** 解析非负整数参数；缺失/非法按默认值。 */
    private static int nonNegativeInt(Object raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Math.max(0, Integer.parseInt(String.valueOf(raw).trim()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** 安全转文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
