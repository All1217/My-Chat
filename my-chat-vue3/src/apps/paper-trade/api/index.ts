import { ragClient } from '@/utils/http'
import type {
  PaperAccount,
  PaperAiDecision,
  PaperAiRun,
  PaperAiSubmit,
  PaperCrawlerProbe,
  PaperOrder,
  PaperOrderRequest,
  PaperPosition,
  PaperQuote,
  PaperQuoteRange,
  PaperResearchNote,
  PaperResearchNoteAdmin,
  PaperResearchRun,
  PaperScheduleSettings,
  PaperHistoryExport,
  PaperStageSummary,
  PaperRiskSettings,
  PaperStrategy,
  PaperEvaluatorRun,
  PaperMailTestResult,
  PaperWarehouseRun,
  PaperMonitorSummary,
  PaperMonitorRun,
  PaperMonitorDetail,
  PaperDataSourceItem,
  PaperDataSourceUpdate,
  PaperDataSourceTestResult,
  PaperWatchlistAnalysisRun,
  PaperWatchlistItem,
  PaperWatchlistLatest,
  PaperCorporateAction,
  PaperCorporateActionRequest,
  PaperCashLedger,
  PaperTradeFill,
  PaperEquitySnapshot,
  PaperPerformanceReport,
  PaperPerformanceSettings,
  PaperPerformanceSettingsRequest,
  PaperReplayRequest,
  PaperReplayRun,
  PaperReplayVariantDetail,
} from '@/apps/paper-trade/types'

