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

/** 角色扮演会话；id 与 conversationId 一致。 */
@TableName("roleplay_session")
@Data
public class RoleplaySession {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("character_id")
    private String characterId;

    @TableField("conversation_id")
    private String conversationId;

    @TableField("user_key")
    private String userKey;

    @TableField("title")
    private String title;

    @TableField("status")
    private String status;

    @TableField("turn_count")
    private Integer turnCount;

    @TableField(value = "card_snapshot", typeHandler = JsonbStringTypeHandler.class)
    private String cardSnapshot;

    @TableField("schema_version")
    private String schemaVersion;

    @TableField("opening_message")
    private String openingMessage;

    @TableField("evaluation_id")
    private String evaluationId;

    /** 会话篇章：创建时取角色 current_arc，可在会话内覆盖；ALL 表示通用。 */
    @TableField("story_arc")
    private String storyArc;

    /** 会话模式：STORY=剧情演绎；COMPANION=自由陪伴。 */
    @TableField("conversation_mode")
    private String conversationMode;

    /** 剧情模式用户身份 JSON；自由陪伴为空。 */
    @TableField(value = "user_persona", typeHandler = JsonbStringTypeHandler.class)
    private String userPersona;

    /** 结束方：USER / CHARACTER。 */
    @TableField("ended_by")
    private String endedBy;

    /** 结束原因：USER_MANUAL / NATURAL_EXIT / BOUNDARY_EXIT。 */
    @TableField("end_reason")
    private String endReason;

    /** 角色主动结束时给用户看的摘要。 */
    @TableField("end_summary")
    private String endSummary;

    @TableField(value = "started_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime startedAt;

    @TableField("ended_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime endedAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
