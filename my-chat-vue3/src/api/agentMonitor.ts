import { ragClient } from '@/utils/http'
import type {
  AgentMonitorRun,
  AgentMonitorRunDetail,
  AgentMonitorSummary,
  AgentScenarioOption,
} from '@/types/agentMonitor'

/** 通用 Agent 运行监测接口。 */
export const agentMonitorApi = {
  /** 场景目录：用于筛选器，失败时由调用方回落静态列表。 */
  scenarios: () => ragClient.get<AgentScenarioOption[]>('/ai/agent/scenarios'),

  /** 全场景汇总。 */
  summary: (days = 7, scenario?: string) =>
    ragClient.get<AgentMonitorSummary>('/ai/agent/monitor/summary', {
      params: { days, scenario: scenario || undefined },
    }),

  /** 全场景运行明细。 */
  runs: (days = 7, scenario?: string, status?: string, limit = 200) =>
    ragClient.get<AgentMonitorRun[]>('/ai/agent/monitor/runs', {
      params: {
        days,
        scenario: scenario || undefined,
        status: status || undefined,
        limit,
      },
    }),

  /** 监测域 Run 详情（Result 包装，避免直接消费裸 AgentRunDetail）。 */
  detail: (runId: string) =>
    ragClient.get<AgentMonitorRunDetail>(`/ai/agent/monitor/runs/${runId}`),
}
