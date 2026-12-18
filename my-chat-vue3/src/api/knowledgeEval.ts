import { ragClient } from '@/utils/http'
import type {
  RagEvalCase,
  RagEvalCaseExport,
  RagEvalCaseImportPayload,
  RagEvalImportResult,
  RagEvalRunCompare,
  RagEvalRunDetail,
  RagEvalRunSummary,
  SaveRagEvalCasePayload,
  StartRagEvalRunPayload,
} from '@/types/knowledgeStore/evaluation'

export const knowledgeEvalApi = {
  listCases: (kbId: string) =>
    ragClient.get<RagEvalCase[]>('/ai/knowledge-base/eval/cases', { params: { kbId } }),

  createCase: (payload: SaveRagEvalCasePayload) =>
    ragClient.post<RagEvalCase>('/ai/knowledge-base/eval/cases', payload),

  updateCase: (id: string, payload: SaveRagEvalCasePayload) =>
    ragClient.put<RagEvalCase>(`/ai/knowledge-base/eval/cases/${id}`, payload),

  deleteCase: (id: string) =>
    ragClient.delete<void>(`/ai/knowledge-base/eval/cases/${id}`),

  exportCases: (kbId: string) =>
    ragClient.get<RagEvalCaseExport>('/ai/knowledge-base/eval/cases/export', { params: { kbId } }),

  importCases: (payload: RagEvalCaseImportPayload) =>
    ragClient.post<RagEvalImportResult>('/ai/knowledge-base/eval/cases/import', payload),

  startRun: (payload: StartRagEvalRunPayload) =>
    ragClient.post<RagEvalRunSummary>('/ai/knowledge-base/eval/runs', payload),

  listRuns: (kbId: string) =>
    ragClient.get<RagEvalRunSummary[]>('/ai/knowledge-base/eval/runs', { params: { kbId } }),

  getRun: (runId: string) =>
    ragClient.get<RagEvalRunDetail>(`/ai/knowledge-base/eval/runs/${runId}`),

  compareRuns: (baseRunId: string, targetRunId: string) =>
    ragClient.get<RagEvalRunCompare>('/ai/knowledge-base/eval/runs/compare', {
      params: { baseRunId, targetRunId },
    }),
}
