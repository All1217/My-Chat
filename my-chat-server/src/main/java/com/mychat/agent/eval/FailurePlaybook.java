package com.mychat.agent.eval;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 失败根因 Playbook：把已知失败类映射成人话解释、建议下一步与回归入口。
 * <p>
 * 静态、可测试、零 token；新失败类先落 UNKNOWN 再补条目，不做 AI 根因分析。
 */
public final class FailurePlaybook {

    /** Playbook 版本；新增/调整根因文案时递增。 */
    public static final String VERSION = "playbook-v1";

    /** 一条根因说明。 */
    public record Entry(String code, String title, String category, String severity,
                        String explanation, String suggestion, String regressionEntry) {
    }

    private static final Map<String, Entry> ENTRIES = build();

    /** 工具类不实例化。 */
    private FailurePlaybook() {
    }

    /** 取根因说明；未知码回落 UNKNOWN。 */
    public static Entry get(String code) {
        Entry entry = code == null ? null : ENTRIES.get(code);
        return entry != null ? entry : ENTRIES.get("UNKNOWN");
    }

    /** 是否登记了该根因。 */
    public static boolean known(String code) {
        return code != null && ENTRIES.containsKey(code);
    }

    /** 全部根因条目。 */
    public static List<Entry> all() {
        return List.copyOf(ENTRIES.values());
    }

