import { ragClient } from '@/utils/http'
import type { AsyncJob, AsyncJobHistoryPage, TextExportFile } from '@/types/jobs'

export interface JobHistoryQuery {
  page?: number
  size?: number
  status?: string
  jobType?: string
  keyword?: string
}

export const jobsApi = {
  /** 未完成任务，刷新后补洞 */
  listActive: () => ragClient.get<AsyncJob[]>('/ai/jobs/active'),

  /** 最近任务（含已完成/失败），供全局任务面板展示历史 */
  listRecent: (limit = 20) =>
    ragClient.get<AsyncJob[]>('/ai/jobs/recent', { params: { limit } }),

  /** 终态后台任务历史分页（SUCCEEDED / FAILED）。 */
  history: (query: JobHistoryQuery = {}) =>
    ragClient.get<AsyncJobHistoryPage>('/ai/jobs/history', { params: query as Record<string, unknown> }),

  /** 导出匹配当前筛选条件的全部历史任务日志（csv / txt）。 */
  exportHistory: (query: JobHistoryQuery & { format: 'csv' | 'txt' }) =>
    ragClient.get<TextExportFile>('/ai/jobs/history/export', {
      params: { ...query } as unknown as Record<string, unknown>,
    }),

  /**
   * 任务状态流。不要走 axios：拦截器会当 Result 解包，且 25s 超时。
   */
  openJobStream: () => new EventSource('/rag/ai/jobs/events'),
}
