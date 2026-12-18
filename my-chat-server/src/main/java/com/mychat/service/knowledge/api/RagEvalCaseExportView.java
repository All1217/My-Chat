package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 评估用例 JSON 导出结构。
 */
@Data
public class RagEvalCaseExportView {

    private String kbId;
    private String kbName;
    private String metricVersion;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime exportedAt;

    private List<RagEvalCaseImportItem> cases = new ArrayList<>();
}
