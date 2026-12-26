package com.mychat.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import com.mychat.apps.papertrade.research.PaperResearchBatchReader;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.Set;

/** PAPER_RESEARCH：研究证据 + 优先 upsertResearchCards 落库。 */
@Component
public class PaperResearchActionHandler implements AgentActionHandler {

    private final ProfileToolCapability capability;
    private final PaperResearchBatchReader batchReader;

    /** 兼容既有单参构造：不启用落库结果重建。 */
    public PaperResearchActionHandler(ProfileToolCapability capability) {
        this(capability, null);
    }

    /** 运行时构造：注入落库卡片读取器，动作 observation 以已落库结果为准。 */
    @org.springframework.beans.factory.annotation.Autowired
    public PaperResearchActionHandler(ProfileToolCapability capability, PaperResearchBatchReader batchReader) {
        this.capability = capability;
        this.batchReader = batchReader;
    }

    @Override
    public AgentAction action() {
        return new AgentAction(
                "paper_research",
                "读取搜集材料并落库研究卡片",
                "{\"instruction\":\"string\"}",
                "research_card_batch",
                AgentAction.SideEffectLevel.REVERSIBLE_WRITE);
    }

    /** 动作挂载的工具组。 */
    @Override
    public Set<String> toolGroups() {
        return Set.of("paper-market", "paper-research-feed", "paper-strategy",
                "paper-note-batch", "web-search", "mcp-crawler");
    }

    @Override
    public AgentStepResult handle(
            AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String message = ActionPromptSupport.message(request, decision) + """

                【输出约束】
                必须调用 upsertResearchCards(runId, cardsJson) 落库；落库成功的结果会由服务端
                生成规范的 ResearchCardBatch JSON 作为本动作 observation，不要用 Markdown 总结替代。
                只有在写工具不可用或未成功落库时，才在最终答复中输出完整 ResearchCardBatch JSON：
                {"cards":[...]} 作为兜底。
                story≤80字；risks/signalTags/evidenceRefs 均为短字符串数组（evidenceRefs 禁止对象）。
                完整批次只出现在本动作结果中，不要依赖 Planner finalOutput。
                """;
        ProfileToolCapability.WorkerReply reply = capability.execute(
                request.context().scenarioId(),
                request,
                message,
                Set.of("paper-market", "paper-research-feed", "paper-strategy",
                        "paper-note-batch", "web-search", "mcp-crawler"),
                stepIndex);
        String observation = reply.content();
        String runId = request.context().businessRef();
        if (batchReader != null && StringUtils.hasText(runId)) {
            String canonical = batchReader.canonicalJson(runId);
            if (StringUtils.hasText(canonical)) {
                observation = canonical;
            }
        }
        return new AgentStepResult(
                stepIndex, action().id(), AgentStepResult.Status.SUCCEEDED,
                observation, null,
                ActionMetadata.withMemoryKey(
                        reply.metadata("paper-research"), "paper-research"));
    }
}
