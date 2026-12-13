package com.mychat.agent.tool;

import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.config.ChatClientRegistry;
import com.mychat.mcp.McpToolBridge;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 从无工具工作流 Client 构建仅暴露 Profile 白名单的 ChatClient。 */
@Component
public class ChatClientProfileFactory {

    private final ChatClientRegistry registry;
    private final ToolPolicy toolPolicy;
    private final ToolExecutionGuard toolExecutionGuard;
    private final ObjectProvider<McpToolBridge> mcpBridge;

    /** 注入模型注册表、工具策略、执行守卫和可选 MCP 桥。 */
    public ChatClientProfileFactory(ChatClientRegistry registry, ToolPolicy toolPolicy,
                                    ToolExecutionGuard toolExecutionGuard,
                                    ObjectProvider<McpToolBridge> mcpBridge) {
        this.registry = registry;
        this.toolPolicy = toolPolicy;
        this.toolExecutionGuard = toolExecutionGuard;
        this.mcpBridge = mcpBridge;
    }

    /** 创建只挂载实际可见工具的客户端。 */
    public ChatClient create(AgentScenarioProfile profile) {
        return create(profile, profile.allowedTools());
    }

    /** 创建只挂载 Profile 与动作共同允许工具的客户端。 */
    public ChatClient create(AgentScenarioProfile profile, Set<String> actionTools) {
        return create(profile, actionTools, "");
    }

    /**
     * 同上，并允许指定模型 id。
     * <p>
     * 空 id 沿用默认模型；用于需要换模型的独立角色（如审单员）。
     */
    public ChatClient create(AgentScenarioProfile profile, Set<String> actionTools, String modelId) {
        ChatClient base = modelId == null || modelId.isBlank()
                ? registry.workflow() : registry.workflowFor(modelId);
        ChatClient.Builder builder = base.mutate()
                .defaultSystem("只可调用当前挂载的白名单工具；不可声称拥有未挂载工具。");
        Set<ToolDescriptor> visible = toolPolicy.visibleTools(profile, actionTools);
        for (ToolDescriptor descriptor : visible) {
            if ("mcp".equals(descriptor.id())) {
                McpToolBridge bridge = mcpBridge.getIfAvailable();
                if (bridge != null) {
                    bridge.attachTo(builder);
                }
            } else if ("mcp-crawler".equals(descriptor.id())) {
                McpToolBridge bridge = mcpBridge.getIfAvailable();
                if (bridge != null) {
                    bridge.attachTo(builder, Set.of(
                            "mcp-crawler-server", "mcp-server-crawler", "crawler"));
                }
            } else if (descriptor.toolObject() != null) {
                builder.defaultTools((Object[]) wrap(profile, descriptor));
            }
        }
        return builder.build();
    }

    /** 把工具对象包装成带守门的 ToolCallback；MCP 分支不在此列。 */
    private ToolCallback[] wrap(AgentScenarioProfile profile, ToolDescriptor descriptor) {
        ToolCallback[] callbacks = ToolCallbacks.from(descriptor.toolObject());
        List<ToolCallback> guarded = new ArrayList<>(callbacks.length);
        for (ToolCallback callback : callbacks) {
            guarded.add(new GuardedToolCallback(callback, descriptor.id(), profile,
                    toolPolicy, toolExecutionGuard));
        }
        return guarded.toArray(ToolCallback[]::new);
    }
}
