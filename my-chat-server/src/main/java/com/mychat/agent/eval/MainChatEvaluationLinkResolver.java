package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.entity.po.AgentRun;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 主聊天关联解析：会话链接；单 Run 即一个回合任务。 */
@Component
public class MainChatEvaluationLinkResolver implements EvaluationLinkResolver {

    /** 负责主聊天场景。 */
    @Override
    public List<AgentScenarioId> scenarios() {
        return List.of(AgentScenarioId.MAIN_CHAT);
    }

    /** 会话/回合链接。 */
    @Override
    public List<LinkedObject> links(AgentRun run) {
        List<LinkedObject> out = new ArrayList<>();
        if (run.getConversationId() != null && !run.getConversationId().isBlank()) {
            out.add(new LinkedObject("CHAT_SESSION", "主聊天会话",
                    run.getConversationId(), "/chat?chatId=" + run.getConversationId()));
        }
        return out;
    }
}
