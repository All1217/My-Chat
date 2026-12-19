package com.mychat.apps.roleplay.creation;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;

import java.util.List;

/** 创作工作台“保存为角色”的请求：人工编辑后的角色卡 + 世界书条目。 */
public record RoleplayCreationSaveRequest(
        RoleplayCardRequest card,
        List<RoleplayLorebookEntryRequest> lorebookEntries) {
}
