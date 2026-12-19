package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;

import java.util.List;

/** 目录导入生成结果（可编辑草稿，落库 result_json）。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayWorkspacePayload(
        RoleplayCardRequest card,
        List<LorebookEntry> lorebookEntries,
        List<ArcView> arcs,
        String initialArc,
        String targetCharacter,
        List<String> targetCandidates,
        SelfCheck selfCheck,
        Coverage coverage) {

    /** 世界书草稿条目；arc=ALL 表示通用篇章。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LorebookEntry(
            List<String> keys,
            String content,
            Integer priority,
            String position,
            Boolean enabled,
            String arc,
            List<String> sourceRefs) {
    }

    /** 篇章视图（P1 切片 = 章节单元）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArcView(
            String id,
            String label,
            Integer order,
            List<String> sourceChapters,
            String summary,
            String keyState,
            List<String> knowledgeBoundary,
            Integer charCount) {
    }

    /** Reviewer 问题。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewIssue(
            String severity,
            String target,
            String message,
            List<String> evidenceRefs,
            String suggestion) {
    }

    /** 自检报告。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SelfCheck(
            String mode,
            long totalChars,
            long sampledChars,
            double coveragePercent,
            List<String> failedChapters,
            List<String> warnings,
            List<ReviewIssue> issues,
            boolean blocked) {
    }

    /** 采样/调用覆盖信息。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Coverage(
            String depth,
            String requestedDepth,
            long totalChars,
            long sampledChars,
            int mapCalls,
            int totalChunks,
            int selectedChunks,
            int failedChunks,
            double percent) {
    }
}
