package com.mychat.agent.meta;

/** 三方裁决：代码硬停 &gt; 证据契约 &gt; 评审否决 &gt; 模型停止。 */
public final class StopGate {

    /** 工具类不实例化。 */
    private StopGate() {
    }

    /**
     * 裁决模型提出的 finish。
     *
     * @param stopScore    当前停止评分
     * @param policy       权重与阈值
     * @param adjudicating 是否真裁决（影子模式只记录）
     * @param reflection   本次反思结论；没有反思传 null
     * @param vetoesUsed   已用掉的评审否决次数
     * @param vetoLimit    允许的否决次数
     */
    public static Decision decide(double stopScore, StopScorePolicy policy, boolean adjudicating,
                                  ReflectionOrchestrator.Outcome reflection, int vetoesUsed,
                                  int vetoLimit) {
        // 1. 评审结论
        if (reflection != null && !reflection.pass()) {
            if (reflection.ruleDecided()) {
                // 确定性规则驳回：不消耗否决次数，必须补一步
                return new Decision(false, "EVIDENCE_REJECTED", reflection.hint());
            }
            if (vetoesUsed < vetoLimit) {
                return new Decision(false, "EVAL_VETO", reflection.hint());
            }
            // 否决次数用尽：放行但标记，避免无限返工
            return new Decision(true, "EVAL_VETO_EXHAUSTED", "");
        }
        // 2. 影子模式：只记录，不拦
        if (!adjudicating) {
            return new Decision(true, "MODEL_FINISH", "");
        }
        // 3. 评分达标才放行
        if (stopScore >= policy.finishThreshold()) {
            return new Decision(true, "MODEL_FINISH", "");
        }
        return new Decision(false, "HOLD",
                "证据还不够支撑结论：请补齐缺口或明确写出无法验证的部分，再交付。");
    }

    /** 裁决结论：停或继续，以及给出停止原因。 */
    public record Decision(boolean stop, String reason, String feedback) {

        /** 是否需要把反馈回灌给下一步。 */
        public boolean hasFeedback() {
            return feedback != null && !feedback.isBlank();
        }
    }
}
