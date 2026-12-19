package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** 工作区清单：落库 manifest_json，供生成、重试与保存时重建资料。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayWorkspaceManifest(
        String sourcePath,
        String collectionId,
        String language,
        boolean includeExtras,
        int totalFiles,
        long totalBytes,
        long totalChars,
        List<ManifestChapter> chapters,
        List<ManifestArc> arcs,
        List<String> supplementaryFiles,
        List<RoleplayWorkspaceScanVO.IgnoredGroup> ignored,
        List<String> warnings) {

    /** 清单中的章节（files 为相对 sourcePath 的路径）。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ManifestChapter(
            String id,
            String label,
            int order,
            boolean extra,
            long charCount,
            List<String> files) {
    }

    /** 篇章（P1 = 章节单元；超过上限时相邻分组）；id 满足 V38 arc 规则。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ManifestArc(
            String id,
            String label,
            int order,
            List<String> sourceChapters,
            long charCount) {
    }
}
