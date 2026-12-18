package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 评估用例公开视图。
 */
@Data
public class RagEvalCaseView {

    private String id;
    private String kbId;
    private String query;
    private String groundTruthAnswer;
    private List<RagEvalExpectedChunk> expectedChunks = new ArrayList<>();

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
