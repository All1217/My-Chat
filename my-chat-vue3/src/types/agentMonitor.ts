/** 通用 Agent 运行监测与诊断接口类型。 */
import type { AgentEvalAssessment, AgentEvalIncident, AgentEvalOverview } from './agentEval'

/** 场景目录项。 */
export interface AgentScenarioOption {
  id: string
  version: string
  allowedActions: string[]
  allowedTools: string[]
  maxSteps: number
  maxToolCalls: number
  answerPolicy: string
  qualityPolicy: string
  workflowStrategy: string
  hasSystemConstraint: boolean
  hasPlannerGuidance: boolean
  smokeCaseId: string
}

/** 统一统计窗口（上海自然日）。 */
export interface AgentMonitorWindow {
  from: string
  to: string
  zone: string
}

/** 运行状态计数；控制类与等待审批不算失败。 */
export interface AgentMonitorTotals {
  runs: number
  succeeded: number
  failed: number
  paused: number
  waitingApproval: number
  pendingApprovals: number
  budgetExhausted: number
  guardPaused: number
  cancelled: number
  pausedBySignal: number
  unresolved: number
}

/** 耗时口径：ELAPSED=执行耗时，WALL_CLOCK=墙钟，MIXED=混合，NONE=无样本。 */
export type AgentMonitorDurationBasis = 'ELAPSED' | 'WALL_CLOCK' | 'MIXED' | 'NONE'

/** 汇总指标；无样本时率为 null。 */
export interface AgentMonitorMetrics {
  successRate: number | null
  /** 成功率分母：终态数（SUCCEEDED+FAILED+CANCELLED+BUDGET_EXHAUSTED）。 */
  successRateN: number
  successRateCiLow: number | null
  successRateCiHigh: number | null
  avgDurationMs: number | null
  p50DurationMs: number | null
  maxDurationMs: number | null
  durationBasis: AgentMonitorDurationBasis | string
  totalTokens: number
  avgTokens: number | null
  steps: number
  tools: number
  actionSteps: number
  modelCalls: number
  toolCalls: number
  spanCount: number
}

/** 每日趋势点（failed 含 FAILED+BUDGET_EXHAUSTED；paused 含 PAUSED/WAITING_APPROVAL）。 */
export interface AgentMonitorTrendPoint {
  date: string
  succeeded: number
  failed: number
  paused: number
  other: number
}

/** 场景对比。 */
export interface AgentMonitorScenario {
  scenario: string
  runs: number
  successRate: number | null
  successRateN: number
  avgDurationMs: number | null
  tokens: number
}

/** 失败根因 Top（异常终态，不含控制类/等待审批）。 */
export interface AgentMonitorFailure {
  /** 根因聚合码（与 rootCauseCode 相同）。 */
  code: string
  rootCauseCode: string
  /** 人话原因（Playbook 标题）。 */
  reason: string
  /** 解释/提示。 */
  hint: string
  /** 建议下一步。 */
  suggestion: string
  category: string
  count: number
  latestRunId: string | null
  latestAt: string | null
  scenarios: string[]
  regressionCaseIds: string[]
}

/** 通用运行汇总（运行口径 + 评估概览）。 */
export interface AgentMonitorSummary {
  windowDays: number
  scenario?: string | null
  generatedAt: string
  window: AgentMonitorWindow
  totals: AgentMonitorTotals
  metrics: AgentMonitorMetrics
  trend: AgentMonitorTrendPoint[]
  scenarios: AgentMonitorScenario[]
  failures: AgentMonitorFailure[]
  /** 评估关闭或旧后端时为 null。 */
  evaluation: AgentEvalOverview | null
}

