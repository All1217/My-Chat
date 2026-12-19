package com.mychat.apps.roleplay.knowledge;

import com.mychat.common.ChatCitation;
import com.mychat.service.knowledge.api.RetrievalHit;

import java.util.List;

/** 角色扮演知识检索结果：注入块、NDJSON 引用、原始命中与降级标记。 */
public record RoleplayKnowledgeResult(
        String promptBlock,
        List<ChatCitation> citations,
        List<RetrievalHit> hits,
        int filteredCount,
        boolean fallback) {

    /** 空结果：不注块、不发引用、不报错。 */
    public static RoleplayKnowledgeResult empty() {
        return new RoleplayKnowledgeResult("", List.of(), List.of(), 0, false);
    }
}
