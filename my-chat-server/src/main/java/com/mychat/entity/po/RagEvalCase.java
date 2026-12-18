package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * RAG 评估用例：问题、可选标准答案与期望命中 chunk 快照。
 */
@Data
@TableName(value = "rag_eval_case", autoResultMap = true)
public class RagEvalCase {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("kb_id")
    private String kbId;

    @TableField("query")
    private String query;

    @TableField("ground_truth_answer")
    private String groundTruthAnswer;

    @TableField(value = "expected_chunks", typeHandler = JsonbListTypeHandler.class)
    private List<Object> expectedChunks;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
