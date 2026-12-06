import { ragClient } from '@/utils/http'
import type {
  AgentMonitorRun,
  AgentMonitorRunDetail,
  AgentMonitorSummary,
} from '@/types/agentMonitor'

/** 通用 Agent 运行监测接口。 */
export const agentMonitorApi = {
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

  /** 复用通用 Agent Run 详情。 */
  detail: (runId: string) =>
    ragClient.get<AgentMonitorRunDetail>(`/ai/agent/runs/${runId}`),
}
