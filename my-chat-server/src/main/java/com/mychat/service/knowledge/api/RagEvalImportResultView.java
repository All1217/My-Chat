package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 评估用例导入结果。
 */
@Data
public class RagEvalImportResultView {

    private String kbId;
    private int imported;
}
