package com.mychat.apps.roleplay.creation.workspace;

/** 目录扫描请求：服务端本地绝对路径 + 可选集合/外传开关。 */
public record RoleplayWorkspaceScanRequest(
        String path,
        String collectionId,
        Boolean includeExtras) {
}
