import { ragClient } from '@/utils/http'
import type {
  AgentEvalAssessment,
  AgentEvalBackfillResult,
  AgentEvalDefinition,
  AgentEvalIncident,
  AgentEvalReviewPayload,
  AgentEvalToCaseResult,
  AgentEvalTransitionPayload,
} from '@/types/agentEval'

/** 评估闭环接口：定义目录 / 事故台账 / 状态流转 / 转回归用例 / 人工复核。 */
export const agentEvalApi = {
  /** 评估定义目录（只读）。 */
  definitions: () => ragClient.get<AgentEvalDefinition[]>('/ai/agent/eval/definitions'),

  /** 事故台账；按最近出现倒序。 */
  incidents: (query?: { status?: string; scenario?: string; limit?: number }) =>
    ragClient.get<AgentEvalIncident[]>('/ai/agent/eval/incidents', {
      params: {
        status: query?.status || undefined,
        scenario: query?.scenario || undefined,
        limit: query?.limit ?? 100,
      },
    }),

  /** 历史失败回填事故（幂等）；days=0 使用后端默认窗口。 */
  backfill: (days = 7) =>
    ragClient.post<AgentEvalBackfillResult>('/ai/agent/eval/incidents/backfill', undefined, {
      params: { days },
    }),

  /** 事故状态流转。 */
  transition: (id: string, payload: AgentEvalTransitionPayload) =>
    ragClient.post<AgentEvalIncident>(`/ai/agent/eval/incidents/${encodeURIComponent(id)}/status`, payload),

  /** 事故转回归用例（写入 inbox 目录，并把事故推进到已复现）。 */
  toCase: (id: string) =>
    ragClient.post<AgentEvalToCaseResult>(`/ai/agent/eval/incidents/${encodeURIComponent(id)}/to-case`),

  /** 待人工复核队列（最久等待在前）。 */
  reviewQueue: () => ragClient.get<AgentEvalAssessment[]>('/ai/agent/eval/review/queue'),

  /** 提交人工复核（只写 human_* 列，不覆盖机评）。 */
  review: (id: string, payload: AgentEvalReviewPayload) =>
    ragClient.post<AgentEvalAssessment>(`/ai/agent/eval/assessments/${encodeURIComponent(id)}/review`, payload),

  /** 单条评估记录（复核弹窗打开时刷新用）；silent=true 时失败不弹全局报错。 */
  assessment: (id: string, silent = false) =>
    ragClient.get<AgentEvalAssessment>(`/ai/agent/eval/assessments/${encodeURIComponent(id)}`, { silent }),
}
