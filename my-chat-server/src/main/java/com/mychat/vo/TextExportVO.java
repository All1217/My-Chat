package com.mychat.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 通用文本文件导出结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TextExportVO {

    /** 建议下载文件名。 */
    private String filename;

    /** 响应内容类型。 */
    private String contentType;

    /** UTF-8 文本内容。 */
    private String content;
}
