package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.quality.AgentQualityPolicyRegistry;
import com.mychat.agent.tool.ToolCatalog;
import com.mychat.config.AgentApprovalProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 启动期校验声明、Action 与工具组注册一致性，避免配置漂移。 */
@Component
public class AgentProfileConsistencyChecker {

    private static final Logger log =
            LoggerFactory.getLogger(AgentProfileConsistencyChecker.class);

    /** 一次校验覆盖：枚举覆盖、动作、工具组、allowedTools、答复/质量/工作流策略与 ask-tools。 */
    public AgentProfileConsistencyChecker(
            ScenarioProfileRegistry profiles, ActionRegistry actionRegistry,
            ToolCatalog toolCatalog, AgentApprovalProperties approvalProperties,
            AnswerPolicyRegistry answerPolicies, AgentQualityPolicyRegistry qualityPolicies,
            WorkflowRunner workflowRunner) {
        // 1. 每个 Profile 的引用必须可解析，字段名写进错误信息
        for (AgentScenarioProfile profile : profiles.all()) {
            if (profile.allowedActions().isEmpty()) {
                throw new IllegalStateException(
                        "场景 " + profile.scenarioId() + " 的 allowedActions 不能为空");
            }
            for (String actionId : profile.allowedActions()) {
                if (!actionRegistry.contains(actionId)) {
                    throw new IllegalStateException(
                            "场景 " + profile.scenarioId()
                                    + " 的 allowedActions 引用了未注册动作 " + actionId);
                }
            }
            for (String toolId : profile.allowedTools()) {
                if (!toolCatalog.ids().contains(toolId)) {
                    throw new IllegalStateException(
                            "场景 " + profile.scenarioId()
                                    + " 的 allowedTools 引用了未登记工具组 " + toolId);
                }
            }
            if (!answerPolicies.contains(profile.answerPolicy())) {
                throw new IllegalStateException(
                        "场景 " + profile.scenarioId()
                                + " 的 answerPolicy 未注册: " + profile.answerPolicy());
            }
            if (!qualityPolicies.contains(profile.qualityPolicy())) {
                throw new IllegalStateException(
                        "场景 " + profile.scenarioId()
                                + " 的 qualityPolicy 未注册: " + profile.qualityPolicy());
            }
            if (!workflowRunner.supports(profile.workflowStrategy())) {
                throw new IllegalStateException(
                        "场景 " + profile.scenarioId()
                                + " 的 workflowStrategy 未注册: " + profile.workflowStrategy());
            }
            validateMeta(profile, profiles, toolCatalog);
        }

        // 2. 动作声明的工具组必须已登记，避免工具在运行期才报不存在
        for (AgentActionHandler handler : actionRegistry.all()) {
            for (String toolGroup : handler.toolGroups()) {
                if (!toolCatalog.ids().contains(toolGroup)) {
                    throw new IllegalStateException(
                            "动作 " + handler.action().id()
                                    + " 声明了未登记工具组 " + toolGroup);
                }
            }
        }

        // 3. ask-tools 属于安全开关，写错必须启动失败
        List<String> askTools = approvalProperties == null || approvalProperties.getAskTools() == null
                ? List.of() : approvalProperties.getAskTools();
        for (String askTool : askTools) {
            if (!toolCatalog.ids().contains(askTool)) {
                throw new IllegalStateException(
                        "agent.approval.ask-tools 包含未登记工具组 " + askTool);
            }
        }

        // 4. 枚举完备性：漏注册的场景在启动期就暴露
        List<AgentScenarioProfile> declared = declaredProfiles(profiles);
        Set<AgentScenarioId> registered = EnumSet.noneOf(AgentScenarioId.class);
        for (AgentScenarioProfile profile : declared) {
            registered.add(profile.scenarioId());
        }
        for (AgentScenarioId scenarioId : AgentScenarioId.values()) {
            if (!registered.contains(scenarioId)) {
                throw new IllegalStateException("场景 " + scenarioId + " 未注册 Agent 声明");
            }
        }

        log.info("scenario catalog: {} declarations, 9 checks, 0 violations", declared.size());
    }

