package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayLorebookEntryRequest;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;

import java.util.List;

/** 保存草稿并可选直接开聊；startSession/autoKb 缺省跟随配置/true。 */
public record RoleplayWorkspaceSaveRequest(
        RoleplayCardRequest card,
        List<RoleplayLorebookEntryRequest> lorebookEntries,
        String initialArc,
        Boolean startSession,
        Boolean autoKb,
        String conversationMode,
        RoleplayUserPersona userPersona) {

    /** 兼容旧调用：未传模式/身份，开聊时默认自由陪伴。 */
    public RoleplayWorkspaceSaveRequest(RoleplayCardRequest card,
                                        List<RoleplayLorebookEntryRequest> lorebookEntries,
                                        String initialArc, Boolean startSession, Boolean autoKb) {
        this(card, lorebookEntries, initialArc, startSession, autoKb, null, null);
    }
}
