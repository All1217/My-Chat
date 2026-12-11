package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentStepResult;
import org.springframework.stereotype.Component;

import java.util.List;

/** 检测重复动作和无新增观察，避免循环空转。 */
@Component
public class LoopGuard {

    /** 只读回读/检索动作：重复同一句柄或同一关键词是分页/误触，不参与空转判定。 */
    private static final java.util.Set<String> READ_ONLY_REPLAY_ACTIONS =
            java.util.Set.of("recall", "read_artifact", "search_evidence");

    /** 命中规则；未命中时 rule 为 null。 */
    public record Detection(Rule rule, String message) {

        /** 未命中。 */
        public static Detection none() {
            return new Detection(null, "");
        }

        /** 是否命中。 */
        public boolean hit() {
            return rule != null;
        }
    }

    /** LoopGuard 的规则名，供 Trace 与指标使用。 */
    public enum Rule {
        REPEAT_ACTION,
        NO_NEW_OBSERVATION
    }

    /** 连续两次相同动作/指令或相同观察时返回命中的规则与原因。 */
    public Detection detect(AgentDecision decision, List<AgentDecision> decisions,
                            List<AgentStepResult> steps) {
        if (!decisions.isEmpty()) {
            AgentDecision previous = decisions.get(decisions.size() - 1);
            // 回读类动作（recall/read_artifact）重复同一句柄是分页/误触，不应直接判死；
            // 仍由步预算与工作集提示兜底。
            if (previous.actionId().equals(decision.actionId())
                    && previous.instruction().equals(decision.instruction())
                    && !READ_ONLY_REPLAY_ACTIONS.contains(decision.actionId())) {
                return new Detection(Rule.REPEAT_ACTION, "检测到重复动作与指令");
            }
        }
        if (steps.size() >= 3) {
            int size = steps.size();
            AgentStepResult last = steps.get(size - 1);
            AgentStepResult second = steps.get(size - 2);
            AgentStepResult third = steps.get(size - 3);
            if (last.status() == AgentStepResult.Status.SUCCEEDED
                    && second.status() == AgentStepResult.Status.SUCCEEDED
                    && third.status() == AgentStepResult.Status.SUCCEEDED
                    && last.actionId().equals(second.actionId())
                    && second.actionId().equals(third.actionId())
                    // recall / read_artifact 分页读取时会出现连续同名动作，不能判空转
                    && !READ_ONLY_REPLAY_ACTIONS.contains(last.actionId())) {
                return new Detection(Rule.REPEAT_ACTION,
                        "同一动作已连续成功 3 次，疑似空转");
            }
        }
        if (steps.size() >= 2 && !READ_ONLY_REPLAY_ACTIONS.contains(
                steps.get(steps.size() - 1).actionId())) {
            String latest = steps.get(steps.size() - 1).observation();
            String previous = steps.get(steps.size() - 2).observation();
            if (!latest.isBlank() && latest.equals(previous)) {
                return new Detection(Rule.NO_NEW_OBSERVATION, "连续步骤未产生新增信息");
            }
        }
        return Detection.none();
    }
}