    /** 构建静态表。 */
    private static Map<String, Entry> build() {
        Map<String, Entry> m = new LinkedHashMap<>();
        m.put("DECISION_PARSE", new Entry("DECISION_PARSE",
                "Planner 输出不可解析或未过校验", "MODEL", "HIGH",
                "两次结构化决策尝试均失败：JSON 解析失败或字段校验不通过（常见：finish 缺 finalOutput、actionId 不在白名单、完成契约未满足）。",
                "打开诊断查看每次尝试的校验错误与原始输出预览；按错误修 Prompt / 契约 / 模型输出格式，并跑 agent-eval 回归。",
                "AgentEvalIncidentRegressionTest（inbox 用例）"));
        m.put("DECISION_EMPTY", new Entry("DECISION_EMPTY",
                "决策器返回空结果", "MODEL", "HIGH",
                "模型调用返回了空结构化载荷，不是 JSON 校验失败。",
                "先查模型端点、超时与结构化输出支持，再考虑 Prompt 措辞。",
                "模型端点/超时排查后再补用例"));
        m.put("ROLEPLAY_FINISH_REJECTED", new Entry("ROLEPLAY_FINISH_REJECTED",
                "角色扮演未调动作就申请 finish", "MODEL", "HIGH",
                "连续 4 次（MAX_FINISH_REJECTIONS=3）Planner 在未调用 roleplay 动作前就 finish，被 RoleplayAnswerPolicy 拒绝，最终归类为 DECISION_ERROR。",
                "核对 ROLEPLAY plannerGuidance 是否被遵循；评估是否改为角色直出（不经 Planner）或强化强制规则。",
                "AgentEvalIncidentRegressionTest（guardRule=FINISH_REJECTED）"));
        m.put("MODEL_TRANSPORT", new Entry("MODEL_TRANSPORT",
                "模型传输 / 限流 / 超时", "MODEL", "HIGH",
                "模型调用异常表现为超时、连接失败或限流（429/5xx），不是输出格式问题。",
                "检查模型端点、网络、限流与超时配置；必要时重试该 Run。",
                "按错误类型补齐模型传输用例"));
        m.put("GUARD_REPEAT_ACTION", new Entry("GUARD_REPEAT_ACTION",
                "重复动作触发 LoopGuard", "GUARD", "MEDIUM",
                "Planner 连续给出相同动作/指令或同一动作连续成功 3 次，被 LoopGuard 拦下。",
                "看重复动作与观察是否真的没有新增信息；改引导或工具观察，不要盲加预算。",
                "main-repeat-guard-001"));
        m.put("GUARD_NO_NEW_OBSERVATION", new Entry("GUARD_NO_NEW_OBSERVATION",
                "连续步骤无新增信息", "GUARD", "MEDIUM",
                "连续两步观察文本完全一致，被 LoopGuard 判为空转。",
                "确认工具是否真的返回相同内容；改检索/工具参数或让 Planner 换路径。",
                "main-guard-no-new-observation-001"));
        m.put("BUDGET_STEP", new Entry("BUDGET_STEP",
                "步数预算耗尽", "BUDGET", "MEDIUM",
                "达到场景 maxSteps 上限仍未完成。",
                "区分任务确实需要更多步与原地打转：看步间观察是否新增、预算提示是否被遵循。",
                "main-step-budget-001"));
        m.put("BUDGET_TOOL", new Entry("BUDGET_TOOL",
                "工具/动作预算耗尽", "BUDGET", "MEDIUM",
                "动作步数超过 maxToolCalls（按动作步数计，不是真实工具次数）。",
                "检查是否重复动作或场景预算过小；优先减少无效工具调用。",
                "main-tool-budget-001"));
        m.put("BUDGET_TOKEN", new Entry("BUDGET_TOKEN",
                "Token 预算耗尽", "BUDGET", "MEDIUM",
                "启用 enforceTokens 时本轮 token 超过 maxTokens。",
                "看是否长上下文/长观察；压缩上下文或调整预算。",
                "main-token-budget-001"));
        m.put("BUDGET_DURATION", new Entry("BUDGET_DURATION",
                "耗时预算耗尽", "BUDGET", "MEDIUM",
                "本轮耗时超过 maxDurationMs。",
                "查慢模型/工具/长上下文；必要时调超时或拆分任务。",
                "main-code-duration-budget-001"));
        m.put("ACTION_NOT_ALLOWED", new Entry("ACTION_NOT_ALLOWED",
                "Planner 选了白名单外动作", "POLICY", "HIGH",
                "动作不在场景 Profile 的 allowedActions，或动作未注册。",
                "修 plannerGuidance 或放开白名单；不要把禁用动作写进提示。",
                "main-invalid-action-001"));
        m.put("PREPARE_BLOCKED", new Entry("PREPARE_BLOCKED",
                "幂等 journal 拒绝执行", "POLICY", "MEDIUM",
                "动作准备阶段被幂等日志阻断（重复执行/幂等键冲突）。",
                "查幂等键与重复执行；确认是否需要重放；不要绕过 journal。",
                "main-code-prepare-blocked-001"));
        m.put("APPROVAL_REJECTED", new Entry("APPROVAL_REJECTED",
                "人工审批被拒绝", "APPROVAL", "MEDIUM",
                "高风险动作等待审批后被拒绝，Run 收口为 FAILED。",
                "审批处置导致，不算模型失败；查看审批备注后续处理。",
                "审批通过/拒绝用例"));
        m.put("APPROVAL_EXPIRED", new Entry("APPROVAL_EXPIRED",
                "人工审批过期", "APPROVAL", "MEDIUM",
                "审批超过 expires-hours 未处理或过期后才决策。",
                "重新发起任务并按需批准；不要自动重放已拒绝动作。",
                "审批通过/拒绝用例"));
        m.put("APPROVAL_PENDING", new Entry("APPROVAL_PENDING",
                "等待人工审批", "APPROVAL", "LOW",
                "Run 处于 WAITING_APPROVAL，不是失败。",
                "到运维接口处理审批；处理后 resume。",
                "main-approval-wait-001"));
        m.put("QUALITY_LOW", new Entry("QUALITY_LOW",
                "质量评估未通过", "QUALITY", "MEDIUM",
                "自动质量评估（评分/rubric）未达通过线。",
                "看维度分与证据，按低分维度修正；必要时人工复核。",
                "场景锚点/质量用例（P2）"));
        m.put("GROUNDING_LOW", new Entry("GROUNDING_LOW",
                "知识接地不足 / 引用不可信", "QUALITY", "MEDIUM",
                "角色扮演复盘的知识接地维未通过，或出现未验证引用/弱证据。",
                "检查知识库检索、世界书命中与引用；补设定或修生成。",
                "RAG Golden Set 基线（待真实 Key）"));
        m.put("CONTROL_CANCELLED", new Entry("CONTROL_CANCELLED",
                "用户取消", "CONTROL", "LOW",
                "运行被用户或外部信号取消，不是失败。",
                "控制类终态，不算失败；需要时重新发起。",
                "main-code-cancelled-001"));
        m.put("CONTROL_PAUSED", new Entry("CONTROL_PAUSED",
                "外部暂停", "CONTROL", "LOW",
                "运行被外部信号暂停，不是失败。",
                "控制类终态，不算失败；恢复后继续。",
                "main-code-paused-signal-001"));
        m.put("UNKNOWN", new Entry("UNKNOWN",
                "未归因失败", "UNKNOWN", "MEDIUM",
                "现有证据不足以归因（历史 Run 缺 span/原始输出，或属于新失败类）。",
                "查看错误文本与时间线；补充 Playbook 或标记已知。",
                "按错误文本人工构造用例"));
        return m;
    }
}
