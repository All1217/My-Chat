package com.mychat.document.api;

import lombok.Data;

/**
 * 解析后的有序文档块：保留标题层级、章节路径、页码与块类型。
 */
@Data
public class DocumentBlock {

    private BlockType type = BlockType.PARAGRAPH;
    private String text = "";
    private Integer headingLevel;
    private String sectionPath;
    private Integer pageNo;
    private int order;

    public DocumentBlock() {
    }

    public DocumentBlock(BlockType type, String text, Integer headingLevel, String sectionPath,
                         Integer pageNo, int order) {
        this.type = type;
        this.text = text;
        this.headingLevel = headingLevel;
        this.sectionPath = sectionPath;
        this.pageNo = pageNo;
        this.order = order;
    }
}
