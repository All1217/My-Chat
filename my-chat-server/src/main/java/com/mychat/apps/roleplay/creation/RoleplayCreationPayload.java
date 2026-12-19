package com.mychat.apps.roleplay.creation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;

import java.util.List;

/** 创作抽取的结构化输出：角色卡 + 世界书条目草稿。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayCreationPayload(
        RoleplayCardRequest card,
        List<LorebookItem> lorebookEntries) {

    /** 草稿中的世界书条目；字段与正式保存请求一致。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LorebookItem(
            List<String> keys,
            String content,
            Integer priority,
            String position,
            Boolean enabled) {
    }
}
