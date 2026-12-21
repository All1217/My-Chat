import { ragClient } from '@/utils/http'
import type {
  AgentMonitorRun,
  AgentMonitorRunDetail,
  AgentMonitorRunQuery,
  AgentMonitorSummary,
  AgentRunDiagnosis,
  AgentScenarioOption,
} from '@/types/agentMonitor'

/** 通用 Agent 运行监测与诊断接口（只读）。 */
export const agentMonitorApi = {
  /** 场景目录：用于筛选器，失败时由调用方回落静态列表。 */
  scenarios: () => ragClient.get<AgentScenarioOption[]>('/ai/agent/scenarios'),

  /** 全场景汇总（运行口径 + 评估概览）。 */
  summary: (days = 7, scenario?: string) =>
    ragClient.get<AgentMonitorSummary>('/ai/agent/monitor/summary', {
      params: { days, scenario: scenario || undefined },
    }),

  /** 全场景运行明细；支持按根因 / 质量 / 复核过滤。 */
  runs: (query: AgentMonitorRunQuery) =>
    ragClient.get<AgentMonitorRun[]>('/ai/agent/monitor/runs', {
      params: {
        days: query.days,
        scenario: query.scenario || undefined,
        status: query.status || undefined,
        rootCause: query.rootCause || undefined,
        quality: query.quality || undefined,
        review: query.review || undefined,
        limit: query.limit ?? 200,
      },
    }),

  /** 监测域 Run 详情（公开时间线 + 审批，Result 包装）。 */
  detail: (runId: string) =>
    ragClient.get<AgentMonitorRunDetail>(`/ai/agent/monitor/runs/${encodeURIComponent(runId)}`),

  /** Run 诊断（根因 / 解释 / 建议 / attempt 证据 / 事故 / 评估 / 业务关联）。 */
  diagnosis: (runId: string) =>
    ragClient.get<AgentRunDiagnosis>(`/ai/agent/monitor/runs/${encodeURIComponent(runId)}/diagnosis`),
}
