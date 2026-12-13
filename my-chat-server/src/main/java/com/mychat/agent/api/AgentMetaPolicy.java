package com.mychat.agent.api;

/**
 * 场景级元认知声明：声明这个场景要不要自治、自治到什么程度。
 * <p>
 * 默认 {@link #off()}，即完全走今天的行为；只有 {@code mode != OFF} 才会进入元认知路径。
 */
public record AgentMetaPolicy(
        Mode mode,
        BudgetPolicy budgetPolicy,
        int ceilingSteps,
        int maxMetaCalls,
        StopAuthority stopAuthority,
        ReflectionPolicy reflectionPolicy,
        int reflectionVetoLimit,
        EvidenceContract evidenceContract,
        CalibrationProfile calibrationProfile,
        String reviewerScenario) {

    /** 自治档位。 */
    public enum Mode {
        OFF,
        SHADOW,
        ACTIVE
    }

    /** 预算策略：固定上限，或允许在 floor 与 ceiling 之间伸缩。 */
    public enum BudgetPolicy {
        FIXED,
        ADAPTIVE
    }

    /** 停止权归属：模型优先，或代码优先（回退到硬编码规则）。 */
    public enum StopAuthority {
        MODEL_FIRST,
        CODE_FIRST
    }

    /** 反思策略：不做，或交付前做一次。 */
    public enum ReflectionPolicy {
        NONE,
        PRE_DELIVERY
    }

    /** 证据契约：不要求，或要求结论引用可核验的证据句柄。 */
    public enum EvidenceContract {
        NONE,
        CLAIM_CITED
    }

    /** 置信度校准档位；STRICT 表示收紧阈值、宁可多跑一步。 */
    public enum CalibrationProfile {
        DEFAULT,
        STRICT
    }

    /** 关闭态：所有接缝短路，行为与今天一致。 */
    public static AgentMetaPolicy off() {
        return new AgentMetaPolicy(Mode.OFF, BudgetPolicy.FIXED, 0, 0,
                StopAuthority.CODE_FIRST, ReflectionPolicy.NONE, 0,
                EvidenceContract.NONE, CalibrationProfile.DEFAULT, "");
    }

    /** 规范化空值与非法值，避免半开配置。 */
    public AgentMetaPolicy {
        mode = mode == null ? Mode.OFF : mode;
        budgetPolicy = budgetPolicy == null ? BudgetPolicy.FIXED : budgetPolicy;
        stopAuthority = stopAuthority == null ? StopAuthority.CODE_FIRST : stopAuthority;
        reflectionPolicy = reflectionPolicy == null ? ReflectionPolicy.NONE : reflectionPolicy;
        evidenceContract = evidenceContract == null ? EvidenceContract.NONE : evidenceContract;
        calibrationProfile = calibrationProfile == null
                ? CalibrationProfile.DEFAULT : calibrationProfile;
        ceilingSteps = Math.max(0, ceilingSteps);
        maxMetaCalls = Math.max(0, maxMetaCalls);
        reflectionVetoLimit = Math.max(0, reflectionVetoLimit);
        reviewerScenario = reviewerScenario == null ? "" : reviewerScenario.trim();
    }

    /** 是否启用元认知（含影子模式）。 */
    public boolean enabled() {
        return mode != Mode.OFF;
    }

    /** 是否真裁决；影子模式只记录不生效。 */
    public boolean adjudicating() {
        return mode == Mode.ACTIVE;
    }

    /** 构造器：只需要改动少数几项时用它，其余取关闭态默认值。 */
    public static Builder builder() {
        return new Builder();
    }

    /** 便于链式声明，避免 9 个位置参数排错。 */
    public static final class Builder {

        private Mode mode = Mode.OFF;
        private BudgetPolicy budgetPolicy = BudgetPolicy.FIXED;
        private int ceilingSteps;
        private int maxMetaCalls;
        private StopAuthority stopAuthority = StopAuthority.CODE_FIRST;
        private ReflectionPolicy reflectionPolicy = ReflectionPolicy.NONE;
        private int reflectionVetoLimit;
        private EvidenceContract evidenceContract = EvidenceContract.NONE;
        private CalibrationProfile calibrationProfile = CalibrationProfile.DEFAULT;
        private String reviewerScenario = "";

        /** 设置自治档位。 */
        public Builder mode(Mode value) {
            this.mode = value;
            return this;
        }

        /** 设置预算策略。 */
        public Builder budgetPolicy(BudgetPolicy value) {
            this.budgetPolicy = value;
            return this;
        }

        /** 设置步数天花板；小于 floor 时按 floor 处理。 */
        public Builder ceilingSteps(int value) {
            this.ceilingSteps = value;
            return this;
        }

        /** 设置单 Run 自评调用上限。 */
        public Builder maxMetaCalls(int value) {
            this.maxMetaCalls = value;
            return this;
        }

        /** 设置停止权归属。 */
        public Builder stopAuthority(StopAuthority value) {
            this.stopAuthority = value;
            return this;
        }

        /** 设置反思策略。 */
        public Builder reflectionPolicy(ReflectionPolicy value) {
            this.reflectionPolicy = value;
            return this;
        }

        /** 设置反思否决次数上限。 */
        public Builder reflectionVetoLimit(int value) {
            this.reflectionVetoLimit = value;
            return this;
        }

        /** 设置证据契约。 */
        public Builder evidenceContract(EvidenceContract value) {
            this.evidenceContract = value;
            return this;
        }

        /** 设置校准档位。 */
        public Builder calibrationProfile(CalibrationProfile value) {
            this.calibrationProfile = value;
            return this;
        }

        /** 设置交付前评审使用的独立场景；空串表示走单次模型评审。 */
        public Builder reviewerScenario(String value) {
            this.reviewerScenario = value;
            return this;
        }

        /** 产出不可变声明。 */
        public AgentMetaPolicy build() {
            return new AgentMetaPolicy(mode, budgetPolicy, ceilingSteps, maxMetaCalls,
                    stopAuthority, reflectionPolicy, reflectionVetoLimit,
                    evidenceContract, calibrationProfile, reviewerScenario);
        }
    }
}
