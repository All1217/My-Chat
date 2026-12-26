package com.mychat.apps.papertrade.entity.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 历史表导出结果：单表或多表，text/base64 内容。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaperHistoryExportVO {

    /** 表名；总导出为 ALL。 */
    private String tableName;

    /** sql / csv / txt。 */
    private String format;

    /** 建议下载文件名。 */
    private String filename;

    /** 建议的 MIME 类型。 */
    private String contentType;

    /** text 为 UTF-8 文本，base64 为二进制 ZIP。 */
    private String encoding;

    /** 导出内容。 */
    private String content;
}