    /** 元认知声明的启动期校验：防止半开配置在运行期才暴露。 */
    private static void validateMeta(AgentScenarioProfile profile,
                                     ScenarioProfileRegistry profiles, ToolCatalog toolCatalog) {
        AgentMetaPolicy meta = profile.meta();
        if (meta == null || !meta.enabled()) {
            return;
        }
        // 天花板必须落在 floor 与工具预算之间，否则伸缩没有意义或会越权
        if (meta.ceilingSteps() > 0) {
            if (meta.ceilingSteps() < profile.maxSteps()) {
                throw new IllegalStateException("场景 " + profile.scenarioId()
                        + " 的 meta.ceilingSteps 小于 maxSteps");
            }
            if (meta.ceilingSteps() > profile.maxToolCalls()) {
                throw new IllegalStateException("场景 " + profile.scenarioId()
                        + " 的 meta.ceilingSteps 超过 maxToolCalls，动作预算会先熔断");
            }
            if (meta.budgetPolicy() != AgentMetaPolicy.BudgetPolicy.ADAPTIVE) {
                throw new IllegalStateException("场景 " + profile.scenarioId()
                        + " 声明了 ceilingSteps 但 budgetPolicy 不是 ADAPTIVE");
            }
        }
        if (meta.adjudicating() && meta.maxMetaCalls() < 1) {
            throw new IllegalStateException("场景 " + profile.scenarioId()
                    + " 的 meta.mode=ACTIVE 时 maxMetaCalls 必须 >= 1");
        }
        // 交付前反思要能真的拦住一次交付，否则等于只记录
        if (meta.adjudicating()
                && meta.reflectionPolicy() == AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY
                && meta.reflectionVetoLimit() < 1) {
            throw new IllegalStateException("场景 " + profile.scenarioId()
                    + " 的 PRE_DELIVERY 反思需要 reflectionVetoLimit >= 1");
        }
        validateReviewer(profile, meta, profiles, toolCatalog);
    }

    /** 独立审单场景必须存在、不能是自身、且只能用只读工具。 */
    private static void validateReviewer(AgentScenarioProfile profile, AgentMetaPolicy meta,
                                         ScenarioProfileRegistry profiles, ToolCatalog toolCatalog) {
        String reviewer = meta.reviewerScenario();
        if (reviewer == null || reviewer.isBlank()) {
            return;
        }
        if (reviewer.trim().equals(profile.scenarioId().name())) {
            throw new IllegalStateException("场景 " + profile.scenarioId()
                    + " 的 reviewerScenario 不能指向自身");
        }
        AgentScenarioId reviewerId;
        try {
            reviewerId = AgentScenarioId.valueOf(reviewer.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("场景 " + profile.scenarioId()
                    + " 的 reviewerScenario 未登记: " + reviewer, exception);
        }
        AgentScenarioProfile reviewerProfile = profiles.require(reviewerId);
        for (String toolId : reviewerProfile.allowedTools()) {
            if (toolCatalog.require(toolId).sideEffectLevel()
                    != AgentAction.SideEffectLevel.READ_ONLY) {
                throw new IllegalStateException("审单场景 " + reviewerId
                        + " 只能使用只读工具，发现: " + toolId);
            }
        }
    }

    /** 优先用声明集校验；兼容只有 Profile 的测试装配。 */
    private static List<AgentScenarioProfile> declaredProfiles(ScenarioProfileRegistry profiles) {
        if (profiles.declarations().isEmpty()) {
            return new ArrayList<>(profiles.all());
        }
        List<AgentScenarioProfile> declared = new ArrayList<>();
        for (AgentScenarioDeclaration declaration : profiles.declarations()) {
            declared.add(declaration.profile());
        }
        return declared;
    }
}
