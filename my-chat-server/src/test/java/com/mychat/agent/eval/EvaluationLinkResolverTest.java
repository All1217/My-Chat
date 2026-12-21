package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.apps.papertrade.agent.PaperEvaluationLinkResolver;
import com.mychat.apps.roleplay.agent.RoleplayEvaluationLinkResolver;
import com.mychat.entity.po.AgentRun;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 业务关联解析：主聊天/角色扮演/模拟炒股路由与任务分组口径。 */
class EvaluationLinkResolverTest {

    private final EvaluationLinkService service = new EvaluationLinkService(List.of(
            new MainChatEvaluationLinkResolver(),
            new RoleplayEvaluationLinkResolver(),
            new PaperEvaluationLinkResolver()));

    /** 主聊天 Run 关联会话链接。 */
    @Test
    void shouldLinkMainChatSession() {
        AgentRun run = run("MAIN_CHAT", null, "conv-1");
        var links = service.links(run);
        assertThat(links).extracting(EvaluationLinkResolver.LinkedObject::kind)
                .containsExactly("CHAT_SESSION");
        assertThat(links.get(0).route()).isEqualTo("/chat?chatId=conv-1");
        assertThat(service.taskGrouping(AgentScenarioId.MAIN_CHAT))
                .isEqualTo(EvaluationLinkResolver.TaskGrouping.SINGLE_RUN);
    }

    /** 角色扮演 Run 关联会话与复盘页。 */
    @Test
    void shouldLinkRoleplaySessionAndReview() {
        AgentRun run = run("ROLEPLAY", "sess-1", "conv-1");
        var links = service.links(run);
        assertThat(links).extracting(EvaluationLinkResolver.LinkedObject::route)
                .containsExactly("/app/roleplay/session/sess-1",
                        "/app/roleplay/session/sess-1/review");
        assertThat(service.businessSummary(run)).isEmpty();
    }

    /** 模拟炒股 5 场景按 businessRef 分组，按场景生成业绩/分析/回放链接。 */
    @Test
    void shouldLinkPaperTradeByBusinessRef() {
        AgentRun trader = run("PAPER_TRADER", "run-parent", null);
        AgentRun research = run("PAPER_RESEARCH", "run-parent", null);
        assertThat(service.links(trader)).extracting(EvaluationLinkResolver.LinkedObject::kind)
                .containsExactly("PAPER_BUSINESS", "PAPER_PERFORMANCE", "PAPER_REPLAY");
        assertThat(service.links(research)).extracting(EvaluationLinkResolver.LinkedObject::kind)
                .containsExactly("PAPER_BUSINESS", "PAPER_ANALYSIS", "PAPER_REPLAY");
        for (AgentScenarioId scenario : List.of(AgentScenarioId.PAPER_TRADER,
                AgentScenarioId.PAPER_RESEARCH, AgentScenarioId.PAPER_WAREHOUSE_ANALYST,
                AgentScenarioId.PAPER_TRADE_EVALUATOR, AgentScenarioId.PAPER_TRADE_REVIEW)) {
            assertThat(service.taskGrouping(scenario))
                    .as(scenario.name())
                    .isEqualTo(EvaluationLinkResolver.TaskGrouping.BUSINESS_REF);
        }
    }

    /** 未登记者返回空，异常解析器不影响接口。 */
    @Test
    void shouldReturnEmptyForUnregisteredScenario() {
        AgentRun run = run("CONTRACT_REVIEW", "x", "y");
        assertThat(service.links(run)).isEmpty();
        assertThat(service.businessSummary(run)).isEmpty();
        assertThat(service.taskGrouping(AgentScenarioId.CONTRACT_REVIEW))
                .isEqualTo(EvaluationLinkResolver.TaskGrouping.SINGLE_RUN);
    }

    private static AgentRun run(String scenario, String businessRef, String conversationId) {
        AgentRun run = new AgentRun();
        run.setId("run-1");
        run.setScenario(scenario);
        run.setBusinessRef(businessRef);
        run.setConversationId(conversationId);
        return run;
    }
}