/** 通用运行明细行：运行事实 + 根因 + 质量结论 + 事故状态 + 评估关联。 */
export interface AgentMonitorRun {
  id: string
  scenario: string
  status: string
  createdAt?: string | null
  completedAt?: string | null
  durationMs?: number | null
  totalTokens?: number | null
  stepCount: number
  toolCount: number
  pendingApprovals: number
  errorMessage?: string | null
  failureCode?: string | null
  degraded: boolean
  actionSteps: number
  modelCalls: number
  spanCount: number
  rootCauseCode?: string | null
  rootCauseTitle?: string | null
  incidentId?: string | null
  incidentStatus?: string | null
  qualityVerdict?: string | null
  qualityScore?: number | null
  qualityDefinitionId?: string | null
  qualitySkipReason?: string | null
  reviewStatus?: string | null
  businessLabel?: string | null
  businessRef?: string | null
  attemptNo?: number | null
}

/** 运行明细查询参数（服务端过滤）。 */
export interface AgentMonitorRunQuery {
  days: number
  scenario?: string
  status?: string
  rootCause?: string
  quality?: string
  review?: string
  limit?: number
}

/** 公开时间线事件。 */
export interface AgentMonitorTimelineEvent {
  runId: string
  stepId: string
  parentStepId?: string | null
  type: string
  status: string
  displayName: string
  publicSummary: string
  elapsedMs: number
  details: Record<string, unknown>
}

/** 审批记录。 */
export interface AgentMonitorApproval {
  id: string
  runId: string
  stepId?: string | null
  actionId?: string | null
  status: string
  requestSummary?: string | null
  decidedBy?: string | null
  requestedAt?: string | null
  decidedAt?: string | null
}

/** 通用 Run 摘要（详情 / 诊断共用）。 */
export interface AgentRunSummary {
  id: string
  scenario: string
  profileVersion?: string | null
  businessRef?: string | null
  conversationId?: string | null
  status: string
  failureCode?: string | null
  degraded?: boolean
  currentStep?: number | null
  inputSummary?: string | null
  outputSummary?: string | null
  errorMessage?: string | null
  totalTokens?: number | null
  createdAt?: string | null
  updatedAt?: string | null
  completedAt?: string | null
}

/** 通用 Run 详情（公开时间线 + 审批）。 */
export interface AgentMonitorRunDetail {
  run: AgentRunSummary
  timeline: AgentMonitorTimelineEvent[]
  approvals: AgentMonitorApproval[]
}

/** 单次模型调用尝试（来自 MODEL span）。 */
export interface RunDiagnosisAttempt {
  attempt: number
  stepId?: string | null
  status?: string | null
  error?: string | null
  failureKind?: string | null
  /** 原始输出预览：已脱敏、最多 500 字，仅诊断可见。 */
  rawOutputPreview?: string | null
  promptTokens?: number | null
  completionTokens?: number | null
  elapsedMs?: number | null
  modelName?: string | null
}

/** 诊断证据条目。 */
export interface RunDiagnosisEvidence {
  kind: string
  ref: string
  summary: string
}

/** 失败诊断（读时派生；成功 Run 为 null；控制类 control=true）。 */
export interface RunDiagnosis {
  runId: string
  scenario: string
  status: string
  failureCode?: string | null
  degraded: boolean
  errorMessage?: string | null
  rootCauseCode: string
  rootCauseTitle: string
  category: string
  severity: string
  explanation: string
  suggestion: string
  originStepId?: string | null
  originStepIndex?: number | null
  originAttempt?: number | null
  attempts: RunDiagnosisAttempt[]
  evidence: RunDiagnosisEvidence[]
  reproduce: string[]
  historicalLimited: boolean
  playbookVersion: string
  control: boolean
}

/** 业务关联链接（route 为前端路由）。 */
export interface AgentDiagnosisLink {
  kind: string
  label: string
  ref: string
  route: string
}

/** Run 诊断抽屉数据。 */
export interface AgentRunDiagnosis {
  run: AgentRunSummary
  diagnosis: RunDiagnosis | null
  incident: AgentEvalIncident | null
  assessments: AgentEvalAssessment[]
  sessionAssessments: AgentEvalAssessment[]
  links: AgentDiagnosisLink[]
  businessSummary: Record<string, unknown>
}
