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

/** 角色扮演创作工作台草稿。 */
@TableName("roleplay_creation_draft")
@Data
public class RoleplayCreationDraft {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("status")
    private String status;

    @TableField("job_id")
    private String jobId;

    /** JSON 字符串数组：上传资料文件名。 */
    @TableField(value = "source_files", typeHandler = JsonbStringTypeHandler.class)
    private String sourceFiles;

    /** JSON：RoleplayCreationPayload。 */
    @TableField(value = "draft_json", typeHandler = JsonbStringTypeHandler.class)
    private String draftJson;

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
