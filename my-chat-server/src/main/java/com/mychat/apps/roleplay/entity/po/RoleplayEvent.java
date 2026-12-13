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

/** 角色扮演只追加事件。 */
@TableName("roleplay_event")
@Data
public class RoleplayEvent {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("session_id")
    private String sessionId;

    @TableField("event_type")
    private String eventType;

    @TableField("turn_no")
    private Integer turnNo;

    @TableField(value = "payload", typeHandler = JsonbStringTypeHandler.class)
    private String payload;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;
}
