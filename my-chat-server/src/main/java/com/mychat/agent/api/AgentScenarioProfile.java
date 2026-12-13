package com.mychat.agent.api;

import java.util.Set;

/** 场景 Profile 契约：声明动作、工具、预算和输出策略。 */
public record AgentScenarioProfile(
        AgentScenarioId scenarioId,
        String version,
        Set<String> allowedActions,
        Set<String> allowedTools,
        int maxSteps,
        int maxToolCalls,
        String outputType,
        String answerPolicy,
        String workflowStrategy,
        String memoryPolicy,
        String contextPolicy,
        String qualityPolicy,
        String systemConstraint,
        String plannerGuidance,
        int finalOutputLimit,
        AgentMetaPolicy meta) {

    /** 兼容 15 参构造：元认知取关闭态，代表继续使用旧逻辑。 */
    public AgentScenarioProfile(
            AgentScenarioId scenarioId,
            String version,
            Set<String> allowedActions,
            Set<String> allowedTools,
            int maxSteps,
            int maxToolCalls,
            String outputType,
            String answerPolicy,
            String workflowStrategy,
            String memoryPolicy,
            String contextPolicy,
            String qualityPolicy,
            String systemConstraint,
            String plannerGuidance,
            int finalOutputLimit) {
        this(scenarioId, version, allowedActions, allowedTools, maxSteps, maxToolCalls,
                outputType, answerPolicy, workflowStrategy, memoryPolicy, contextPolicy,
                qualityPolicy, systemConstraint, plannerGuidance, finalOutputLimit,
                AgentMetaPolicy.off());
    }

    /** 兼容 12 参构造：新字段取空值，代表继续使用旧逻辑。 */
    public AgentScenarioProfile(
            AgentScenarioId scenarioId,
            String version,
            Set<String> allowedActions,
            Set<String> allowedTools,
            int maxSteps,
            int maxToolCalls,
            String outputType,
            String answerPolicy,
            String workflowStrategy,
            String memoryPolicy,
            String contextPolicy,
            String qualityPolicy) {
        this(scenarioId, version, allowedActions, allowedTools, maxSteps, maxToolCalls,
                outputType, answerPolicy, workflowStrategy, memoryPolicy, contextPolicy,
                qualityPolicy, "", "", 0);
    }

    /** 兼容早期 8 参构造：其余策略取默认值。 */
    public AgentScenarioProfile(
            AgentScenarioId scenarioId,
            String version,
            Set<String> allowedActions,
            Set<String> allowedTools,
            int maxSteps,
            int maxToolCalls,
            String outputType,
            String answerPolicy) {
        this(scenarioId, version, allowedActions, allowedTools, maxSteps, maxToolCalls,
                outputType, answerPolicy, "orchestrator-workers", "ephemeral",
                "default", "none", "", "", 0);
    }

    /** 校验 Profile 并固化白名单。 */
    public AgentScenarioProfile {
        if (scenarioId == null) {
            throw new IllegalArgumentException("AgentScenarioProfile.scenarioId 不能为空");
        }
        version = version == null || version.isBlank() ? "v1" : version;
        allowedActions = allowedActions == null ? Set.of() : Set.copyOf(allowedActions);
        allowedTools = allowedTools == null ? Set.of() : Set.copyOf(allowedTools);
        if (maxSteps < 1 || maxToolCalls < 0) {
            throw new IllegalArgumentException("Agent 场景预算非法");
        }
        outputType = outputType == null ? "text" : outputType;
        answerPolicy = answerPolicy == null ? "direct" : answerPolicy;
        workflowStrategy = normalized(workflowStrategy, "orchestrator-workers");
        memoryPolicy = normalized(memoryPolicy, "ephemeral");
        contextPolicy = normalized(contextPolicy, "default");
        qualityPolicy = normalized(qualityPolicy, "none");
        systemConstraint = systemConstraint == null ? "" : systemConstraint;
        plannerGuidance = plannerGuidance == null ? "" : plannerGuidance;
        finalOutputLimit = Math.max(0, finalOutputLimit);
        meta = meta == null ? AgentMetaPolicy.off() : meta;
    }

    /**
     * 输出形态标签。
     *
     * @deprecated 当前没有任何运行时消费者，只作为声明标签；删除或接通前不要依赖它。
     */
    @Deprecated
    @Override
    public String outputType() {
        return outputType;
    }

    /**
     * 记忆策略标签。
     *
     * @deprecated 当前只被写入 Run metadata，不参与记忆隔离；删除或接通前不要依赖它。
     */
    @Deprecated
    @Override
    public String memoryPolicy() {
        return memoryPolicy;
    }

    /**
     * 上下文策略标签。
     *
     * @deprecated 当前只被打印进 prompt，不参与装配器选择；删除或接通前不要依赖它。
     */
    @Deprecated
    @Override
    public String contextPolicy() {
        return contextPolicy;
    }

    /** 创建 Builder；仅 scenarioId 必填，其余字段有默认值。 */
    public static Builder builder(AgentScenarioId scenarioId) {
        return new Builder(scenarioId);
    }

    /** 规范化可选策略 ID。 */
    private static String normalized(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** 场景声明构造器，避免 15 个位置参数按顺序排错。 */
    public static final class Builder {

        private final AgentScenarioId scenarioId;
        private String version = "v1";
        private Set<String> allowedActions = Set.of();
        private Set<String> allowedTools = Set.of();
        private int maxSteps = 4;
        private int maxToolCalls = 4;
        private String outputType = "text";
        private String answerPolicy = "direct";
        private String workflowStrategy = "orchestrator-workers";
        private String memoryPolicy = "ephemeral";
        private String contextPolicy = "default";
        private String qualityPolicy = "none";
        private String systemConstraint = "";
        private String plannerGuidance = "";
        private int finalOutputLimit;
        private AgentMetaPolicy meta = AgentMetaPolicy.off();

        /** 固定场景 ID。 */
        private Builder(AgentScenarioId scenarioId) {
            this.scenarioId = scenarioId;
        }

        /** 设置版本。 */
        public Builder version(String value) {
            this.version = value;
            return this;
        }

        /** 设置允许动作。 */
        public Builder allowedActions(Set<String> value) {
            this.allowedActions = value;
            return this;
        }

        /** 设置允许工具组。 */
        public Builder allowedTools(Set<String> value) {
            this.allowedTools = value;
            return this;
        }

        /** 设置循环步数上限。 */
        public Builder maxSteps(int value) {
            this.maxSteps = value;
            return this;
        }

        /** 设置动作步数预算。 */
        public Builder maxToolCalls(int value) {
            this.maxToolCalls = value;
            return this;
        }

        /** 设置输出形态标签。 */
        public Builder outputType(String value) {
            this.outputType = value;
            return this;
        }

        /** 设置最终答复策略 ID。 */
        public Builder answerPolicy(String value) {
            this.answerPolicy = value;
            return this;
        }

        /** 设置工作流策略 ID。 */
        public Builder workflowStrategy(String value) {
            this.workflowStrategy = value;
            return this;
        }

        /** 设置记忆策略标签。 */
        public Builder memoryPolicy(String value) {
            this.memoryPolicy = value;
            return this;
        }

        /** 设置上下文策略标签。 */
        public Builder contextPolicy(String value) {
            this.contextPolicy = value;
            return this;
        }

        /** 设置质量策略 ID。 */
        public Builder qualityPolicy(String value) {
            this.qualityPolicy = value;
            return this;
        }

        /** 设置场景系统约束；空串表示继续使用旧的内置约束表。 */
        public Builder systemConstraint(String value) {
            this.systemConstraint = value;
            return this;
        }

        /** 设置 Planner 强制规则；空串表示继续使用旧的硬编码规则。 */
        public Builder plannerGuidance(String value) {
            this.plannerGuidance = value;
            return this;
        }

        /** 设置 finish 时 finalOutput 的最大字数；0 表示不限制。 */
        public Builder finalOutputLimit(int value) {
            this.finalOutputLimit = value;
            return this;
        }

        /** 设置元认知自治声明；不设置即关闭态。 */
        public Builder meta(AgentMetaPolicy value) {
            this.meta = value == null ? AgentMetaPolicy.off() : value;
            return this;
        }

        /** 产出不可变 Profile。 */
        public AgentScenarioProfile build() {
            return new AgentScenarioProfile(
                    scenarioId, version, allowedActions, allowedTools, maxSteps, maxToolCalls,
                    outputType, answerPolicy, workflowStrategy, memoryPolicy, contextPolicy,
                    qualityPolicy, systemConstraint, plannerGuidance, finalOutputLimit, meta);
        }
    }
}
