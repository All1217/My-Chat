package com.mychat.apps.roleplay.agent;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.eval.EvaluationLinkResolver;
import com.mychat.entity.po.AgentRun;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 角色扮演关联解析：每 Run 对应会话，业务评估为会话级复盘。 */
@Component
public class RoleplayEvaluationLinkResolver implements EvaluationLinkResolver {

    /** 负责角色扮演场景。 */
    @Override
    public List<AgentScenarioId> scenarios() {
        return List.of(AgentScenarioId.ROLEPLAY);
    }

    /** 会话与复盘链接。 */
    @Override
    public List<LinkedObject> links(AgentRun run) {
        List<LinkedObject> out = new ArrayList<>();
        String sessionId = run.getBusinessRef();
        if (sessionId == null || sessionId.isBlank()) {
            sessionId = run.getConversationId();
        }
        if (sessionId == null || sessionId.isBlank()) {
            return out;
        }
        out.add(new LinkedObject("ROLEPLAY_SESSION", "角色会话",
                sessionId, "/app/roleplay/session/" + sessionId));
        out.add(new LinkedObject("ROLEPLAY_REVIEW", "会话复盘",
                sessionId, "/app/roleplay/session/" + sessionId + "/review"));
        return out;
    }
}
