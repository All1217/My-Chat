package com.mychat.apps.roleplay.creation.workspace;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 角色扮演目录导入配置：预算、并发、采样、模型路由与自动知识库开关。 */
@Data
@Component
@ConfigurationProperties(prefix = "roleplay.workspace")
public class RoleplayWorkspaceProperties {

    /** 候选文本文件上限（非文本文件只计入忽略统计）。 */
    private int maxFiles = 3000;

    /** 单文件上限（MB），与知识库入库配置对齐。 */
    private int maxFileMb = 50;

    /** 选中文本总字符上限（防超长作品拖垮解析/内存）。 */
    private long maxTotalChars = 12_000_000L;

    /** Map 分块大小（字符）。 */
    private int chunkChars = 30_000;

    /** Map 并发调用上限。 */
    private int mapConcurrency = 4;

    /** 全局（跨导入任务共享）结构化 LLM 并发上限。 */
    private int globalLlmConcurrency = 4;

    /** 结构化抽取专用输出上限（与聊天思考模式隔离，避免 8192 被思考耗尽）。 */
    private int structuredMaxTokens = 16384;

    /** E2 世界书分批：每批覆盖的 arc 数量（默认 1，隔离篇章边界，避免后续篇章内容串入早期 arc）。 */
    private int lorebookBatchArcs = 1;

    /** 单节点最大重试次数（总尝试 = maxRetries + 1）。 */
    private int maxRetries = 2;

    /** 单次 LLM 调用超时（秒）。 */
    private int callTimeoutSeconds = 120;

    /** 整单硬超时（秒）。 */
    private int jobTimeoutSeconds = 1800;

    /** quick 档总采样字符预算。 */
    private int quickSampleChars = 600_000;

    /** standard 档总采样字符预算。 */
    private int standardSampleChars = 2_500_000;

    /** 初始篇章优先采样字符预算。 */
    private int initialArcMaxChars = 300_000;

    /** Reduce 阶段最多给模型的字符数（超出时按 arc 二次压缩/裁剪）。 */
    private int reduceMaxChars = 60_000;

    /** 最多篇章数；超出按相邻章节确定性分组。 */
    private int maxArcs = 16;

    /** 单角色世界书默认上限（RoleplayLorebookService 的硬上限为 200）。 */
    private int maxLorebookEntries = 80;

    /** 默认深度：auto / quick / standard / deep。 */
    private String depth = "auto";

    /** 保存时是否默认自动建知识库。 */
    private boolean autoKb = true;

    /** 自动建知识库的解析文本总字符预算；超出时跳过并给 warning，避免一次灌入整本书触发向量额度/限流。 */
    private long autoKbMaxTotalChars = 800_000L;

    /** 是否默认开启 Reviewer 校验。 */
    private boolean reviewEnabled = true;

    /** Map 模型 ID；空表示复用轻量 utility 客户端。 */
    private String summaryModelId = "";

    /** Reduce 模型 ID；空表示复用 workflow 客户端。 */
    private String reduceModelId = "";

    /** Reviewer 模型 ID；空表示复用 workflow 客户端。 */
    private String reviewerModelId = "";

    /** 测试用：同步执行生成任务，不提交 async_job。 */
    private boolean inline = false;
}
