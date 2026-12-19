export interface KnowledgeBase {
  id: string
  name: string
  description?: string
  chunkSize: number
  chunkOverlap: number
  topK: number
  similarityThreshold: number
  queryMode: string
  multiQueryCount: number
  hybridEnabled: boolean
  hybridFusion: string
  hybridVectorWeight: number
  hybridKeywordWeight: number
  hybridRrfK: number
  hybridVectorTopK: number
  hybridKeywordTopK: number
  hybridKeywordMinMatch: number
  rerankEnabled: boolean
  rerankCandidateTopK: number
  rerankScoreThreshold: number
  parseMode: string
  chunkStrategy: string
  llmDocumentEnabled: boolean
  llmChunkMode: string
  llmPrompt?: string | null
  createdAt: string
  updatedAt?: string
}

/** 更新知识库名称/描述与切分、检索参数 */
export interface KnowledgeBaseUpdate {
  id: string
  name?: string
  description?: string
  chunkSize: number
  chunkOverlap: number
  topK: number
  similarityThreshold: number
  queryMode: string
  multiQueryCount: number
  hybridEnabled: boolean
  hybridFusion: string
  hybridVectorWeight: number
  hybridKeywordWeight: number
  hybridRrfK: number
  hybridVectorTopK: number
  hybridKeywordTopK: number
  hybridKeywordMinMatch: number
  rerankEnabled: boolean
  rerankCandidateTopK: number
  rerankScoreThreshold: number
  parseMode: string
  chunkStrategy: string
  llmDocumentEnabled: boolean
  llmChunkMode: string
  llmPrompt?: string | null
}

export interface DocumentMeta {
  id: string
  kbId: string
  filename: string
  fileSize: number
  fileType: string
  chunkCount: number
  status: 'PROCESSING' | 'READY' | 'FAILED'
  errorMessage?: string | null
  createdAt: string
}

/** 召回测试请求；topK/阈值不传则用知识库已存值 */
export interface KnowledgeRetrieveTestRequest {
  kbId: string
  query: string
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
  parseMode?: string
  chunkStrategy?: string
  llmDocumentEnabled?: boolean
  llmChunkMode?: string
  llmPrompt?: string | null
}

export interface KnowledgeRetrieveHit {
  text: string
  score: number | null
  filename?: string | null
  documentId?: string | null
  summary?: string | null
  sectionPath?: string | null
  pageStart?: number | null
  pageEnd?: number | null
  chunkType?: string | null
  chunkId?: string | null
  kbId?: string | null
  parentId?: string | null
  kind?: string | null
  rank?: number | null
  fusionScore?: number | null
  vectorScore?: number | null
  keywordScore?: number | null
  retrievalSources?: string[]
  rerankScore?: number | null
}

export interface KnowledgeRetrieveTestResponse {
  kbId: string
  topK: number
  similarityThreshold: number
  queryMode?: string
  multiQueryCount?: number
  effectiveQueries?: string[]
  rewriteFallback?: boolean
  hybridEnabled?: boolean
  hybridFusion?: string
  hybridVectorWeight?: number
  hybridKeywordWeight?: number
  hybridRrfK?: number
  hybridVectorTopK?: number
  hybridKeywordTopK?: number
  hybridKeywordMinMatch?: number
  keywordFallback?: boolean
  retrievalChannels?: string[]
  rerankEnabled?: boolean
  rerankCandidateTopK?: number
  rerankScoreThreshold?: number
  rerankModel?: string | null
  rerankFallback?: boolean
  hits: KnowledgeRetrieveHit[]
}

/** 只读分段列表的单条 */
export interface DocumentChunkItem {
  chunkId: string
  position: number
  content: string
  summary?: string | null
}

/** 某文档的只读分段 */
export interface DocumentChunkListResponse {
  documentId: string
  filename: string
  chunks: DocumentChunkItem[]
}
