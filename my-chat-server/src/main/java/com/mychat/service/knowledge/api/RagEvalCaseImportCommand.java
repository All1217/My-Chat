package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.List;

/**
 * 评估用例 JSON 导入入参。
 */
@Data
public class RagEvalCaseImportCommand {

    private String kbId;
    private List<RagEvalCaseImportItem> cases;
}
