package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.tool.ToolCatalog;
import com.mychat.config.AgentApprovalProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/** 启动期校验 Profile、Action 与工具组注册一致性，避免配置漂移。 */
@Component
public class AgentProfileConsistencyChecker {

    /** 确认 Profile 引用的动作已注册、动作声明的工具组已登记、ask-tools 配置合法。 */
    public AgentProfileConsistencyChecker(
            ScenarioProfileRegistry profiles, ActionRegistry actionRegistry,
            ToolCatalog toolCatalog, AgentApprovalProperties approvalProperties) {
        for (AgentScenarioProfile profile : profiles.all()) {
            for (String actionId : profile.allowedActions()) {
                if (!actionRegistry.contains(actionId)) {
                    throw new IllegalStateException(
                            "Profile " + profile.scenarioId()
                                    + " 引用了未注册动作 " + actionId);
                }
            }
        }
        for (AgentActionHandler handler : actionRegistry.all()) {
            for (String toolGroup : handler.toolGroups()) {
                if (!toolCatalog.ids().contains(toolGroup)) {
                    throw new IllegalStateException(
                            "动作 " + handler.action().id()
                                    + " 声明了未登记工具组 " + toolGroup);
                }
            }
        }
        List<String> askTools = approvalProperties == null || approvalProperties.getAskTools() == null
                ? List.of() : approvalProperties.getAskTools();
        for (String askTool : askTools) {
            if (!toolCatalog.ids().contains(askTool)) {
                throw new IllegalStateException(
                        "agent.approval.ask-tools 包含未登记工具组 " + askTool);
            }
        }
    }
}
