package com.mychat.document.spi;

import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;

/** 单格式/外部解析器扩展点。 */
public interface DocumentParser {

    /** 解析器名称，用于日志与快照。 */
    String name();

    /** 是否支持该文件名/内容。 */
    boolean supports(DocumentSource source);

    /** 解析文件为有序文档块。 */
    ParsedDocument parse(DocumentSource source) throws Exception;
}
