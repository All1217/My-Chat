package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** 持久化在 import.config_json 的生成配置。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayWorkspaceConfig(
        String path,
        String collectionId,
        boolean includeExtras,
        String targetCharacter,
        List<String> targetAliases,
        String depth,
        boolean autoKb,
        boolean autoStart) {
}
