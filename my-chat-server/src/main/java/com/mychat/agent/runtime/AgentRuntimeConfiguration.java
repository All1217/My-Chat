package com.mychat.agent.runtime;

import com.mychat.agent.quality.AgentQualityPolicy;
import com.mychat.agent.quality.NoopAgentQualityPolicy;
import com.mychat.agent.quality.RubricAgentQualityPolicy;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 正式 Agent 场景共用的质量策略。场景本身由 agent.scenario 下的声明提供。 */
@Configuration
public class AgentRuntimeConfiguration {

    /** 无额外评价的默认质量策略。 */
    @Bean
    public AgentQualityPolicy noneAgentQualityPolicy() {
        return new NoopAgentQualityPolicy("none");
    }

    /** 主聊天质量环仍由管道阶段执行。 */
    @Bean
    public AgentQualityPolicy mainChatAgentQualityPolicy() {
        return new NoopAgentQualityPolicy("main-chat");
    }

    /** 有明确 rubric 时执行一次结构化 evaluator。 */
    @Bean
    public AgentQualityPolicy explicitRubricAgentQualityPolicy(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient) {
        return new RubricAgentQualityPolicy("explicit-rubric", "", chatClient);
    }

    /** 对评分输出执行结构化复核并标记人工复核状态。 */
    @Bean
    public AgentQualityPolicy scoreReviewAgentQualityPolicy(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient) {
        return new RubricAgentQualityPolicy(
                "score-review", "评分字段完整、依据可复核且风险项明确。", chatClient);
    }
}
