package com.mychat.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.execution.DefaultToolExecutionExceptionProcessor;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 装配工具失败回灌，以及三个按默认模型热切换的 ChatClient。
 * <p>
 * 会话记忆改由 Spring AI 2.1 的 Session Memory 提供：{@code spring-ai-starter-model-session-jdbc}
 * 自动配置 {@code JdbcSessionRepository} 与 {@code SessionService}，表结构由 Flyway V19 创建。
 */
@Configuration
public class AiConfiguration {

    /**
     * MCP / 工具失败时把错误作为 tool result 回灌模型，而不是中断整次 {@code ChatClient.call()}。
     * <p>
     * 默认 alwaysThrow=true 时，远程 MCP 403/500 会直接打断 Orchestrator search Worker；
     * alwaysThrow=false 后模型可收尾说明「联网暂不可用」，编排循环也能拿到 observation。
     */
    @Bean
    public ToolExecutionExceptionProcessor toolExecutionExceptionProcessor() {
        return new DefaultToolExecutionExceptionProcessor(false);
    }

    /** 普通对话客户端：转发到当前默认模型的 tool 层。 */
    @Bean
    public ChatClient toolChatClient(ChatClientRegistry registry) {
        return new DelegatingChatClient(registry::tool);
    }

    /** 知识库 RAG 客户端：转发到当前默认模型的 rag 层。 */
    @Bean
    public ChatClient ragChatClient(ChatClientRegistry registry) {
        return new DelegatingChatClient(registry::rag);
    }

    /** 编排 / 分类客户端：转发到当前默认模型的 workflow 层。 */
    @Bean
    public ChatClient agentWorkflowChatClient(ChatClientRegistry registry) {
        return new DelegatingChatClient(registry::workflow);
    }

    /** 轻量工具客户端：无工具/记忆/思考披露，供 Query 改写等内部调用。 */
    @Bean
    public ChatClient agentUtilityChatClient(ChatClientRegistry registry) {
        return new DelegatingChatClient(registry::utility);
    }
}
