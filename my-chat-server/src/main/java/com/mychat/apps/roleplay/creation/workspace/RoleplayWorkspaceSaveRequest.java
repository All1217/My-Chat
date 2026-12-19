package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;

import java.util.List;

/** 保存草稿并可选直接开聊；startSession/autoKb 缺省跟随配置/true。 */
public record RoleplayWorkspaceSaveRequest(
        RoleplayCardRequest card,
        List<RoleplayLorebookEntryRequest> lorebookEntries,
        String initialArc,
        Boolean startSession,
        Boolean autoKb) {
}
