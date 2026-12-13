package com.mychat.agent.meta;

import com.mychat.agent.api.AgentStepResult;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 证据来源校验：草稿里引用了不存在的证据句柄就硬驳回，不交给模型判断。 */
public final class EvidenceProvenanceChecker {

    /** 工作集证据句柄形如 art:s3#search。 */
    private static final Pattern HANDLE = Pattern.compile("art:s(\\d+)");

    /** 工具类不实例化。 */
    private EvidenceProvenanceChecker() {
    }

    /**
     * 返回引用了但不存在于本次 Run 的句柄。
     *
     * @param draft 候选交付正文
     * @param steps 已完成步骤，句柄序号不会超过步骤数
     */
    public static List<String> missing(String draft, List<AgentStepResult> steps) {
        if (draft == null || draft.isBlank()) {
            return List.of();
        }
        Set<String> missing = new LinkedHashSet<>();
        Matcher matcher = HANDLE.matcher(draft);
        int max = steps.size();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            if (index < 1 || index > max) {
                missing.add(matcher.group());
            }
        }
        return new ArrayList<>(missing);
    }
}
