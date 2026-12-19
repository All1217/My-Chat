package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/** 角色/会话与知识库的绑定行。 */
@TableName("roleplay_knowledge_binding")
@Data
public class RoleplayKnowledgeBinding {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("owner_type")
    private String ownerType;

    @TableField("owner_id")
    private String ownerId;

    @TableField("kb_id")
    private String kbId;

    @TableField("priority")
    private Integer priority;

    @TableField("enabled")
    private Boolean enabled;

    /** 生效篇章；ALL 表示所有篇章生效，其余仅匹配对应会话篇章。 */
    @TableField("arc")
    private String arc;

    /** true 时该 KB 内文档按 arc 元数据按会话当前篇章过滤。 */
    @TableField("arc_scoped")
    private Boolean arcScoped;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
