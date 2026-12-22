/** 模拟账户。 */
export interface PaperAccount {
  id: string
  name: string
  cash: number
  initialCash: number
  equity?: number | null
  peakEquity?: number | null
  drawdownPct?: number | null
  lossStreak?: number | null
  buyPauseUntil?: string | null
  drawdownRestricted?: boolean | null
  latestSummary?: string | null
}

/** 持仓行。 */
export interface PaperPosition {
  symbol: string
  market: string
  qty: number
  availableQty?: number
  avgCost: number
  marketValue?: number | null
  takeProfitPct?: number | null
  stopLossPct?: number | null
  maxHoldDays?: number | null
  openedAt?: string | null
}

/** 订单行。 */
export interface PaperOrder {
  id: string
  side: 'BUY' | 'SELL' | string
  symbol: string
  market: string
  qty: number
  filledQty?: number | null
  earliestTradeDate?: string | null
  tradeDate?: string | null
  fillPrice?: number | null
  fee?: number | null
  source?: string | null
  decisionId?: string | null
  status: 'PENDING' | 'FILLED' | 'REJECTED' | 'CANCELLED' | string
  rejectReason?: string | null
  createdAt?: string | null
}

/** 市价下单请求。 */
export interface PaperOrderRequest {
  symbol: string
  side: 'BUY' | 'SELL'
  qty: number
}

/** AI 策略。 */
/** 运行时风控（与闸门 / 锁定策略同源）。 */
export interface PaperRiskSettings {
  maxPositions: number
  maxSingleAllocation: number
  riskBudgetPct: number
  riskBudgetTightPct: number
  drawdownRestrictPct: number
  lossStreakLimit: number
  buyPauseDays: number
  reviewConfidenceThreshold: number
  autoExecute: boolean
  cooldownDaysStock: number
  cooldownDaysEtf: number
  stockTakeProfitPct: number
  stockStopLossPct: number
  stockMaxHoldDays: number
  etfTakeProfitPct: number
  etfStopLossPct: number
  etfMaxHoldDays: number
  qdiiTakeProfitPct: number
  qdiiStopLossPct: number
  qdiiMaxHoldDays: number
  updatedAt?: string | null
}

export interface PaperStrategy {
  id: string
  /** 拼接后的完整正文（只读产物）。 */
  content: string
  lockedContent?: string
  customContent?: string
  risk?: PaperRiskSettings
  updatedAt?: string | null
}

/** 工作流蓝图节点。 */
export interface PaperWorkflowNode {
  id: string
  label: string
  type: 'start' | 'process' | 'ai' | 'end' | string
  x: number
  y: number
}

/** 工作流边。 */
export interface PaperWorkflowEdge {
  id: string
  source: string
  target: string
}

/** 最近一轮 domainStep。 */
export interface PaperWorkflowStepStatus {
  step: string
  status?: string | null
  summary?: string | null
  error?: string | null
}

/** 最近一轮 agent 步骤摘要。 */
export interface PaperWorkflowAgentStep {
  index?: number | null
  action?: string | null
  status?: string | null
  observation?: string | null
}

/** 最近一次运行。 */
export interface PaperWorkflowLatestRun {
  runId: string
  status?: string | null
  createdAt?: string | null
  finishedAt?: string | null
  errorMessage?: string | null
  agentRunId?: string | null
  roundOutcome?: string | null
  aiAttempts?: number | null
  failureClass?: string | null
  domainSteps?: PaperWorkflowStepStatus[] | null
  agentSteps?: PaperWorkflowAgentStep[] | null
}

/** 一套工作流图。 */
export interface PaperWorkflowGraph {
  id: string
  title: string
  nodes: PaperWorkflowNode[]
  edges: PaperWorkflowEdge[]
  latest?: PaperWorkflowLatestRun | null
}

/** 工作流总览。 */
export interface PaperWorkflowOverview {
  graphs: PaperWorkflowGraph[]
}

