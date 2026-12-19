package com.mychat.apps.roleplay.creation.workspace;

import com.mychat.apps.roleplay.entity.vo.RoleplayKnowledgeBindingVO;

import java.util.List;

/** 保存并（可选）开聊结果；知识库失败只回 warnings，不回滚角色/会话。 */
public record RoleplayWorkspaceSaveVO(
        String characterId,
        String sessionId,
        String initialArc,
        List<RoleplayKnowledgeBindingVO> kbBindings,
        List<String> warnings,
        List<String> kbWarnings) {
}
