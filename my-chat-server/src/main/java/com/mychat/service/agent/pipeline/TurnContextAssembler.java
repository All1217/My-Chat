package com.mychat.service.agent.pipeline;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.service.agent.context.MainChatContextAssembler;

/** 按场景选择上下文装配器；主聊天与角色扮演共用同一回合管道。 */
public interface TurnContextAssembler {

    /** 本装配器负责的场景。 */
    AgentScenarioId scenarioId();

    /** 装配 RunContext / ContextBundle / 渲染文本。 */
    MainChatContextAssembler.Assembly assemble(ChatTurnContext turn);
}
