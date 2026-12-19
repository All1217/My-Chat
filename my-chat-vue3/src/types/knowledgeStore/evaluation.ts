/** 评估用例期望命中的 chunk 引用 */
export interface RagEvalExpectedChunk {
  chunkId: string
  documentId?: string | null
  filename?: string | null
  position?: number | null
}

/** 评估用例 */
export interface RagEvalCase {
  id: string
  kbId: string
  query: string
  groundTruthAnswer?: string | null
  expectedChunks: RagEvalExpectedChunk[]
  createdAt?: string | null
  updatedAt?: string | null
}

/** 新增/编辑评估用例入参 */
export interface SaveRagEvalCasePayload {
  kbId?: string
  query: string
  groundTruthAnswer?: string | null
  expectedChunks: RagEvalExpectedChunk[]
}

/** 导入/导出用例条目 */
export interface RagEvalCaseImportItem {
  query: string
  groundTruthAnswer?: string | null
  expectedChunks: RagEvalExpectedChunk[]
}

/** 评估用例导出结构 */
export interface RagEvalCaseExport {
  kbId: string
  kbName: string
  metricVersion: string
  exportedAt?: string | null
  cases: RagEvalCaseImportItem[]
}

/** 评估用例导入入参 */
export interface RagEvalCaseImportPayload {
  kbId: string
  cases: RagEvalCaseImportItem[]
}

/** 评估用例导入结果 */
export interface RagEvalImportResult {
  kbId: string
  imported: number
}

/** 启动评估运行入参 */
export interface StartRagEvalRunPayload {
  kbId: string
  topK?: number
  similarityThreshold?: number
  queryMode?: string
  multiQueryCount?: number
  hybridEnabled?: boolean
  hybridFusion?: string
  hybridVectorWeight?: number
  hybridKeywordWeight?: number
  hybridRrfK?: number
  hybridVectorTopK?: number
  hybridKeywordTopK?: number
  hybridKeywordMinMatch?: number
  rerankEnabled?: boolean
  rerankCandidateTopK?: number
  rerankScoreThreshold?: number
}

export type RagEvalRunStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'

/** 评估运行摘要 */
export interface RagEvalRunSummary {
  id: string
  kbId: string
  jobId?: string | null
  status: RagEvalRunStatus
  strategyId?: string | null
  topK: number
  similarityThreshold: number
  queryMode?: string | null
  multiQueryCount?: number | null
  queryFallbackCount?: number | null
  keywordFallbackCount?: number | null
  hybridEnabled?: boolean | null
  hybridFusion?: string | null
  hybridVectorWeight?: number | null
  hybridKeywordWeight?: number | null
  hybridRrfK?: number | null
  hybridVectorTopK?: number | null
  hybridKeywordTopK?: number | null
  hybridKeywordMinMatch?: number | null
  rerankEnabled?: boolean | null
  rerankCandidateTopK?: number | null
  rerankScoreThreshold?: number | null
  rerankModel?: string | null
  rerankFallbackCount?: number | null
  metricVersion?: string | null
  caseCount: number
  recallAtK?: number | null
  precisionAtK?: number | null
  mrr?: number | null
  ndcgAtK?: number | null
  errorMessage?: string | null
  createdAt?: string | null
  startedAt?: string | null
  finishedAt?: string | null
}

/** 检索命中快照 */
export interface RagEvalHit {
  text?: string | null
  score?: number | null
  filename?: string | null
  documentId?: string | null
  kbId?: string | null
  chunkId?: string | null
  parentId?: string | null
  summary?: string | null
  kind?: string | null
  rank?: number | null
  fusionScore?: number | null
  vectorScore?: number | null
  keywordScore?: number | null
  retrievalSources?: string[]
  rerankScore?: number | null
}

/** 单题评估结果 */
export interface RagEvalCaseResult {
  id: string
  runId: string
  caseId?: string | null
  sequenceNo: number
  query: string
  groundTruthAnswer?: string | null
  expectedChunks: RagEvalExpectedChunk[]
  hits: RagEvalHit[]
  hitCount: number
  matchedChunkIds: string[]
  missedChunkIds: string[]
  rewriteFallback?: boolean
  keywordFallback?: boolean
  rerankFallback?: boolean
  effectiveQueries?: string[]
  recallAtK: number
  precisionAtK: number
  reciprocalRank: number
  ndcgAtK: number
  errorMessage?: string | null
  createdAt?: string | null
}

/** 评估运行详情 */
export interface RagEvalRunDetail {
  run: RagEvalRunSummary
  configSnapshot: Record<string, unknown>
  results: RagEvalCaseResult[]
}

/** 单指标对比 */
export interface RagEvalMetricDelta {
  base?: number | null
  target?: number | null
  delta?: number | null
}

/** 两次运行对比 */
export interface RagEvalRunCompare {
  base: RagEvalRunSummary
  target: RagEvalRunSummary
  recallAtK: RagEvalMetricDelta
  precisionAtK: RagEvalMetricDelta
  mrr: RagEvalMetricDelta
  ndcgAtK: RagEvalMetricDelta
}
