package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.apps.roleplay.mapper.typehandler.JsonbStringTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;

/** 角色扮演角色卡。 */
@TableName("roleplay_character")
@Data
public class RoleplayCharacter {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("name")
    private String name;

    @TableField("summary")
    private String summary;

    @TableField(value = "card_json", typeHandler = JsonbStringTypeHandler.class)
    private String cardJson;

    @TableField("schema_version")
    private String schemaVersion;

    @TableField(value = "tags", typeHandler = JsonbStringTypeHandler.class)
    private String tags;

    @TableField("avatar_url")
    private String avatarUrl;

    @TableField("source")
    private String source;

    @TableField("builtin_key")
    private String builtinKey;

    @TableField("status")
    private String status;

    @TableField("card_version")
    private Integer cardVersion;

    /** 角色当前篇章；ALL 表示通用；新会话创建时冻结为会话 story_arc。 */
    @TableField("current_arc")
    private String currentArc;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
