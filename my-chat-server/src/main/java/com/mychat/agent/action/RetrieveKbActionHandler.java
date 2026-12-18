package com.mychat.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.common.ChatCitation;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RagContext;
import com.mychat.service.knowledge.api.RetrievalHit;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.MemoryAdvisor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统一知识库检索 Action，保留 scope 与 citations。 */
@Component
public class RetrieveKbActionHandler implements AgentActionHandler {

    private final ChatClient ragChatClient;
    private final KnowledgeFacade knowledgeFacade;

    /** 注入 RAG 客户端和知识库公开门面。 */
    public RetrieveKbActionHandler(
            @Qualifier("ragChatClient") ChatClient ragChatClient,
            KnowledgeFacade knowledgeFacade) {
        this.ragChatClient = ragChatClient;
        this.knowledgeFacade = knowledgeFacade;
    }

    /** 返回动作描述。 */
    @Override
    public AgentAction action() {
        return new AgentAction("retrieve_kb", "查询已绑定知识库",
                "{\"instruction\":\"string\",\"kbScope\":\"catalog|vector\"}",
                "text", AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 复用原检索优先级和 RAG 生成路径。 */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        if (!StringUtils.hasText(request.context().kbId())) {
            throw new IllegalArgumentException("retrieve_kb 需要 kbId");
        }
        String scope = String.valueOf(decision.parameters().getOrDefault("kbScope", "vector"));
        String message = ActionPromptSupport.message(request, decision);
        RagContext rag = knowledgeFacade.buildRagContext(
                request.context().kbId(), request.input(), KbScope.from(scope));
        String content = ragChatClient.prompt()
                .user(message + "\n\n【知识库材料】\n" + rag.promptBlock())
                .advisors(advisor -> advisor.param(
                        MemoryAdvisor.CONVERSATION_ID,
                        "agent:" + request.context().runId() + ":" + stepIndex))
                .call()
                .content();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("kbScope", scope);
        metadata.put("citations", toCitations(rag.citations()));
        metadata.put("toolCalls", 1);
        metadata.put("toolName", "knowledge-retrieval");
        return new AgentStepResult(stepIndex, action().id(), AgentStepResult.Status.SUCCEEDED,
                content == null ? "" : content, null, metadata);
    }

    /** 把知识库公开命中映射为公共引用模型，保持既有 JSON 字段兼容。 */
    private static List<ChatCitation> toCitations(List<RetrievalHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        List<ChatCitation> out = new ArrayList<>(hits.size());
        for (RetrievalHit hit : hits) {
            ChatCitation citation = new ChatCitation();
            if (hit != null) {
                citation.setText(hit.getText());
                citation.setScore(hit.getScore());
                citation.setFilename(hit.getFilename());
                citation.setDocumentId(hit.getDocumentId());
                citation.setKbId(hit.getKbId());
                citation.setChunkId(hit.getChunkId());
                citation.setParentId(hit.getParentId());
                citation.setSummary(hit.getSummary());
                citation.setKind(hit.getKind());
                citation.setRank(hit.getRank());
            }
            out.add(citation);
        }
        return out;
    }
}
