package com.mychat.apps.roleplay.creation.workspace;

import java.util.List;

/** 生成任务进度（落库 progress_json，前端轮询展示）。 */
public record RoleplayWorkspaceProgress(
        String phase,
        List<StepProgress> steps,
        int chaptersTotal,
        int chaptersDone,
        int mapTotal,
        int mapDone,
        String coverageNote,
        List<String> failedChapters,
        List<String> warnings) {

    /** 单步骤状态。 */
    public record StepProgress(String key, String label, String status, String detail) {
    }
}
