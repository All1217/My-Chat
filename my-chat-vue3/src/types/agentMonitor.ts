/** 通用 Agent 运行监测接口类型。 */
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

/** 运行总数与状态分布。 */
export interface AgentMonitorTotals {
  runs: number
  succeeded: number
  failed: number
  paused: number
  waitingApproval: number
  pendingApprovals: number
}

/** 汇总指标；无样本时率为 null。 */
export interface AgentMonitorMetrics {
  successRate: number | null
  avgDurationMs: number | null
  totalTokens: number
  avgTokens: number | null
  steps: number
  tools: number
}

/** 每日趋势点。 */
export interface AgentMonitorTrendPoint {
  date: string
  succeeded: number
  failed: number
  paused: number
}

/** 场景对比。 */
export interface AgentMonitorScenario {
  scenario: string
  runs: number
  successRate: number | null
  avgDurationMs: number | null
  tokens: number
}

/** 失败原因。 */
export interface AgentMonitorFailure {
  /** 失败码；历史 Run 为 HISTORICAL。 */
  code?: string
  reason: string
  count: number
}

/** 通用运行汇总。 */
export interface AgentMonitorSummary {
  windowDays: number
  scenario?: string | null
  generatedAt: string
  totals: AgentMonitorTotals
  metrics: AgentMonitorMetrics
  trend: AgentMonitorTrendPoint[]
  scenarios: AgentMonitorScenario[]
  failures: AgentMonitorFailure[]
}

/** 通用运行明细。 */
export interface AgentMonitorRun {
  id: string
  scenario: string
  status: string
  failureCode?: string | null
  degraded?: boolean
  createdAt?: string | null
  completedAt?: string | null
  durationMs?: number | null
  totalTokens?: number | null
  stepCount: number
  toolCount: number
  pendingApprovals: number
  errorMessage?: string | null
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

/** 通用 Run 详情。 */
export interface AgentMonitorRunDetail {
  run: {
    id: string
    scenario: string
    status: string
    failureCode?: string | null
    degraded?: boolean
    businessRef?: string | null
    currentStep?: number | null
    totalTokens?: number | null
    createdAt?: string | null
    updatedAt?: string | null
    completedAt?: string | null
    errorMessage?: string | null
  }
  timeline: AgentMonitorTimelineEvent[]
  approvals: AgentMonitorApproval[]
}
