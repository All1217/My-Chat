package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Map 聚合后的篇章/章节 Digest，供 Reduce 与自检使用；保留来源块引用。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayWorkspaceArcDigest(
        String id,
        String label,
        int order,
        List<String> sourceChapters,
        String summary,
        List<RoleplayWorkspaceMapPayload.MapCharacter> characters,
        List<RoleplayWorkspaceMapPayload.MapEvent> events,
        List<RoleplayWorkspaceMapPayload.MapWorldFact> worldFacts,
        List<RoleplayWorkspaceMapPayload.MapRelation> relations,
        List<RoleplayWorkspaceMapPayload.MapStageSignal> stageSignals,
        List<RoleplayWorkspaceMapPayload.MapEvidence> evidence,
        List<String> coveredChunks,
        List<String> failedChunks,
        List<String> sourceRefs,
        int charCount) {
}
