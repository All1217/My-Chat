package com.mychat.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.capability.ProfileToolCapability;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/** 按请求场景执行受限的联网查询动作。 */
@Component
public class SearchActionHandler implements AgentActionHandler {

    private final ProfileToolCapability capability;

    /** 注入受限 Profile 工具能力。 */
    public SearchActionHandler(ProfileToolCapability capability) {
        this.capability = capability;
    }

    /** 返回动作描述；worker 只返回证据包，最终答复由编排器汇总。 */
    @Override
    public AgentAction action() {
        return new AgentAction("search",
                "网页搜索和只读远程信息查询。worker 只返回证据包，最终答复由编排器汇总",
                "{\"instruction\":\"string\"}", "text", AgentAction.SideEffectLevel.READ_ONLY);
    }

    /** 动作挂载的工具组。 */
    @Override
    public Set<String> toolGroups() {
        return Set.of("web-search", "mcp");
    }

    /** 执行联网查询。 */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String message = ActionPromptSupport.message(request, decision);
        ProfileToolCapability.WorkerReply reply = capability.execute(
                request.context().scenarioId(),
                request,
                message,
                Set.of("web-search", "mcp"),
                stepIndex);
        return new AgentStepResult(stepIndex, action().id(), AgentStepResult.Status.SUCCEEDED,
                reply.content(), null, reply.metadata("web-search"));
    }
}
