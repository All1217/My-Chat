package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Schema(description = "文档元数据")
@TableName(value = "document_meta", autoResultMap = true)
@Data
public class DocumentMeta {

    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";
    @Schema(description = "唯一标识")
    @TableId(type = IdType.INPUT)
    private String id;

    @Schema(description = "所属知识库ID")
    @TableField(value = "kb_id")
    private String kbId;

    @Schema(description = "文件名")
    @TableField(value = "filename")
    private String filename;

    @Schema(description = "文件大小（字节）")
    @TableField(value = "file_size")
    private Long fileSize;

    @Schema(description = "文件类型")
    @TableField(value = "file_type")
    private String fileType;

    @Schema(description = "分片数量")
    @TableField(value = "chunk_count")
    private Integer chunkCount;

    @Schema(description = "状态: PROCESSING / READY / FAILED")
    @TableField(value = "status")
    private String status;

    @Schema(description = "原始文件落盘路径")
    @JsonIgnore
    @TableField(value = "storage_path")
    private String storagePath;

    @Schema(description = "入库失败原因")
    @TableField(value = "error_message")
    private String errorMessage;

    @Schema(description = "可选篇章标识（角色目录自动知识库按 arc 入库）")
    @TableField(value = "arc")
    private String arc;

    @Schema(description = "文档处理器版本")
    @TableField(value = "processor_version")
    private String processorVersion;

    @Schema(description = "生效的处理 profile 快照")
    @TableField(value = "processing_profile", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> processingProfile;

    @Schema(description = "文档级 LLM 元数据")
    @TableField(value = "llm_metadata", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> llmMetadata;

    @Schema(description = "解析/增强警告")
    @TableField(value = "processing_warnings", typeHandler = JsonbListTypeHandler.class)
    private List<Object> processingWarnings;

    @Schema(description = "创建时间")
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @Schema(description = "更新时间")
    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
