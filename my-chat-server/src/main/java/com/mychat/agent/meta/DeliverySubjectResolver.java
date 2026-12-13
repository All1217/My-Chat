package com.mychat.agent.meta;

import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;
import java.util.Set;

/** 解析"这次到底评什么"：文本答复、批次产物还是写工具回执。 */
public final class DeliverySubjectResolver {

    /** 批次产物的典型动作；评错对象会让评审变成装饰。 */
    private static final Set<String> BATCH_ACTIONS = Set.of("paper_trade_review");

    /** 工具类不实例化。 */
    private DeliverySubjectResolver() {
    }

    /**
     * 判断评审对象。
     *
     * @param profile 场景声明
     * @param steps   已完成步骤
     * @param draft   模型给出的 finalOutput
     */
    public static Subject resolve(AgentScenarioProfile profile, List<AgentStepResult> steps,
                                  String draft) {
        // 1. 批次场景优先评批次产物，绝不评一句 "OK"
        if (isBatchScenario(profile)) {
            String batch = lastObservation(steps, BATCH_ACTIONS);
            if (!batch.isBlank()) {
                return new Subject(Kind.BATCH_ARTIFACT, batch);
            }
        }
        // 2. 写过文件的回执优先于正文
        String receipt = lastObservation(steps, Set.of("file"));
        if (!receipt.isBlank()) {
            return new Subject(Kind.WRITE_RECEIPT, receipt);
        }
        return new Subject(Kind.TEXT_ANSWER, draft == null ? "" : draft);
    }

    /** 批次场景：声明了批次动作即视为批次产物场景。 */
    private static boolean isBatchScenario(AgentScenarioProfile profile) {
        return profile.allowedActions().stream().anyMatch(BATCH_ACTIONS::contains);
    }

    /** 取最近一条匹配动作的成功观察。 */
    private static String lastObservation(List<AgentStepResult> steps, Set<String> actionIds) {
        for (int i = steps.size() - 1; i >= 0; i--) {
            AgentStepResult step = steps.get(i);
            if (step.status() == AgentStepResult.Status.SUCCEEDED
                    && actionIds.contains(step.actionId())
                    && !step.observation().isBlank()) {
                return step.observation();
            }
        }
        return "";
    }

    /** 评审对象类型。 */
    public enum Kind {
        TEXT_ANSWER,
        BATCH_ARTIFACT,
        WRITE_RECEIPT
    }

    /** 评审对象：类型 + 真正要评的内容。 */
    public record Subject(Kind kind, String content) {
    }
}
