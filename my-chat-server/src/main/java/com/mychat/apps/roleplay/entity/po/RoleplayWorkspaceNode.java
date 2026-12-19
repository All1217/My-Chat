package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.apps.roleplay.mapper.typehandler.JsonbStringTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;

/** 工作区导入节点 Checkpoint/Artifact；import_id + node_key 唯一。 */
@TableName("roleplay_workspace_node")
@Data
public class RoleplayWorkspaceNode {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("import_id")
    private String importId;

    @TableField("node_key")
    private String nodeKey;

    @TableField("status")
    private String status;

    @TableField("prompt_version")
    private String promptVersion;

    @TableField("input_hash")
    private String inputHash;

    @TableField(value = "artifact_json", typeHandler = JsonbStringTypeHandler.class)
    private String artifactJson;

    @TableField("error_message")
    private String errorMessage;

    @TableField("attempts")
    private Integer attempts;

    @TableField("started_at")
    private LocalDateTime startedAt;

    @TableField("finished_at")
    private LocalDateTime finishedAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
