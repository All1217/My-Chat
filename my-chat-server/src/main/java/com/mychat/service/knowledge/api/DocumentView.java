package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档公开视图：字段与既有 HTTP 响应保持一致，不暴露落盘路径。
 */
@Schema(description = "文档元数据")
@Data
public class DocumentView {

    private String id;
    private String kbId;
    private String filename;
    private Long fileSize;
    private String fileType;
    private Integer chunkCount;
    private String status;
    private String errorMessage;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
