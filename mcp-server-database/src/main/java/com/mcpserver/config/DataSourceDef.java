package com.mcpserver.config;

import lombok.Data;

/** 单个数据源的静态配置（对应 datasources.yaml 中 app.database.datasources 的一项）。 */
@Data
public class DataSourceDef {

    /** 数据源 id：工具 datasource 参数取值，大小写不敏感且必须唯一。 */
    private String id;

    /** 展示名，出现在 list_datasources 与响应 connection 块。 */
    private String name;

    /** 方言：postgresql | mysql；留空则从 jdbc-url 前缀推断。 */
    private String dialect;

    /** JDBC URL；密码不要写进 URL。 */
    private String jdbcUrl;

    /** 账号。 */
    private String username;

    /** 密码；建议写成 ${ENV_NAME:} 引用环境变量，避免随仓库泄漏。 */
    private String password;

    /** 是否只读；null 表示继承全局 app.database.read-only。 */
    private Boolean readOnly;

    /** 查询结果最大行数；null 表示继承全局。 */
    private Integer maxRows;

    /** 单单元格截断长度；null 表示继承全局。 */
    private Integer maxCellLength;

    /** 查询超时秒数；null 表示继承全局。 */
    private Integer queryTimeoutSeconds;

    /** false 时不注册该数据源。 */
    private boolean enabled = true;
}
