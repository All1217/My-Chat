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

/** 角色扮演世界书条目。 */
@TableName("roleplay_lorebook_entry")
@Data
public class RoleplayLorebookEntry {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("character_id")
    private String characterId;

    /** JSON 数组字符串，服务层 Jackson 解析为 List<String>。 */
    @TableField(value = "keys", typeHandler = JsonbStringTypeHandler.class)
    private String keys;

    @TableField("content")
    private String content;

    @TableField("priority")
    private Integer priority;

    @TableField("position")
    private String position;

    @TableField("enabled")
    private Boolean enabled;

    /** 生效篇章；ALL 表示所有篇章触发生效，其余仅匹配对应会话篇章。 */
    @TableField("arc")
    private String arc;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
