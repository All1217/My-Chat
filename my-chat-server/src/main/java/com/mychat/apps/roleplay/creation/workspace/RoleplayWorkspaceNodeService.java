package com.mychat.apps.roleplay.creation.workspace;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceNode;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceNodeMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** 工作区导入节点 Checkpoint：按 import_id + node_key 读写产物与状态。 */
@Service
public class RoleplayWorkspaceNodeService {

    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCEEDED = "SUCCEEDED";
    public static final String STATUS_FAILED = "FAILED";

    private final RoleplayWorkspaceNodeMapper mapper;

    /** 注入节点 Mapper。 */
    public RoleplayWorkspaceNodeService(RoleplayWorkspaceNodeMapper mapper) {
        this.mapper = mapper;
    }

    /** 查询节点；不存在返回 null。 */
    public RoleplayWorkspaceNode find(String importId, String nodeKey) {
        return mapper.selectOne(new LambdaQueryWrapper<RoleplayWorkspaceNode>()
                .eq(RoleplayWorkspaceNode::getImportId, importId)
                .eq(RoleplayWorkspaceNode::getNodeKey, nodeKey)
                .last("LIMIT 1"));
    }

    /** 判断节点产物是否可复用：成功、有产物、prompt 版本与输入 hash 一致。 */
    public boolean reusable(RoleplayWorkspaceNode node, String promptVersion, String inputHash) {
        return node != null
                && STATUS_SUCCEEDED.equals(node.getStatus())
                && StringUtils.hasText(node.getArtifactJson())
                && promptVersion.equals(node.getPromptVersion())
                && inputHash.equals(node.getInputHash());
    }

    /** 标记节点开始（新建或更新）；attempts 递增。 */
    public RoleplayWorkspaceNode start(String importId, String nodeKey, String promptVersion,
                                       String inputHash, int attempt) {
        RoleplayWorkspaceNode node = find(importId, nodeKey);
        boolean exists = node != null;
        LocalDateTime now = LocalDateTime.now();
        if (node == null) {
            node = new RoleplayWorkspaceNode();
            node.setId("rpn_" + UUID.randomUUID().toString().replace("-", ""));
            node.setImportId(importId);
            node.setNodeKey(nodeKey);
        }
        node.setStatus(STATUS_RUNNING);
        node.setPromptVersion(promptVersion);
        node.setInputHash(inputHash);
        node.setAttempts(attempt);
        node.setStartedAt(now);
        node.setErrorMessage(null);
        node.setUpdatedAt(now);
        if (!exists) {
            mapper.insert(node);
        } else {
            mapper.updateById(node);
        }
        return node;
    }

    /** 写成功产物。 */
    public void markSuccess(RoleplayWorkspaceNode node, String artifactJson, int attempts) {
        LocalDateTime now = LocalDateTime.now();
        node.setStatus(STATUS_SUCCEEDED);
        node.setArtifactJson(artifactJson);
        node.setAttempts(attempts);
        node.setErrorMessage(null);
        node.setFinishedAt(now);
        node.setUpdatedAt(now);
        mapper.updateById(node);
    }

    /** 写失败状态与可读错误（≤1000 字）。 */
    public void markFailed(RoleplayWorkspaceNode node, String error, int attempts) {
        LocalDateTime now = LocalDateTime.now();
        node.setStatus(STATUS_FAILED);
        node.setAttempts(attempts);
        node.setErrorMessage(RoleplayWorkspaceTextUtils.truncate(error, 1000));
        node.setFinishedAt(now);
        node.setUpdatedAt(now);
        mapper.updateById(node);
    }

    /** 列出导入的全部节点（自检/调试）。 */
    public List<RoleplayWorkspaceNode> listByImport(String importId) {
        return mapper.selectList(new LambdaQueryWrapper<RoleplayWorkspaceNode>()
                .eq(RoleplayWorkspaceNode::getImportId, importId)
                .orderByAsc(RoleplayWorkspaceNode::getNodeKey));
    }

}