/** 搜集员 / 交易员 / 票仓定时工作流与偏好配置。 */
export interface PaperScheduleSettings {
  researchEnabled: boolean
  researchCron: string
  traderEnabled: boolean
  traderCron: string
  cleanupEnabled: boolean
  cleanupCron: string
  analystEnabled: boolean
  analystCron: string
  /** 价值等级=2 滞留自然日阈值。 */
  warehouseTier2RetainDays: number
  evaluatorEnabled: boolean
  evaluatorCron: string
  /** 评估结果收件人。 */
  evaluatorEmail: string
  /** 是否启用自选股低点分析定时。 */
  analysisEnabled: boolean
  analysisCron: string
  /** 低点分析触发层数 2–4，默认 3。 */
  analysisMinScore: number
  /** 是否发送 2/4 观察摘要邮件。 */
  analysisWatchEmailEnabled: boolean
  zoneId: string
  /** 是否纳入自选：是则自选优先，否则交易员看不到自选。 */
  includeWatchlist: boolean
  /** 是否启用工具检索（Exa/Bocha/Tavily），默认关。 */
  researchToolSearchEnabled: boolean
  updatedAt?: string | null
}

/** 测试发信结果：SENT / SKIPPED / FAILED。 */
export interface PaperMailTestResult {
  status: string
  message: string
}

/** 票仓清理 / 分析员轮次。 */
export interface PaperWarehouseRun {
  id: string
  jobId?: string | null
  status: string
  screenedCount?: number | null
  adjustedCount?: number | null
  statsJson?: string | null
  frameworkTrace?: string | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
}

/** 交易评估员轮次。 */
export interface PaperEvaluatorRun {
  id: string
  jobId?: string | null
  status: string
  triggerType?: string | null
  stageSummaryId?: string | null
  emailStatus?: string | null
  statsJson?: string | null
  frameworkTrace?: string | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
}

/** AI 轮次提交结果。 */
export interface PaperAiSubmit {
  runId: string
  jobId: string
  status: string
}

/** AI 决策。 */
export interface PaperAiDecision {
  id: string
  runId: string
  action: string
  symbol?: string | null
  name?: string | null
  qty?: number | null
  refPrice?: number | null
  takeProfitPct?: number | null
  stopLossPct?: number | null
  maxHoldDays?: number | null
  cooldownDays?: number | null
  confidence?: number | null
  rationale?: string | null
  risks?: string[] | null
  needsHumanReview?: boolean | null
  execStatus: string
  source?: string | null
  skipReason?: string | null
  orderId?: string | null
  createdAt?: string | null
}

/** AI 轮次。 */
export interface PaperAiRun {
  id: string
  jobId?: string | null
  status: string
  contextJson?: string | null
  rawResponse?: string | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
  decisions?: PaperAiDecision[] | null
}

/** 交易轮监测汇总。 */
export interface PaperMonitorSummary {
  windowDays: number
  generatedAt: string
  totals: {
    runs: number
    terminal: number
    succeeded: number
    failed: number
    idle: number
    retried: number
    contractPassed: number
    contractViolated: number
    contractUnknown: number
    decisions: number
    orders: number
  }
  rates: {
    success: number | null
    idle: number | null
    retry: number | null
    contractPass: number | null
  }
  trend: Array<{
    date: string
    succeeded: number
    idle: number
    failed: number
    retried: number
  }>
  failures: Array<{ failureClass: string; count: number; unknown: boolean }>
  decisionSources: Array<{ source: string; count: number }>
}

/** 交易轮监测行。 */
export interface PaperMonitorRun {
  id: string
  createdAt?: string | null
  finishedAt?: string | null
  status: string
  roundOutcome?: string | null
  aiAttempts?: number | null
  contract?: string | null
  failureClass?: string | null
  emptyWithCandidates: boolean
  decisionCount: number
  orderCount: number
  totalTokens?: number | null
  agentRunId?: string | null
  durationMs?: number | null
  errorMessage?: string | null
}