/** 模拟炒股 API：全部走 /ai/apps/paper-trade。 */
export const paperTradeApi = {
  /** 看板行情；可传 AbortSignal 取消慢请求。 */
  quote: (symbol: string, range: PaperQuoteRange | string = '1M', signal?: AbortSignal) =>
    ragClient.get<PaperQuote>('/ai/apps/paper-trade/quote', {
      params: { symbol, range },
      timeout: 90_000,
      signal,
      silent: true,
    }),

  account: () => ragClient.get<PaperAccount>('/ai/apps/paper-trade/account'),

  positions: () => ragClient.get<PaperPosition[]>('/ai/apps/paper-trade/positions'),

  orders: () => ragClient.get<PaperOrder[]>('/ai/apps/paper-trade/orders'),

  placeOrder: (payload: PaperOrderRequest) =>
    ragClient.post<PaperOrder>('/ai/apps/paper-trade/orders', payload),

  /** 取消待成交订单。 */
  cancelOrder: (id: string) =>
    ragClient.post<PaperOrder>(`/ai/apps/paper-trade/orders/${id}/cancel`),

  /** 手动触发挂单结算。 */
  settleOrders: () =>
    ragClient.post<{ processed: number; filled: number; rejected: number; pending: number; eventsApplied: number }>(
      '/ai/apps/paper-trade/orders/settle',
    ),

  /** 成交流水。 */
  fills: (limit = 50) =>
    ragClient.get<PaperTradeFill[]>('/ai/apps/paper-trade/fills', { params: { limit } }),

  /** 资金流水。 */
  cashLedger: (limit = 50) =>
    ragClient.get<PaperCashLedger[]>('/ai/apps/paper-trade/cash-ledger', { params: { limit } }),

  /** 公司行为列表。 */
  corporateActions: () =>
    ragClient.get<PaperCorporateAction[]>('/ai/apps/paper-trade/corporate-actions'),

  /** 新增公司行为。 */
  addCorporateAction: (body: PaperCorporateActionRequest) =>
    ragClient.post<PaperCorporateAction>('/ai/apps/paper-trade/corporate-actions', body),

  /** 删除未应用公司行为。 */
  deleteCorporateAction: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/corporate-actions/${id}`),

  /** 当前阶段业绩报告。 */
  performance: () =>
    ragClient.get<PaperPerformanceReport>('/ai/apps/paper-trade/performance'),

  /** 刷新最新已完成交易日净值快照。 */
  refreshPerformanceSnapshot: () =>
    ragClient.post<PaperEquitySnapshot>('/ai/apps/paper-trade/performance/snapshot'),

  /** 读取业绩设置。 */
  getPerformanceSettings: () =>
    ragClient.get<PaperPerformanceSettings>('/ai/apps/paper-trade/performance/settings'),

  /** 保存业绩设置。 */
  savePerformanceSettings: (body: PaperPerformanceSettingsRequest) =>
    ragClient.put<PaperPerformanceSettings>('/ai/apps/paper-trade/performance/settings', body),

  /** 历史回放：提交一轮。 */
  createReplay: (body: PaperReplayRequest) =>
    ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/replays', body),

  /** 历史回放：运行列表。 */
  replays: (limit = 20) =>
    ragClient.get<PaperReplayRun[]>('/ai/apps/paper-trade/replays', { params: { limit } }),

  /** 历史回放：运行详情。 */
  replayDetail: (id: string) =>
    ragClient.get<PaperReplayRun>(`/ai/apps/paper-trade/replays/${id}`),

  /** 历史回放：参数组曲线与成交。 */
  replayVariant: (id: string, variantId: string) =>
    ragClient.get<PaperReplayVariantDetail>(
      `/ai/apps/paper-trade/replays/${id}/variants/${variantId}`,
    ),

  /** 历史回放：删除运行。 */
  deleteReplay: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/replays/${id}`),

  reset: () => ragClient.post<PaperAccount>('/ai/apps/paper-trade/account/reset'),

  wipe: () => ragClient.post<PaperAccount>('/ai/apps/paper-trade/account/wipe'),

  updateInitialCash: (initialCash: number) =>
    ragClient.put<PaperAccount>('/ai/apps/paper-trade/account/initial-cash', { initialCash }),

  getStrategy: () => ragClient.get<PaperStrategy>('/ai/apps/paper-trade/strategy'),

  saveStrategy: (body: { customContent: string; risk: Partial<PaperRiskSettings> }) =>
    ragClient.put<PaperStrategy>('/ai/apps/paper-trade/strategy', body),

  getSchedule: () => ragClient.get<PaperScheduleSettings>('/ai/apps/paper-trade/schedule'),

  saveSchedule: (body: Partial<PaperScheduleSettings>) =>
    ragClient.put<PaperScheduleSettings>('/ai/apps/paper-trade/schedule', body),

  /** 股市分析：自选股列表。 */
  watchlist: () => ragClient.get<PaperWatchlistItem[]>('/ai/apps/paper-trade/watchlist'),

  /** 股市分析：新增自选股。 */
  addWatchlist: (symbol: string) =>
    ragClient.post<PaperWatchlistItem[]>('/ai/apps/paper-trade/watchlist', { symbol }),

  /** 股市分析：删除自选股。 */
  removeWatchlist: (symbol: string) =>
    ragClient.delete<PaperWatchlistItem[]>(
      `/ai/apps/paper-trade/watchlist/${encodeURIComponent(symbol)}`,
    ),

  /** 股市分析：最近一次低点分析结果。 */
  dipLatest: () =>
    ragClient.get<PaperWatchlistLatest>('/ai/apps/paper-trade/watchlist/analysis/latest'),

  /** 股市分析：手动执行一次低点分析。 */
  dipRun: () => ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/watchlist/analysis/run'),

  /** 股市分析：查询分析轮次状态。 */
  dipRunDetail: (id: string) =>
    ragClient.get<PaperWatchlistAnalysisRun>(
      `/ai/apps/paper-trade/watchlist/analysis/runs/${id}`,
    ),

  /** 向当前输入的收件人发测试信。 */
  testMail: (to: string) =>
    ragClient.post<PaperMailTestResult>('/ai/apps/paper-trade/schedule/test-mail', { to }),

  /** 只读工作流蓝图 + 最近运行高亮。 */

  aiRun: () => ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/ai/run'),

  aiRuns: (limit = 20) =>
    ragClient.get<PaperAiRun[]>('/ai/apps/paper-trade/ai/runs', { params: { limit } }),

  aiRunDetail: (id: string) => ragClient.get<PaperAiRun>(`/ai/apps/paper-trade/ai/runs/${id}`),

  /** 交易轮监测汇总。 */
  monitorSummary: (days = 7) =>
    ragClient.get<PaperMonitorSummary>('/ai/apps/paper-trade/monitor/summary', {
      params: { days },
    }),

  /** 交易轮监测明细。 */
  monitorRuns: (days = 7) =>
    ragClient.get<PaperMonitorRun[]>('/ai/apps/paper-trade/monitor/runs', {
      params: { days },
    }),

  /** 单轮监测详情。 */
  monitorRunDetail: (id: string) =>
    ragClient.get<PaperMonitorDetail>(`/ai/apps/paper-trade/monitor/runs/${id}`),

  /** 数据源配置。 */
  dataSources: () =>
    ragClient.get<PaperDataSourceItem[]>('/ai/apps/paper-trade/data-sources'),

  /** 保存数据源配置。 */
  saveDataSources: (sources: PaperDataSourceUpdate[]) =>
    ragClient.put<PaperDataSourceItem[]>('/ai/apps/paper-trade/data-sources', { sources }),

  /** 测试单个数据源。 */
  testDataSource: (sourceKey: string) =>
    ragClient.post<PaperDataSourceTestResult>(
      `/ai/apps/paper-trade/data-sources/${sourceKey}/test`,
    ),

  decisions: (limit = 30) =>
    ragClient.get<PaperAiDecision[]>('/ai/apps/paper-trade/ai/decisions', { params: { limit } }),

  confirmDecision: (id: string) =>
    ragClient.post<PaperAiDecision>(`/ai/apps/paper-trade/ai/decisions/${id}/confirm`),

  dismissDecision: (id: string) =>
    ragClient.post<PaperAiDecision>(`/ai/apps/paper-trade/ai/decisions/${id}/dismiss`),

  researchNotes: (limit = 40) =>
    ragClient.get<PaperResearchNote[]>('/ai/apps/paper-trade/research/notes', { params: { limit } }),

  researchRun: () => ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/research/run'),

  researchRunDetail: (id: string) =>
    ragClient.get<PaperResearchRun>(`/ai/apps/paper-trade/research/runs/${id}`),

  /** 探测本地爬虫 MCP（先查启用开关，再 list_adapters）。 */
  crawlerProbe: () => ragClient.post<PaperCrawlerProbe>('/ai/apps/paper-trade/crawler/probe'),

  warehouseCleanupRun: () =>
    ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/warehouse/cleanup/run'),

  warehouseCleanupRunDetail: (id: string) =>
    ragClient.get<PaperWarehouseRun>(`/ai/apps/paper-trade/warehouse/cleanup/runs/${id}`),

  warehouseAnalystRun: () =>
    ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/warehouse/analyst/run'),

  warehouseAnalystRunDetail: (id: string) =>
    ragClient.get<PaperWarehouseRun>(`/ai/apps/paper-trade/warehouse/analyst/runs/${id}`),

  evaluatorRun: () =>
    ragClient.post<PaperAiSubmit>('/ai/apps/paper-trade/evaluator/run'),

  evaluatorRunDetail: (id: string) =>
    ragClient.get<PaperEvaluatorRun>(`/ai/apps/paper-trade/evaluator/runs/${id}`),

  // —— 管理端历史 ——

  adminStageSummaries: (limit = 50) =>
    ragClient.get<PaperStageSummary[]>('/ai/apps/paper-trade/admin/stage-summaries', {
      params: { limit },
    }),

  adminStageSummary: (id: string) =>
    ragClient.get<PaperStageSummary>(`/ai/apps/paper-trade/admin/stage-summaries/${id}`),

  adminCreateStageSummary: (body: Partial<PaperStageSummary>) =>
    ragClient.post<PaperStageSummary>('/ai/apps/paper-trade/admin/stage-summaries', body),

  adminUpdateStageSummary: (id: string, body: Partial<PaperStageSummary>) =>
    ragClient.put<PaperStageSummary>(`/ai/apps/paper-trade/admin/stage-summaries/${id}`, body),

  adminDeleteStageSummary: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/admin/stage-summaries/${id}`),

  adminDecisions: (limit = 50) =>
    ragClient.get<PaperAiDecision[]>('/ai/apps/paper-trade/admin/decisions', { params: { limit } }),

  adminDecision: (id: string) =>
    ragClient.get<PaperAiDecision>(`/ai/apps/paper-trade/admin/decisions/${id}`),

  adminUpdateDecision: (id: string, body: Partial<PaperAiDecision>) =>
    ragClient.put<PaperAiDecision>(`/ai/apps/paper-trade/admin/decisions/${id}`, body),

  adminDeleteDecision: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/admin/decisions/${id}`),

  adminDeleteAiRun: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/admin/ai-runs/${id}`),

  adminResearchRuns: (limit = 50) =>
    ragClient.get<PaperResearchRun[]>('/ai/apps/paper-trade/admin/research-runs', {
      params: { limit },
    }),

  adminResearchRun: (id: string) =>
    ragClient.get<PaperResearchRun>(`/ai/apps/paper-trade/admin/research-runs/${id}`),

  adminDeleteResearchRun: (id: string) =>
    ragClient.delete<void>(`/ai/apps/paper-trade/admin/research-runs/${id}`),

  adminResearchNotes: (limit = 50) =>
    ragClient.get<PaperResearchNoteAdmin[]>('/ai/apps/paper-trade/admin/research-notes', {
      params: { limit },
    }),

  adminResearchNote: (symbol: string) =>
    ragClient.get<PaperResearchNoteAdmin>(
      `/ai/apps/paper-trade/admin/research-notes/${encodeURIComponent(symbol)}`,
    ),

  adminCreateResearchNote: (body: Partial<PaperResearchNoteAdmin>) =>
    ragClient.post<PaperResearchNoteAdmin>('/ai/apps/paper-trade/admin/research-notes', body),

  adminUpdateResearchNote: (symbol: string, body: Partial<PaperResearchNoteAdmin>) =>
    ragClient.put<PaperResearchNoteAdmin>(
      `/ai/apps/paper-trade/admin/research-notes/${encodeURIComponent(symbol)}`,
      body,
    ),

  adminDeleteResearchNote: (symbol: string) =>
    ragClient.delete<void>(
      `/ai/apps/paper-trade/admin/research-notes/${encodeURIComponent(symbol)}`,
    ),

  /** 对已有研究卡片补一轮搜集员资料。 */
  adminRefreshResearchNote: (symbol: string) =>
    ragClient.post<PaperAiSubmit>(
      `/ai/apps/paper-trade/admin/research-notes/${encodeURIComponent(symbol)}/refresh`,
    ),

  /** 可导出表白名单。 */
  adminExportTables: () =>
    ragClient.get<Record<string, string>>('/ai/apps/paper-trade/admin/export-tables'),

  /** 导出单张历史表（sql / csv / txt，全表全量）。 */
  adminExportTable: (table: string, format: 'sql' | 'csv' | 'txt' = 'sql') =>
    ragClient.get<PaperHistoryExport>(
      `/ai/apps/paper-trade/admin/export/${encodeURIComponent(table)}`,
      { params: { format } },
    ),

  /** 总导出全部白名单历史表（含空表；csv 返回 ZIP base64）。 */
  adminExportAll: (format: 'sql' | 'csv' | 'txt' = 'csv') =>
    ragClient.get<PaperHistoryExport>('/ai/apps/paper-trade/admin/export-all', {
      params: { format },
    }),
}
