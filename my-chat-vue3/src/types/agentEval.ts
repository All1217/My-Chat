/** Agent 评估闭环接口类型（评估概览 / 定义目录 / 事故台账 / 评估记录 / 人工复核）。 */

/** 质量评估单位：RUN=按 Run，SESSION=按会话（ROLEPLAY 复盘）。 */
export type AgentEvalUnit = 'RUN' | 'SESSION'

/** 评估结论枚举。 */
export type AgentEvalVerdict = 'PASS' | 'WARN' | 'FAIL' | 'SKIPPED' | 'UNKNOWN' | 'INFO'

/** 事故状态机枚举。 */
export type AgentEvalIncidentStatus =
  | 'OPEN'
  | 'TRIAGED'
  | 'REPRODUCED'
  | 'FIXED'
  | 'VERIFIED'
  | 'CLOSED'
  | 'WONTFIX'

/** 人工复核结论枚举。 */
export type AgentEvalReviewVerdict = 'PASS' | 'FAIL' | 'UNSURE'

/** 评估统计窗口。 */
export interface AgentEvalWindow {
  days: number
  from: string
  to: string
  zone: string
}

/** 场景质量卡：按场景契约聚合的质量覆盖。 */
export interface AgentEvalQualityByScenario {
  scenario: string
  unit: AgentEvalUnit | string
  eligible: number
  evaluated: number
  skipped: number
  missing: number
  evalFailed: number
  pass: number
  warn: number
  fail: number
  passRate: number | null
  passRateN: number
  /** 采样策略说明。 */
  sampling: string
  /** 口径备注。 */
  note: string
  /** 未评估 / 跳过原因（如 WEEKLY_CAP / NOT_SAMPLED / SKIPPED_BUDGET）。 */
  skipReasons: string[]
}

/** 按定义聚合的覆盖率。 */
export interface AgentEvalDefinitionQuality {
  definitionId: string
  family: string
  unit: AgentEvalUnit | string
  scenarioScope: string[]
  eligible: number
  evaluated: number
  skipped: number
  missing: number
  evalFailed: number
  pass: number
  warn: number
  fail: number
  passRate: number | null
  passRateN: number
}

/** 质量覆盖汇总。 */
export interface AgentEvalQualitySummary {
  eligible: number
  evaluated: number
  skipped: number
  missing: number
  evalFailed: number
  pass: number
  warn: number
  fail: number
  passRate: number | null
  passRateN: number
  byScenario: AgentEvalQualityByScenario[]
  byDefinition: AgentEvalDefinitionQuality[]
}

/** 根因事故计数。 */
export interface AgentEvalRootCauseCount {
  rootCauseCode: string
  label: string
  count: number
}

/** 事故概览。 */
export interface AgentEvalIncidentSummary {
  open: number
  triaged: number
  reproduced: number
  fixed: number
  verified: number
  closedInWindow: number
  topRootCauses: AgentEvalRootCauseCount[]
}

/** 人工复核概览。 */
export interface AgentEvalReviewSummary {
  pending: number
  oldestPendingHours: number | null
  reviewed: number
  overrideRate: number
}

/** 单 Run 成本。 */
export interface AgentEvalRunCost {
  runId: string
  scenario: string
  tokens: number
}

/** 成本概览：生成 token 与评估 token 分列。 */
export interface AgentEvalCostSummary {
  generationTokens: number
  evalTokens: number
  evalTokenRatio: number
  weeklyEvalTokens: number
  weeklyTokenBudget: number
  weeklyBudgetExceeded: boolean
  topRuns: AgentEvalRunCost[]
}

/** 告警项：BUDGET_EXCEEDED / EVAL_FAILED / INCIDENT_REPEAT / INCIDENT_OPEN_OVER_7D。 */
export interface AgentEvalAlert {
  code: string
  label: string
  severity: string
  message: string
  count: number
}

/** 待办项：按 target 跳转 reviews / incidents / cost。 */
export interface AgentEvalTodo {
  type: string
  label: string
  count: number
  oldestHours: number | null
  target: string
}