/** 交易轮监测详情。 */
export interface PaperMonitorDetail {
  run: PaperMonitorRun
  domainSteps: Array<{ step: string; status?: string | null; summary?: string | null; error?: string | null }>
  decisions: PaperAiDecision[]
  rawResponse?: string | null
  contextJson?: string | null
  errorMessage?: string | null
}

/** 数据源配置。 */
export interface PaperDataSourceItem {
  sourceKey: string
  label: string
  kind: 'QUOTE' | 'ETF_PREMIUM' | string
  description: string
  enabled: boolean
  sortOrder: number
  builtIn: boolean
}

/** 数据源保存项。 */
export interface PaperDataSourceUpdate {
  sourceKey: string
  enabled: boolean
  sortOrder: number
}

/** 数据源测试结果。 */
export interface PaperDataSourceTestResult {
  sourceKey: string
  ok: boolean
  latencyMs: number
  message: string
  testedAt: string
}

/** 已留下的研究卡片（持仓页）。 */
export interface PaperResearchNote {
  symbol: string
  name?: string | null
  story?: string | null
  risks?: string | null
  sourceTitles?: string | null
  fitScore?: number | null
  evidenceScore?: number | null
  signalTags?: string | null
  sourceTier?: string | null
  /** 0已持仓 1应该买入 2继续观察 3移出票仓。 */
  valueTier?: number | null
  updatedAt?: string | null
}

