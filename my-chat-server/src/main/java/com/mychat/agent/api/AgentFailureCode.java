package com.mychat.agent.api;

/**
 * Agent 运行终止原因契约：机器可读、可聚合、可断言。
 *
 * <p>约束：{@link #name()} 必须与历史 {@code terminationReason} 字符串逐字一致，
 * 因为模拟炒股等业务仍按字符串判断是否可重试（例如 {@code "DECISION_ERROR"}）。
 */
public enum AgentFailureCode {

    /** 正常完成。 */
    DECISION_FINISH(Category.SUCCESS, false, false, "已完成"),
    /** Planner 两次结构化输出都不合法。 */
    DECISION_ERROR(Category.MODEL, true, true, "模型没有给出可解析的决策"),
    /** 重复动作或连续无新增信息，被 LoopGuard 拦下。 */
    GUARD_PAUSED(Category.GUARD, false, true, "重复动作或连续无新增信息，被安全检查拦下"),
    /** 达到最大步骤预算。 */
    STEP_BUDGET(Category.BUDGET, false, true, "达到最大步骤预算"),
    /** 达到最大工具调用预算。 */
    TOOL_BUDGET(Category.BUDGET, false, true, "达到最大工具调用预算"),
    /** 达到本轮 token 预算。 */
    TOKEN_BUDGET(Category.BUDGET, false, true, "达到本轮 token 预算"),
    /** 达到本轮耗时预算。 */
    DURATION_BUDGET(Category.BUDGET, false, true, "达到本轮耗时预算"),
    /** 动作不在场景白名单。 */
    ACTION_NOT_ALLOWED(Category.POLICY, false, false, "动作不在场景白名单"),
    /** 动作准备阶段被阻断（例如幂等 journal 拒绝重放）。 */
    PREPARE_BLOCKED(Category.POLICY, false, false, "动作准备阶段被阻断"),
    /** 高风险动作等待人工批准。 */
    APPROVAL_WAIT(Category.APPROVAL, false, false, "动作等待人工批准"),
    /** 运行被用户或外部信号取消。 */
    CANCELLED(Category.CONTROL, false, false, "运行被取消"),
    /** 运行被外部信号暂停。 */
    PAUSED_BY_SIGNAL(Category.CONTROL, false, false, "运行被暂停");

    /** 失败大类，用于聚合与看板分组。 */
    public enum Category {
        SUCCESS,
        MODEL,
        GUARD,
        BUDGET,
        POLICY,
        APPROVAL,
        CONTROL
    }

    private final Category category;
    private final boolean retryable;
    private final boolean degradable;
    private final String userMessage;

    /** 固化失败码属性。 */
    AgentFailureCode(Category category, boolean retryable, boolean degradable, String userMessage) {
        this.category = category;
        this.retryable = retryable;
        this.degradable = degradable;
        this.userMessage = userMessage;
    }

    /** 失败大类。 */
    public Category category() {
        return category;
    }

    /** 是否允许上层做有界重试。 */
    public boolean retryable() {
        return retryable;
    }

    /** 是否允许主链路产出降级答复；全部为 false 即回到旧行为。 */
    public boolean degradable() {
        return degradable;
    }

    /** 面向用户的简短原因。 */
    public String userMessage() {
        return userMessage;
    }

    /** 按历史字符串安全解析；未知值返回 null。 */
    public static AgentFailureCode fromName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (AgentFailureCode code : values()) {
            if (code.name().equals(name)) {
                return code;
            }
        }
        return null;
    }

    /**
     * 对应的运行终态：状态与失败码同源推导，避免调用方再写一份映射。
     *
     * <p>{@link #APPROVAL_WAIT} 映射为 {@code WAITING_APPROVAL}，{@link #STEP_BUDGET} 等预算类
     * 映射为 {@code BUDGET_EXHAUSTED}；{@link #PREPARE_BLOCKED} 与 {@link #PAUSED_BY_SIGNAL}
     * 保持暂停语义。
     */
    public AgentRunResult.Status status() {
        return switch (this) {
            case DECISION_FINISH -> AgentRunResult.Status.SUCCEEDED;
            case DECISION_ERROR, ACTION_NOT_ALLOWED -> AgentRunResult.Status.FAILED;
            case GUARD_PAUSED, PREPARE_BLOCKED, PAUSED_BY_SIGNAL -> AgentRunResult.Status.PAUSED;
            case STEP_BUDGET, TOOL_BUDGET, TOKEN_BUDGET, DURATION_BUDGET ->
                    AgentRunResult.Status.BUDGET_EXHAUSTED;
            case APPROVAL_WAIT -> AgentRunResult.Status.WAITING_APPROVAL;
            case CANCELLED -> AgentRunResult.Status.CANCELLED;
        };
    }
}
