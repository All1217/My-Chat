package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.apps.roleplay.mapper.typehandler.JsonbStringTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;

/** 角色复盘成长档案：一个会话一行，保留最新成功评估的改进建议。 */
@TableName("roleplay_growth_archive")
@Data
public class RoleplayGrowthArchive {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("character_id")
    private String characterId;

    @TableField("session_id")
    private String sessionId;

    @TableField("evaluation_id")
    private String evaluationId;

    @TableField("conversation_mode")
    private String conversationMode;

    @TableField("overall_comment")
    private String overallComment;

    @TableField(value = "improvements", typeHandler = JsonbStringTypeHandler.class)
    private String improvements;

    @TableField(value = "flags", typeHandler = JsonbStringTypeHandler.class)
    private String flags;

    /** true=用户已清除，不再展示/注入；新复盘成功会重新激活。 */
    @TableField("cleared")
    private Boolean cleared;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