/** 管理端研究卡片。 */
export interface PaperResearchNoteAdmin {
  symbol: string
  name?: string | null
  quoteSummary?: string | null
  story?: string | null
  risks?: string | null
  kept?: boolean | null
  /** 是否自选。 */
  watchlist?: boolean | null
  rejectReason?: string | null
  sourcesJson?: string | null
  fitScore?: number | null
  evidenceScore?: number | null
  signalTags?: string | null
  sourceTier?: string | null
  /** 0已持仓 1应该买入 2继续观察 3移出票仓。 */
  valueTier?: number | null
  runId?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

/** 历史表 SQL 导出。 */
export interface PaperSqlExport {
  tableName: string
  filename: string
  content: string
}

/** 搜集轮次。 */
export interface PaperResearchRun {
  id: string
  jobId?: string | null
  status: string
  errorMessage?: string | null
  screenedCount?: number | null
  keptCount?: number | null
  frameworkTrace?: string | null
  createdAt?: string | null
  finishedAt?: string | null
}

/** 看板横轴档位。 */
export type PaperQuoteRange = '1M' | '3M' | '1Y' | '3Y' | '5Y' | 'ALL'

/** 看板 K 线点。 */
export interface PaperKlinePoint {
  date: string
  open?: number | null
  close?: number | null
  high?: number | null
  low?: number | null
  volume?: number | null
  amount?: number | null
  turnoverRate?: number | null
}

/** 看板行情。 */
export interface PaperQuote {
  symbol: string
  market?: string | null
  name?: string | null
  rangeKey?: string | null
  lastPrice?: number | null
  changePct?: number | null
  high?: number | null
  low?: number | null
  volume?: number | null
  amount?: number | null
  turnoverRate?: number | null
  history?: PaperKlinePoint[] | null
}

/** 本地爬虫 MCP 连通探测。 */
export interface PaperCrawlerProbe {
  ok: boolean
  status: 'DISABLED' | 'NO_CLIENT' | 'ERROR' | 'OK' | string
  message: string
  detail?: string | null
}

/** 阶段总结。 */
export interface PaperStageSummary {
  id: string
  stageNo: number
  startedAt?: string | null
  endedAt?: string | null
  startCash: number
  endEquity: number
  tradeCount: number
  winRate?: number | null
  payoffRatio?: number | null
  maxDrawdown?: number | null
  avgHoldDays?: number | null
  totalFee: number
  twr?: number | null
  benchmarkSymbol?: string | null
  benchmarkReturn?: number | null
  excessReturn?: number | null
  sharpe?: number | null
  volatility?: number | null
  turnoverRate?: number | null
  costRatio?: number | null
  totalTradedNotional?: number | null
  snapshotCount?: number | null
  sampleCutoffDate?: string | null
  inSampleTwr?: number | null
  inSampleBenchmarkReturn?: number | null
  inSampleExcessReturn?: number | null
  inSampleSharpe?: number | null
  inSampleMaxDrawdown?: number | null
  outSampleTwr?: number | null
  outSampleBenchmarkReturn?: number | null
  outSampleExcessReturn?: number | null
  outSampleSharpe?: number | null
  outSampleMaxDrawdown?: number | null
  lossSources?: string | null
  summaryText: string
  createdAt?: string | null
}

/** 股市分析自选股。 */
export interface PaperWatchlistItem {
  symbol: string
  name: string
  createdAt?: string | null
}

/** 低点判定中的单层指标。 */
export interface PaperDipLayer {
  code: string
  label: string
  passed: boolean
  value?: number | null
  unit?: string | null
  threshold?: string | null
  description?: string | null
}

/** 单只自选股的低点信号。 */
export interface PaperWatchlistSignal {
  symbol: string
  name: string
  tradeDate?: string | null
  closePrice?: number | null
  score: number
  triggered: boolean
  /** 2/4 观察名单（未达到触发层数）。 */
  watch?: boolean | null
  dataOk: boolean
  dataNote?: string | null
  emailStatus?: string | null
  layers: PaperDipLayer[]
}

/** 自选股低点分析轮次。 */
export interface PaperWatchlistAnalysisRun {
  id: string
  jobId?: string | null
  status: string
  triggerType?: string | null
  tradeDate?: string | null
  analyzedCount?: number | null
  triggeredCount?: number | null
  watchCount?: number | null
  emailStatus?: string | null
  statsJson?: string | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
}

/** 最近的股市分析结果。 */
export interface PaperWatchlistLatest {
  watchlist: PaperWatchlistItem[]
  signals: PaperWatchlistSignal[]
  latestRun?: PaperWatchlistAnalysisRun | null
}

/** 逐笔成交。 */
export interface PaperTradeFill {
  id: string
  orderId: string
  side: string
  symbol: string
  market: string
  tradeDate?: string | null
  qty: number
  openPrice?: number | null
  fillPrice?: number | null
  slippageBps?: number | null
  commission?: number | null
  stampDuty?: number | null
  transferFee?: number | null
  totalFee?: number | null
  realizedPnl?: number | null
  createdAt?: string | null
}

/** 资金流水。 */
export interface PaperCashLedger {
  id: string
  bizType: string
  amount: number
  balanceAfter: number
  refType?: string | null
  refId?: string | null
  symbol?: string | null
  memo?: string | null
  createdAt?: string | null
}

/** 公司行为事件。 */
export interface PaperCorporateAction {
  id: string
  symbol: string
  market: string
  exDate: string
  type: string
  cashPerShare?: number | null
  taxRate?: number | null
  sharesPerShare?: number | null
  splitRatio?: number | null
  rightsRatio?: number | null
  subscriptionPrice?: number | null
  note?: string | null
  applied?: boolean
  createdAt?: string | null
}

/** 新增公司行为请求。 */
export interface PaperCorporateActionRequest {
  symbol: string
  exDate: string
  type: string
  cashPerShare?: number | null
  taxRate?: number | null
  sharesPerShare?: number | null
  splitRatio?: number | null
  rightsRatio?: number | null
  subscriptionPrice?: number | null
  note?: string | null
}

/** 业绩指标块。 */
export interface PerformanceMetrics {
  twr?: number | null
  benchmarkReturn?: number | null
  excessReturn?: number | null
  sharpe?: number | null
  volatility?: number | null
  maxDrawdown?: number | null
  turnoverRate?: number | null
  costRatio?: number | null
  totalFee?: number | null
  totalTradedNotional?: number | null
  snapshotCount?: number | null
}

/** 净值曲线点。 */
export interface PaperPerformancePoint {
  date: string
  cash?: number | null
  marketValue?: number | null
  equity?: number | null
  benchmarkClose?: number | null
  equityIndex?: number | null
  benchmarkIndex?: number | null
  drawdown?: number | null
  inSample?: boolean
}

/** 当前阶段业绩报告。 */
export interface PaperPerformanceReport {
  startedAt?: string | null
  startCash?: number | null
  endEquity?: number | null
  lastSnapshotDate?: string | null
  snapshotCount?: number | null
  benchmarkSymbol?: string | null
  sampleCutoffDate?: string | null
  riskFreeRate?: number | null
  metrics?: PerformanceMetrics | null
  inSample?: PerformanceMetrics | null
  outSample?: PerformanceMetrics | null
  series: PaperPerformancePoint[]
  generatedAt?: string | null
}

/** 每日净值快照。 */
export interface PaperEquitySnapshot {
  id: string
  snapshotDate: string
  stageStartedAt?: string | null
  cash: number
  marketValue: number
  equity: number
  benchmarkSymbol?: string | null
  benchmarkClose?: number | null
  updatedAt?: string | null
}

/** 业绩设置。 */
export interface PaperPerformanceSettings {
  benchmarkSymbol: string
  sampleCutoffDate?: string | null
  riskFreeRate: number
  updatedAt?: string | null
}

export interface PaperPerformanceSettingsRequest {
  benchmarkSymbol: string
  sampleCutoffDate?: string | null
  riskFreeRate: number
}

/** 回放参数。 */
export interface PaperReplayParams {
  shortMa: number
  longMa: number
  maxPositions: number
  positionPct: number
  takeProfitPct: number
  stopLossPct: number
  maxHoldBars: number
  cooldownBars: number
}

/** 回放参数组请求。 */
export interface PaperReplayVariantRequest {
  label: string
  shortMa?: number
  longMa?: number
  maxPositions?: number
  positionPct?: number
  takeProfitPct?: number
  stopLossPct?: number
  maxHoldBars?: number
  cooldownBars?: number
}

/** 回放提交请求。 */
export interface PaperReplayRequest {
  name?: string
  symbols: string[]
  startDate: string
  endDate: string
  initialCash?: number
  variants: PaperReplayVariantRequest[]
}

/** 回放参数组摘要。 */
export interface PaperReplayVariant {
  id: string
  label: string
  params: PaperReplayParams
  finalEquity?: number | null
  metrics?: PerformanceMetrics | null
  roundTripCount?: number | null
  winRate?: number | null
  payoffRatio?: number | null
  avgHoldDays?: number | null
  inSample?: PerformanceMetrics | null
  outSample?: PerformanceMetrics | null
}

/** 回放运行。 */
export interface PaperReplayRun {
  id: string
  name?: string | null
  status: string
  symbols: string[]
  benchmarkSymbol?: string | null
  startDate?: string | null
  endDate?: string | null
  initialCash?: number | null
  sampleCutoffDate?: string | null
  jobId?: string | null
  errorMessage?: string | null
  createdAt?: string | null
  finishedAt?: string | null
  variants: PaperReplayVariant[]
}

/** 回放成交。 */
export interface PaperReplayFill {
  id: string
  tradeDate: string
  side: string
  symbol: string
  qty: number
  openPrice?: number | null
  fillPrice?: number | null
  commission?: number | null
  stampDuty?: number | null
  transferFee?: number | null
  totalFee?: number | null
  realizedPnl?: number | null
  exitReason?: string | null
}

/** 回放参数组详情。 */
export interface PaperReplayVariantDetail {
  variant: PaperReplayVariant
  series: PaperPerformancePoint[]
  fills: PaperReplayFill[]
}
