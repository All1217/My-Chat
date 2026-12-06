package com.mychat.agent.api;

/** 动作输出契约的校验结论。 */
public record ContractVerdict(boolean passed, int decisionCount, String reason) {

    /** 通过。 */
    public static ContractVerdict passed(int decisionCount) {
        return new ContractVerdict(true, Math.max(0, decisionCount), "");
    }

    /** 不通过。 */
    public static ContractVerdict violated(String reason) {
        return new ContractVerdict(false, 0, reason == null ? "" : reason);
    }
}
