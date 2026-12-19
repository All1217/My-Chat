package com.mychat.apps.roleplay.creation.workspace;

import java.util.List;

/** 启动目录一键生成请求。 */
public record RoleplayWorkspaceStartRequest(
        String path,
        String collectionId,
        Boolean includeExtras,
        String targetCharacter,
        List<String> targetAliases,
        String depth,
        Boolean autoKb,
        Boolean autoStart) {
}
