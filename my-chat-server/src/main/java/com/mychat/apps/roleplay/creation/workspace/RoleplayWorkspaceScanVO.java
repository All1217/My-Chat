package com.mychat.apps.roleplay.creation.workspace;

import java.util.List;

/** 目录预扫描结果：识别报告；不落库、不调用 LLM。 */
public record RoleplayWorkspaceScanVO(
        String sourcePath,
        String rootPath,
        List<CollectionInfo> collections,
        String selectedCollectionId,
        List<ChapterInfo> chapters,
        List<IgnoredGroup> ignored,
        ScanStats stats,
        List<String> warnings) {

    /** 候选正文集合（如 ch / jp）。 */
    public record CollectionInfo(
            String id,
            String path,
            String language,
            int fileCount,
            long charCount,
            int chapterCount,
            boolean recommended) {
    }

    /** 章节预览。 */
    public record ChapterInfo(
            String id,
            String label,
            int order,
            int fileCount,
            long charCount,
            boolean extra) {
    }

    /** 忽略/排除统计组。 */
    public record IgnoredGroup(
            String reason,
            String path,
            int fileCount,
            long bytes) {
    }

    /** 目录统计。 */
    public record ScanStats(
            int totalFiles,
            long totalBytes,
            int selectedFiles,
            long selectedBytes,
            long selectedChars,
            int chapterCount,
            int ignoredFiles,
            long ignoredBytes) {
    }
}
