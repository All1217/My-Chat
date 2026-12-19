import { ragClient } from '@/utils/http'
import type { AsyncJob } from '@/types/jobs'

export const jobsApi = {
  /** 未完成任务，刷新后补洞 */
  listActive: () => ragClient.get<AsyncJob[]>('/ai/jobs/active'),

  /** 最近任务（含已完成/失败），供全局任务面板展示历史 */
  listRecent: (limit = 20) =>
    ragClient.get<AsyncJob[]>('/ai/jobs/recent', { params: { limit } }),

  /**
   * 任务状态流。不要走 axios：拦截器会当 Result 解包，且 25s 超时。
   */
  openJobStream: () => new EventSource('/rag/ai/jobs/events'),
}
