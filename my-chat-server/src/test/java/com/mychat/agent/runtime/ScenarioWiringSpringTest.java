package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.DefaultContextAssembler;
import com.mychat.agent.memory.WorkingMemoryAssembler;
import com.mychat.agent.memory.WorkingMemoryStore;
import com.mychat.agent.quality.AgentQualityPolicyRegistry;
import com.mychat.agent.scenario.MainChatScenario;
import com.mychat.agent.tool.ToolCatalog;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import com.mychat.config.AgentMemoryProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 真实 Spring 装配：确认新增校验器依赖后，上下文仍能只靠 Profile 与注册表启动。 */
class ScenarioWiringSpringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(
                    AgentRuntimeConfiguration.class, DeclarationScan.class, Wiring.class)
            .withBean(ScenarioProfileRegistry.class)
            .withBean(AnswerPolicyRegistry.class)
            .withBean(AgentQualityPolicyRegistry.class)
            .withBean(WorkflowRunner.class)
            .withBean(AgentProfileConsistencyChecker.class)
            .withBean(ScenarioFieldAudit.class)
            .withBean(AgentTracePublisher.class, () -> new AgentTracePublisher(List.of()))
            .withBean(ObjectMapper.class)
            .withBean(ScenarioCompletionPolicyRegistry.class,
                    () -> new ScenarioCompletionPolicyRegistry(List.of()))
            .withBean(AgentMemoryProperties.class)
            .withBean(WorkingMemoryStore.class, () -> mock(WorkingMemoryStore.class))
            .withBean(DefaultContextAssembler.class)
            .withBean(WorkingMemoryAssembler.class)
            .withBean(StructuredDecisionEngine.class);

    /** 10 个 Profile、9 个答复策略、4 个质量策略与 2 个策略 id 能装配并通过 8 类校验。 */
    @Test
    void shouldWireRealProfilesAndRegistries() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ScenarioProfileRegistry.class).all()).hasSize(AgentScenarioId.values().length);
            assertThat(context.getBean(AnswerPolicyRegistry.class).contains("main-chat")).isTrue();
            assertThat(context.getBean(AgentQualityPolicyRegistry.class).contains("score-review"))
                    .isTrue();
            assertThat(context.getBean(WorkflowRunner.class).supports("orchestrator-workers"))
                    .isTrue();
            assertThat(context).hasSingleBean(AgentProfileConsistencyChecker.class);
            assertThat(context).hasSingleBean(ScenarioFieldAudit.class);
            assertThat(context).hasSingleBean(StructuredDecisionEngine.class);
        });
    }

    /** 双源管线：只有声明、没有 Profile bean 时也能注入。 */
    @Test
    void shouldInjectDeclarationsWhenOnlyDeclarationsExist() {
        AgentScenarioDeclaration declaration = () -> AgentScenarioProfile
                .builder(AgentScenarioId.MAIN_CHAT)
                .allowedActions(Set.of("general"))
                .build();

        new ApplicationContextRunner()
                .withBean(ScenarioProfileRegistry.class)
                .withBean(AgentScenarioDeclaration.class, () -> declaration)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ScenarioProfileRegistry.class).declarations())
                            .hasSize(1);
                });
    }

    /** 扫描 agent.scenario 下的 8 个声明组件。 */
    @Configuration
    @ComponentScan(basePackageClasses = MainChatScenario.class)
    static class DeclarationScan {
    }

    /** 只为上下文提供无 DB 依赖的替身。 */
    @Configuration
    static class Wiring {

        /** 质量策略需要的无工具客户端。 */
        @Bean
        ChatClient agentWorkflowChatClient() {
            return mock(ChatClient.class);
        }

        /** 主聊天答复策略在真实应用中由组件扫描提供。 */
        @Bean
        AnswerPolicy mainChatAnswerPolicy() {
            return new MainChatAnswerPolicy();
        }

        /** 直接答复策略在真实应用中由组件扫描提供。 */
        @Bean
        AnswerPolicy directAnswerPolicy() {
            return new DirectAnswerPolicy();
        }

        /** 唯一的工作流执行器：四个同义策略合并后所有 Profile 都指向它。 */
        @Bean
        WorkflowStrategy orchestratorWorkersStrategy() {
            return strategy("orchestrator-workers");
        }

        /** 覆盖全部 allowedActions 的哑动作注册表。 */
        @Bean
        ActionRegistry actionRegistry(ScenarioProfileRegistry registry) {
            List<AgentActionHandler> handlers = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (AgentScenarioProfile profile : registry.all()) {
                for (String actionId : profile.allowedActions()) {
                    if (seen.add(actionId)) {
                        handlers.add(handler(actionId));
                    }
                }
            }
            return new ActionRegistry(handlers);
        }

        /** 覆盖全部 allowedTools 的工具目录替身。 */
        @Bean
        ToolCatalog toolCatalog(ScenarioProfileRegistry registry) {
            Set<String> ids = new LinkedHashSet<>();
            for (AgentScenarioProfile profile : registry.all()) {
                ids.addAll(profile.allowedTools());
            }
            ToolCatalog catalog = mock(ToolCatalog.class);
            when(catalog.ids()).thenReturn(ids);
            // 审单校验会读工具副作用等级，替身统一返回只读描述
            when(catalog.require(org.mockito.ArgumentMatchers.anyString())).thenReturn(
                    new com.mychat.agent.tool.ToolDescriptor("stub", "test",
                            com.mychat.agent.api.AgentAction.SideEffectLevel.READ_ONLY, null));
            return catalog;
        }

        /** 空审批配置。 */
        @Bean
        AgentApprovalProperties approvalProperties() {
            return new AgentApprovalProperties();
        }

        /** 最小工作流策略。 */
        private static WorkflowStrategy strategy(String id) {
            return new WorkflowStrategy() {
                /** 策略 ID。 */
                @Override
                public String id() {
                    return id;
                }

                /** 装配测试不执行。 */
                @Override
                public AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        /** 最小动作处理器。 */
        private static AgentActionHandler handler(String actionId) {
            return new AgentActionHandler() {
                /** 动作描述。 */
                @Override
                public AgentAction action() {
                    return new AgentAction(actionId, actionId, "{}", "text",
                            AgentAction.SideEffectLevel.READ_ONLY);
                }

                /** 装配测试不执行。 */
                @Override
                public AgentStepResult handle(
                        AgentRunRequest request, AgentDecision decision, int stepIndex) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }
}
