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

/** 角色扮演目录导入任务；承载 manifest/progress/result，原文不入库。 */
@TableName("roleplay_workspace_import")
@Data
public class RoleplayWorkspaceImport {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("status")
    private String status;

    @TableField("job_id")
    private String jobId;

    @TableField("source_path")
    private String sourcePath;

    @TableField(value = "config_json", typeHandler = JsonbStringTypeHandler.class)
    private String configJson;

    @TableField(value = "manifest_json", typeHandler = JsonbStringTypeHandler.class)
    private String manifestJson;

    @TableField(value = "progress_json", typeHandler = JsonbStringTypeHandler.class)
    private String progressJson;

    @TableField(value = "result_json", typeHandler = JsonbStringTypeHandler.class)
    private String resultJson;

    @TableField("saved_character_id")
    private String savedCharacterId;

    @TableField("saved_session_id")
    private String savedSessionId;

    @TableField("error_message")
    private String errorMessage;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField(value = "finished_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime finishedAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
