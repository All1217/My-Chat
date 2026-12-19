package com.mychat.document.spi;

import com.mychat.document.api.ParsedDocument;

/** 文档块清洗与规范化阶段。 */
public interface DocumentCleaner {

    /** 返回清洗后的文档中间表示。 */
    ParsedDocument clean(ParsedDocument document);
}
