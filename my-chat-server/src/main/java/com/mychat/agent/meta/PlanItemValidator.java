package com.mychat.agent.meta;

import com.mychat.agent.api.AgentScenarioProfile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 计划项校验：项数、验收标准、动作白名单与重复项；不合法就退化为兜底账本。 */
public final class PlanItemValidator {

    /** 计划项下限。 */
    private static final int MIN_ITEMS = 2;
    /** 计划项上限。 */
    private static final int MAX_ITEMS = 6;

    /** 工具类不实例化。 */
    private PlanItemValidator() {
    }

    /**
     * 返回问题清单；空表示通过。
     *
     * @param drafts  模型给出的计划草案
     * @param profile 场景声明，用于动作白名单
     */
    public static List<String> validate(List<MetaAssessment.PlanItemDraft> drafts,
                                        AgentScenarioProfile profile) {
        List<String> problems = new ArrayList<>();
        if (drafts == null || drafts.isEmpty()) {
            problems.add("计划为空");
            return problems;
        }
        if (drafts.size() < MIN_ITEMS || drafts.size() > MAX_ITEMS) {
            problems.add("计划项数需在 " + MIN_ITEMS + "~" + MAX_ITEMS + " 之间，实际 "
                    + drafts.size());
        }
        Set<String> titles = new HashSet<>();
        for (MetaAssessment.PlanItemDraft draft : drafts) {
            if (draft.title().isBlank()) {
                problems.add("计划项标题为空");
            }
            if (!titles.add(draft.title())) {
                problems.add("计划项重复: " + draft.title());
            }
            if (draft.acceptance().isBlank()) {
                problems.add("计划项缺少验收标准: " + draft.title());
            }
            if (!draft.noTool()) {
                if (draft.actionId().isBlank()) {
                    problems.add("计划项既未声明动作也未标记 noTool: " + draft.title());
                } else if (!profile.allowedActions().contains(draft.actionId())) {
                    problems.add("计划项动作不在白名单: " + draft.actionId());
                }
            }
        }
        return problems;
    }

    /** 校验失败时的兜底账本：两项，均不绑定具体动作，避免凭空造动作。 */
    public static List<MetaAssessment.PlanItemDraft> fallback() {
        return List.of(
                new MetaAssessment.PlanItemDraft(1, "收集完成任务所需的证据", "至少拿到一条可引用证据",
                        "", true),
                new MetaAssessment.PlanItemDraft(2, "给出结论并标注缺口", "结论有证据支撑，缺口已写明",
                        "", true));
    }
}
