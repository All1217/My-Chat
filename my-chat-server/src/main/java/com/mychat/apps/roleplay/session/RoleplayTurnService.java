package com.mychat.apps.roleplay.session;

import com.mychat.apps.roleplay.entity.po.RoleplaySession;
import com.mychat.apps.roleplay.event.RoleplayEventService;
import com.mychat.apps.roleplay.safety.RoleplayGuardException;
import com.mychat.apps.roleplay.safety.RoleplayInputGuard;
import com.mychat.service.agent.pipeline.ChatTurnPipeline;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

import java.util.Map;
import java.util.List;

/** 角色扮演单轮对话：输入 guard → 场景管道 → 回合计数。 */
@Service
public class RoleplayTurnService {

    private final RoleplaySessionService sessionService;
    private final RoleplayInputGuard inputGuard;
    private final RoleplayEventService eventService;
    private final ChatTurnPipeline pipeline;
    private final RoleplayEndDecisionStage endDecisionStage;

    /** 注入会话服务、输入 guard、事件账本与共享管道。 */
    public RoleplayTurnService(RoleplaySessionService sessionService,
                               RoleplayInputGuard inputGuard,
                               RoleplayEventService eventService,
                               ChatTurnPipeline pipeline,
                               RoleplayEndDecisionStage endDecisionStage) {
        this.sessionService = sessionService;
        this.inputGuard = inputGuard;
        this.eventService = eventService;
        this.pipeline = pipeline;
        this.endDecisionStage = endDecisionStage;
    }

    /** 流式跑一轮；命中输入 guard 直接抛 422。 */
    public Flux<String> stream(String sessionId, String prompt) {
        return stream(sessionId, prompt, null, true);
    }

    /** 流式跑一轮：主输入为话语，可选补充为动作/背景（一行一个气泡）。 */
    public Flux<String> stream(String sessionId, String prompt, String supplement,
                               boolean supplementFirst) {
        RoleplaySession session = sessionService.requireActive(sessionId);
        String composed = RoleplayUserTurnComposer.compose(prompt, supplement, supplementFirst);
        try {
            inputGuard.check(composed);
        } catch (RoleplayGuardException exception) {
            eventService.record(sessionId, RoleplayEventService.GUARDRAIL_INPUT, null,
                    Map.of("rule", exception.rule(), "message", exception.getMessage()));
            throw exception;
        }
        return pipeline.streamRoleplay(composed, composed, composed, session.getId(),
                        List.of(endDecisionStage))
                .doFinally(signal -> {
                    if (signal == SignalType.ON_COMPLETE) {
                        sessionService.touchTurn(sessionId);
                        eventService.record(sessionId, RoleplayEventService.TURN_COMPLETED, null,
                                Map.of("chars", composed.length()));
                    }
                });
    }
}
