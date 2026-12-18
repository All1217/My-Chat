package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 某文档的只读分段列表，带文件名方便抽屉标题。
 */
@Data
public class DocumentChunkListView {

    private String documentId;
    private String filename;
    private List<DocumentChunkItemView> chunks = new ArrayList<>();
}