/** 评估概览（看板「运行与评估 / 闭环与基线」数据源）；评估关闭/旧后端时为 null。 */
export interface AgentEvalOverview {
  window: AgentEvalWindow
  quality: AgentEvalQualitySummary
  incidents: AgentEvalIncidentSummary
  reviews: AgentEvalReviewSummary
  cost: AgentEvalCostSummary
  alerts: AgentEvalAlert[]
  todo: AgentEvalTodo[]
}

/** 评估定义条目（只读目录）。 */
export interface AgentEvalDefinition {
  id: string
  family: string
  definitionKey: string
  version: string
  scenarioScope: string[]
  metricSchema: Record<string, unknown>[]
  rubric: Record<string, unknown>
  status: string
  active: boolean
  activatedAt?: string | null
}

/** 事故台账条目。 */
export interface AgentEvalIncident {
  id: string
  runId: string
  lastRunId: string
  scenario: string
  failureCode?: string | null
  rootCauseCode: string
  rootCauseTitle: string
  rootCauseDetail?: string | null
  category: string
  severity: string
  explanation: string
  suggestion: string
  fingerprint: string
  occurrenceCount: number
  evidenceStepId?: string | null
  status: AgentEvalIncidentStatus | string
  caseRef?: string | null
  fixNote?: string | null
  verifiedBy?: string | null
  verifiedAt?: string | null
  firstSeenAt?: string | null
  lastSeenAt?: string | null
  closedAt?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 维度证据（评分型维度内嵌）。 */
export interface AgentEvalDimensionEvidence {
  quote?: string
  verified?: boolean
  stepId?: string
  chunkId?: string
  filename?: string
}

/**
 * 评估维度：兼容两种形态。
 * - 确定性：{ key, label, value }，value 为 0/1 或 null；
 * - 评分型：{ key, label, score, max, comment, verified, evidence }。
 */
export interface AgentEvalDimension {
  key?: string
  label?: string
  value?: number | null
  score?: number | null
  max?: number | null
  comment?: string
  verified?: boolean
  evidence?: AgentEvalDimensionEvidence[]
}

/** 评估记录（机评 + 人工复核 + 采样/跳过信息）。 */
export interface AgentEvalAssessment {
  id: string
  definitionId: string
  family: string
  scenario: string
  subjectType: string
  subjectId: string
  runId?: string | null
  businessRef?: string | null
  evalKind: string
  triggerType: string
  evaluatorType: string
  evaluatorModel?: string | null
  rubricVersion?: string | null
  verdict: AgentEvalVerdict | string
  score?: number | null
  normalizedScore?: number | null
  dimensions: AgentEvalDimension[]
  evidence: unknown[]
  flags: string[]
  attributes: Record<string, unknown>
  confidence?: number | null
  manualReviewRequired: boolean
  reviewStatus: string
  humanVerdict?: string | null
  humanScore?: number | null
  humanNote?: string | null
  reviewedBy?: string | null
  reviewedAt?: string | null
  sampleReason?: string | null
  skipReason?: string | null
  incidentId?: string | null
  tokens: number
  elapsedMs?: number | null
  errorMessage?: string | null
  sourceType: string
  sourceId: string
  occurredAt?: string | null
  createdAt?: string | null
  finishedAt?: string | null
}

/** 人工复核提交载荷。 */
export interface AgentEvalReviewPayload {
  verdict: AgentEvalReviewVerdict
  note?: string
  tags?: string[]
}

/** 事故状态流转载荷。 */
export interface AgentEvalTransitionPayload {
  status: AgentEvalIncidentStatus | string
  note?: string
}

/** 事故转回归用例结果。 */
export interface AgentEvalToCaseResult {
  path: string
  caseId: string
  runnable: boolean
  rootCauseCode: string
}

/** 历史事故回填结果。 */
export interface AgentEvalBackfillResult {
  processed: number
}
