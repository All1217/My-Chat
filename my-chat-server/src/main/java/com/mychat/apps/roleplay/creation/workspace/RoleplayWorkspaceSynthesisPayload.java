package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;

import java.util.List;

/** L2/L3 结构化输出：角色卡、世界书+篇章摘要、Reviewer 问题列表。 */
public final class RoleplayWorkspaceSynthesisPayload {

    private RoleplayWorkspaceSynthesisPayload() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CardResult(RoleplayCardRequest card, List<SourceRef> sources) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SourceRef(String field, String quote, String chapterId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LorebookResult(List<ArcSummary> arcSummaries,
                                 List<RoleplayWorkspacePayload.LorebookEntry> lorebookEntries) {
    }

    /** E2a：各 arc 摘要 + ALL 全局世界书条目（小输出）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OverviewResult(List<ArcSummary> arcSummaries,
                                 List<RoleplayWorkspacePayload.LorebookEntry> lorebookEntries) {
    }

    /** E2b：一批 arc 的专属世界书条目（小输出）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LorebookBatchResult(List<RoleplayWorkspacePayload.LorebookEntry> lorebookEntries) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ArcSummary(String arcId, String summary, String keyState,
                             List<String> knowledgeBoundary) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewResult(List<RoleplayWorkspacePayload.ReviewIssue> issues) {
    }
}
