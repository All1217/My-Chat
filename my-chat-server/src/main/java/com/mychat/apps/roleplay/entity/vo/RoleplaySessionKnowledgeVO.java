package com.mychat.apps.roleplay.entity.vo;

import java.util.List;

/** 会话维度的知识库视图：角色绑定、会话覆盖与最终生效列表。 */
public record RoleplaySessionKnowledgeVO(
        List<RoleplayKnowledgeBindingVO> character,
        List<RoleplayKnowledgeBindingVO> session,
        List<RoleplayKnowledgeBindingVO> effective) {
}
