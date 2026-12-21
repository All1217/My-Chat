package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Agent 评估体系配置；关闭时评估/事故/投影全部短路，旧监控与运行路径不变。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.eval")
public class AgentEvalProperties {

    /** 一键总开关；false 时旧 `/monitor` 行为照旧、不写评估表/事故。 */
    private boolean enabled = true;

    /** 是否启用 LLM judge（确定性评估不受影响）。 */
    private boolean llmEnabled = true;

    /** 是否允许保存失败 attempt 的原始输出预览（仅诊断接口可见）。 */
    private boolean rawPreviewEnabled = true;

    /** 原始输出预览最大字符数。 */
    private int rawPreviewMaxChars = 500;

    /** 原始输出预览保留天数（过期清空）。 */
    private int rawPreviewRetentionDays = 14;

    /** judge 模型 id；空表示复用 agentWorkflowChatClient。 */
    private String judgeModel = "";

    /** judge 输入目标最大 token 估算上限。 */
    private int judgeInputMaxTokens = 4000;

    /** 周评估 token 硬上限；超限写 SKIPPED(SKIPPED_BUDGET)。 */
    private int weeklyTokenBudget = 100_000;

    /** 低于该样本数不展示比率，只展示计数。 */
    private int minSampleForRate = 5;

    /** 成功样本随机抽检人工复核比例（0 表示不抽检）。 */
    private double reviewSampleRate = 0.1;

    /** 单场景每周评估上限：票仓分析全量、上限 10。 */
    private int warehouseMaxPerWeek = 10;

    /** 主聊天每周 judge 上限。 */
    private int mainChatMaxPerWeek = 3;

    /** 主聊天 judge 抽样比例。 */
    private double mainChatRate = 0.1;

    /** 模拟炒股质检类 judge 每周上限。 */
    private int papertradeMaxPerWeek = 5;

    /** 事故用例导出目录（相对服务端工作目录）。 */
    private String inboxDir = "target/agent-eval/inbox";

    /** 事故历史回填默认窗口天数。 */
    private int incidentBackfillDays = 7;
}
